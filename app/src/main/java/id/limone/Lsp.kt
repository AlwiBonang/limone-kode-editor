package id.limone

import org.eclipse.lsp4j.FormattingOptions
import android.app.Activity
import android.app.AlertDialog
import android.util.Log
import android.widget.Toast
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.ScrollEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.lsp.client.connection.StreamConnectionProvider
import io.github.rosemoe.sora.lsp.client.languageserver.serverdefinition.CustomLanguageServerDefinition
import io.github.rosemoe.sora.lsp.editor.LspEditor
import io.github.rosemoe.sora.lsp.editor.LspLanguage
import io.github.rosemoe.sora.lsp.editor.LspProject
import io.github.rosemoe.sora.lsp.editor.completion.CompletionItemProvider
import io.github.rosemoe.sora.lsp.requests.Timeout
import io.github.rosemoe.sora.lsp.requests.Timeouts
import io.github.rosemoe.sora.widget.CodeEditor
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.DocumentSymbolParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.RenameParams
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.WorkspaceEdit
import java.util.concurrent.TimeUnit
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import kotlin.concurrent.thread

/**
 * Language server: TypeScript untuk JS, JSX, TS, TSX (T5a), serta HTML, CSS, JSON, dan Emmet (T5c).
 * Semua fungsi publik dipanggil dari UI thread.
 */
class Lsp(
    private val activity: Activity,
    private val bootstrap: Bootstrap,
    private val editor: CodeEditor,
    private val popup: CompletionPopup,
    private val log: (String) -> Unit
) {
    /** Satu workspace = satu proyek. Server dinyalakan per kelompok saat jenis filenya pertama dibuka. */
    private class Session(val root: File, val project: LspProject) {
        val starting = HashSet<String>()
        val ready = HashSet<String>()
        val defined = HashSet<String>()
        var typescript: TypeScriptServer? = null
    }

    /** Paket npm; [files] harus ada semua supaya dianggap terpasang. */
    private class Package(val label: String, val npm: List<String>, val files: List<File>) {
        val installed get() = files.all { it.exists() }
    }

    /**
     * languageId dibuat bisa diganti: sora mencocokkan server lewat ekstensi utama atau languageId,
     * jadi dengan cara ini satu proses melayani keempat jenis file.
     */
    private class TypeScriptServer(
        provider: ServerConnectProvider,
        private val tsserver: String
    ) : CustomLanguageServerDefinition("ts", provider, "typescript") {
        @Volatile
        var current: String = "typescript"
        override val languageId: String get() = current

        override fun getInitializationOptions(uri: URI?): Any =
            mapOf("tsserver" to mapOf("path" to tsserver))
    }

    /** Baris di halaman Settings. */
    class Server(val name: String, val installed: Boolean, val active: Boolean, val custom: Boolean)

    private fun specs(): List<ServerSpec> {
        val saved = Prefs.text(activity, "servers", "")
        return if (saved.isEmpty()) listOf(ServerSpec.PRESET) else ServerSpec.decode(saved)
    }

    private fun specOf(file: File) = specs().firstOrNull { file.extension.lowercase() in it.extensions }

    private fun packageOf(spec: ServerSpec) =
        Package(spec.name, listOf(spec.npm), listOf(File(bootstrap.prefix, "bin/${spec.command}")))

    private class CustomServer(ext: String, name: String, provider: ServerConnectProvider) :
        CustomLanguageServerDefinition(ext, provider, name)

    private class WebServer(ext: String, name: String, provider: ServerConnectProvider) :
        CustomLanguageServerDefinition(ext, provider, name) {
        override fun getInitializationOptions(uri: URI?): Any = mapOf(
            "provideFormatter" to true,
            "embeddedLanguages" to mapOf("css" to true, "javascript" to true)
        )
    }

    private class NodeProcess(
        private val command: List<String>,
        private val environment: Map<String, String>,
        private val directory: File,
        private val errors: File
    ) : StreamConnectionProvider {
        private var process: Process? = null

        override fun start() {
            process = ProcessBuilder(command).directory(directory).redirectError(errors).apply {
                environment().putAll(environment)
            }.start()
        }

        override val inputStream: InputStream get() = requireNotNull(process).inputStream
        override val outputStream: OutputStream get() = requireNotNull(process).outputStream
        override val isClosed: Boolean get() = process?.isAlive != true

        override fun close() {
            process?.destroy()
            process = null
        }
    }

    private var session: Session? = null
    private var document: LspEditor? = null
    private var wanted: File? = null
    private var installing = false

    /** sora mengunci tabSize formatter di 4, jadi diisi dari pengaturan sebelum memformat. */
    fun setFormatTabSize(size: Int) {
        document?.eventManager?.getOption(FormattingOptions::class.java)?.tabSize = size
    }
    private val declined = HashSet<String>()
    private var hinted = false
    private val tsxAsked = HashSet<String>()
    private val completions = CompletionCache()
    private val semantic = SemanticColors(editor)

    init {
        editor.subscribeEvent(ContentChangeEvent::class.java) { event, _ -> completions.onEdit(event) }
        // sora menaruh ulang petunjuk saat digeser, jadi posisinya dirapikan sesudahnya
        val placeHint = Runnable { (document?.signatureHelpWindow?.layout as? HintSignatureLayout)?.place() }
        popup.onMoved = { editor.post(placeHint) }
        editor.subscribeEvent(ScrollEvent::class.java) { _, _ -> editor.post(placeHint) }
        // Popup info hanya untuk ketukan atau tekan lama, bukan saat mengetik
        editor.subscribeEvent(SelectionChangeEvent::class.java) { event, _ ->
            document?.let(::decorate)
            document?.hoverWindow?.setEnabled(
                event.cause == SelectionChangeEvent.CAUSE_TAP || event.cause == SelectionChangeEvent.CAUSE_LONG_PRESS
            )
        }
    }

    private val node = File(bootstrap.prefix, "bin/node")
    private val modules = File(bootstrap.prefix, "lib/node_modules")
    private val serverScript = File(modules, "typescript-language-server/lib/cli.mjs")
    private val tsserver = File(modules, "typescript/lib/tsserver.js")
    private val webServers = File(modules, "vscode-langservers-extracted/bin")
    private val emmetScript = File(modules, "@olrtg/emmet-language-server/dist/index.js")

    // TypeScript 7 tidak lagi menyertakan tsserver.js, jadi dikunci di versi 5
    private val typescript = Package(
        "TypeScript", listOf("typescript@5", "typescript-language-server"), listOf(serverScript, tsserver)
    )
    private val web = Package(
        "HTML/CSS/JSON", listOf("vscode-langservers-extracted@4.10.0"),
        listOf("html", "css", "json").map { File(webServers, "vscode-$it-language-server") }
    )
    private val emmet = Package("Emmet", listOf("@olrtg/emmet-language-server@2.8.1"), listOf(emmetScript))

    private val tailwindScript =
        File(modules, "@tailwindcss/language-server/bin/tailwindcss-language-server")
    private val tailwind = Package("Tailwind", listOf("@tailwindcss/language-server@0.16.0"), listOf(tailwindScript))
    private val tailwindProxy = File(activity.filesDir, "tailwind-proxy.js")

    /** Hanya proyek yang sudah memasang tailwindcss. */
    private fun usesTailwind(file: File) =
        file.extension.lowercase() in setOf("tsx", "jsx", "html", "htm", "css") &&
            generateSequence(file.absoluteFile.parentFile) { it.parentFile }
                .any { File(it, "node_modules/tailwindcss/package.json").isFile }

    private fun errorLog(name: String) = File(activity.cacheDir, "lsp-$name.log")

    /** Kelompok server: keempat jenis file TypeScript berbagi satu, jenis lain per ekstensi. */
    private fun group(file: File) = when (val ext = file.extension.lowercase()) {
        "ts", "mts", "cts", "tsx", "js", "mjs", "cjs", "jsx" -> "ts"
        else -> ext
    }

    private fun isJsx(file: File) = file.extension.lowercase().let { it == "jsx" || it == "tsx" }

    private fun packages(file: File) = basePackages(file) + listOfNotNull(tailwind.takeIf { usesTailwind(file) })

    private fun basePackages(file: File) = specOf(file)?.let { listOf(packageOf(it)) } ?: when (group(file)) {
        "ts" -> if (isJsx(file)) listOf(typescript, emmet) else listOf(typescript)
        "json", "jsonc" -> listOf(web)
        else -> listOf(web, emmet)
    }

    private fun languageId(file: File) = when (file.extension.lowercase()) {
        "ts", "mts", "cts" -> "typescript"
        "tsx" -> "typescriptreact"
        "js", "mjs", "cjs" -> "javascript"
        "jsx" -> "javascriptreact"
        "html", "htm" -> "html"
        "css" -> "css"
        "scss" -> "scss"
        "less" -> "less"
        "json" -> "json"
        "jsonc" -> "jsonc"
        else -> specOf(file)?.languageId
    }

    /** Dipanggil setelah isi file terpasang di editor. */
    fun attach(file: File, workspace: File) {
        if (languageId(file) == null || !Prefs.flag(activity, "lsp", true)) return
        wanted = file
        if (!bootstrap.installed) {
            if (!hinted) toast("Buka Terminal sekali untuk memasang Node, supaya IntelliSense aktif")
            hinted = true
            return
        }
        val missing = packages(file).filterNot { it.installed }
        if (missing.isNotEmpty()) {
            offerInstall(missing, file, workspace)
            // Server utama sudah ada: tetap jalan tanpa Emmet sambil menunggu jawaban
            if (!packages(file).first().installed) return
        }
        val root = if (file.path.startsWith(workspace.path + "/")) workspace else file.parentFile ?: workspace
        var current = session
        if (current == null || current.root != root) {
            stop()
            wanted = file
            current = createSession(root)
        }
        if (group(file) in current.ready) open(current, file) else prepare(current, file)
        if (file.extension.lowercase() == "tsx") offerTsx(file, workspace)
    }

    /** Ditawarkan sekali per folder proyek selama aplikasi berjalan. */
    private fun offerTsx(file: File, workspace: File) {
        if (installing) return
        val plan = TsxSetup.inspect(file, workspace)
        if (!tsxAsked.add(plan.folder.path)) return
        if (!plan.needsTypes && !plan.needsConfig) {
            if (plan.configLacksJsx) toast("Tambahkan \"jsx\": \"react-jsx\" di tsconfig.json supaya tag TSX disarankan")
            return
        }
        val steps = listOfNotNull(
            "memasang @types/react dan @types/react-dom (perlu internet; dependensi lain di package.json ikut dipasang)"
                .takeIf { plan.needsTypes },
            "membuat tsconfig.json".takeIf { plan.needsConfig }
        )
        installing = true
        AlertDialog.Builder(activity)
            .setTitle("Siapkan saran TSX?")
            .setMessage("Di folder ${plan.folder.name}, Limone akan ${steps.joinToString(" dan ")}.")
            .setPositiveButton("Siapkan") { _, _ -> setUpTsx(plan, file, workspace) }
            .setNegativeButton("Nanti") { _, _ -> installing = false }
            .setOnCancelListener { installing = false }
            .show()
    }

    private fun setUpTsx(plan: TsxSetup.Plan, file: File, workspace: File) {
        log("Menyiapkan saran TSX di ${plan.folder.path}...")
        thread {
            val result = runCatching {
                if (plan.needsConfig) TsxSetup.writeConfig(plan.folder)
                // --no-bin-links: penyimpanan HP tidak mendukung symlink
                if (!plan.needsTypes) 0 else npm(
                    plan.folder,
                    listOf("install", "-D", "--no-bin-links", "--prefix", plan.folder.path, "@types/react", "@types/react-dom")
                )
            }
            activity.runOnUiThread {
                installing = false
                if (result.getOrNull() == 0) {
                    log("Selesai. Tekan tombol kembali untuk menutup catatan ini.")
                    // Server dimulai ulang supaya tsconfig dan tipe baru terbaca
                    val open = wanted ?: return@runOnUiThread
                    stop()
                    attach(open, workspace)
                } else {
                    log("GAGAL menyiapkan TSX: ${result.exceptionOrNull() ?: "kode keluar ${result.getOrNull()}"}")
                }
            }
        }
    }

    /** Menjalankan npm di [directory]; keluarannya masuk ke catatan. */
    private fun npm(directory: File, arguments: List<String>): Int {
        bootstrap.home.mkdirs()
        File(bootstrap.prefix, "tmp").mkdirs()
        val process = ProcessBuilder(listOf(node.path, File(modules, "npm/bin/npm-cli.js").path) + arguments)
            .directory(directory).redirectErrorStream(true)
            .apply { environment().putAll(bootstrap.processEnvironment()) }.start()
        process.inputStream.bufferedReader().forEachLine(log)
        return process.waitFor()
    }

    /** Meminta perubahan rename ke server bahasa. [done] dipanggil di UI thread. */
    fun rename(file: File, line: Int, column: Int, newName: String, done: (Result<WorkspaceEdit?>) -> Unit) {
        val current = document ?: return done(Result.failure(IllegalStateException("IntelliSense belum tersambung")))
        val params = RenameParams(
            TextDocumentIdentifier(file.toURI().toString()), Position(line, column), newName
        )
        thread {
            val result = runCatching { current.requestManager?.rename(params)?.get(10, TimeUnit.SECONDS) }
            activity.runOnUiThread { done(result) }
        }
    }

    /** Daftar simbol dokumen aktif untuk Outline. [done] dipanggil di UI thread. */
    fun symbols(file: File, done: (Result<List<Outline.Symbol>>) -> Unit) {
        val current = document
            ?: return done(Result.failure(IllegalStateException("IntelliSense belum tersambung")))
        val params = DocumentSymbolParams(TextDocumentIdentifier(file.toURI().toString()))
        thread {
            val result = runCatching {
                val found = ArrayList<Outline.Symbol>()
                fun add(symbol: DocumentSymbol, depth: Int) {
                    val start = symbol.selectionRange.start
                    found.add(Outline.Symbol(symbol.name, depth, start.line, start.character, symbol.range.end.line))
                    symbol.children?.forEach { add(it, depth + 1) }
                }
                current.requestManager?.documentSymbol(params)?.get(10, TimeUnit.SECONDS)?.forEach {
                    if (it.isRight) add(it.right, 0) else {
                        val start = it.left.location.range.start
                        found.add(Outline.Symbol(it.left.name, 0, start.line, start.character, it.left.location.range.end.line))
                    }
                }
                found as List<Outline.Symbol>
            }
            // Tab sudah berganti: jawabannya milik file lain
            activity.runOnUiThread { if (document === current) done(result) }
        }
    }

    /** Menutup semua popup: dipakai saat tampilan lain menutupi editor. */
    fun hidePopups() {
        popup.hide()
        document?.signatureHelpWindow?.dismiss()
        document?.hoverWindow?.dismiss()
    }

    /** Dipanggil sebelum isi editor diganti, supaya perubahan itu tidak terkirim ke file lama. */
    fun detach() {
        wanted = null
        popup.reset()
        completions.clear()
        semantic.reset()
        val old = document ?: return
        document = null
        runCatching { old.dispose() }.onFailure { Log.w(TAG, "Gagal menutup dokumen", it) }
    }

    private fun createSession(root: File): Session {
        Timeout[Timeouts.INIT] = 45_000
        Timeout[Timeouts.COMPLETION] = 8_000
        val project = LspProject(root.path)
        completions.install(project)
        return Session(root, project).also { session = it }
    }

    private fun connector(script: File, root: File, name: String): CustomLanguageServerDefinition.ServerConnectProvider {
        val environment = bootstrap.processEnvironment()
        val command = listOf(node.path, script.path, "--stdio")
        return CustomLanguageServerDefinition.ServerConnectProvider {
            NodeProcess(command, environment, root, errorLog(name))
        }
    }

    /** Mendaftarkan server untuk satu kelompok; nama unik supaya satu ekstensi bisa punya dua server. */
    private fun define(current: Session, file: File) {
        val group = group(file)
        if (!current.defined.add(group)) return
        val root = current.root
        val spec = specOf(file)
        if (spec != null) {
            val environment = bootstrap.processEnvironment()
            val script = File(bootstrap.prefix, "bin/${spec.command}").canonicalPath
            val command = listOf(node.path, script) + spec.args.split(' ').filter { it.isNotEmpty() }
            current.project.addServerDefinition(CustomServer(group, "custom-$group", CustomLanguageServerDefinition.ServerConnectProvider {
                NodeProcess(command, environment, root, errorLog(group))
            }))
            return
        }
        if (group == "ts") {
            val server = TypeScriptServer(connector(serverScript, root, "typescript"), tsserver.path)
            current.typescript = server
            current.project.addServerDefinition(server)
            return
        }
        val kind = when (group) {
            "html", "htm" -> "html"
            "json", "jsonc" -> "json"
            else -> "css"
        }
        val script = File(webServers, "vscode-$kind-language-server")
        current.project.addServerDefinition(WebServer(group, "$kind-$group", connector(script, root, kind)))
        if (kind != "json" && emmet.installed) {
            current.project.addServerDefinition(WebServer(group, "emmet-$group", connector(emmetScript, root, "emmet")))
        }
    }

    /** Emmet untuk JSX dan TSX, di samping TypeScript; didaftarkan per ekstensi. */
    private fun defineEmmet(current: Session, file: File) {
        if (!isJsx(file) || !emmet.installed) return
        val ext = file.extension
        if (!current.defined.add("emmet-$ext")) return
        current.project.addServerDefinition(WebServer(ext, "emmet-$ext", connector(emmetScript, current.root, "emmet")))
    }

    /** Tailwind di samping server utama, lewat perantara yang menyaring saran. */
    private fun defineTailwind(current: Session, file: File): Boolean {
        if (!usesTailwind(file) || !tailwind.installed) return false
        val ext = file.extension
        if (!current.defined.add("tailwind-$ext")) return true
        activity.assets.open("tailwind-proxy.js").use { input ->
            tailwindProxy.outputStream().use { input.copyTo(it) }
        }
        val environment = bootstrap.processEnvironment()
        val command = listOf(node.path, tailwindProxy.path, tailwindScript.path)
        val root = current.root
        current.project.addServerDefinition(WebServer(ext, "tailwind-$ext", CustomLanguageServerDefinition.ServerConnectProvider {
            NodeProcess(command, environment, root, errorLog("tailwind"))
        }))
        return true
    }

    private fun prepare(current: Session, file: File) {
        val group = group(file)
        val id = languageId(file) ?: return
        if (!current.starting.add(group)) return
        define(current, file)
        current.typescript?.takeIf { group == "ts" }?.current = "typescript"
        val label = packages(file).first().label
        toast("Menyalakan $label...")
        thread {
            // Dokumen penjaga (tidak dibuat di disk) menahan server tetap hidup saat semua tab ditutup
            val ok = runCatching {
                current.project.createEditor(
                    File(current.root, ".limone-penjaga.$group").path, if (group == "ts") "typescript" else id
                ).connectBlocking(false)
            }.getOrDefault(false)
            activity.runOnUiThread {
                if (session !== current) return@runOnUiThread
                current.starting.remove(group)
                if (!ok) {
                    val name = when (group) {
                        "ts" -> "typescript"
                        "html", "htm" -> "html"
                        "json", "jsonc" -> "json"
                        "css", "scss", "less" -> "css"
                        else -> group
                    }
                    val detail = runCatching { errorLog(name).readText().takeLast(1500) }.getOrDefault("")
                    log("$label gagal menyala.\n$detail")
                    return@runOnUiThread
                }
                current.ready.add(group)
                toast("$label siap")
                wanted?.takeIf { this.group(it) == group }?.let { open(current, it) }
            }
        }
    }

    private fun open(current: Session, file: File) {
        val id = languageId(file) ?: return
        if (document != null) return
        current.typescript?.takeIf { group(file) == "ts" }?.current = id
        defineEmmet(current, file)
        val tailwindExt = file.extension.takeIf { defineTailwind(current, file) }
        val next = current.project.createEditor(file.path, id)
        document = next
        next.wrapperLanguage = semantic.wrap(Syntax.language(file))
        // Di sora 0.24.7 garis error hanya digambar bila inlay hint aktif
        next.isEnableInlayHint = true
        next.editor = editor
        popup.reservedAbove = { next.signatureHelpWindow?.takeIf { it.isShowing }?.height ?: 0 }
        // Harus setelah editor dipasang: baru saat itu LspLanguage menjadi bahasa editor
        (editor.editorLanguage as? LspLanguage)?.completionItemProvider =
            CompletionItemProvider { item, events, _ -> LimoneItem(item, events, completions.prefixFor(item)) }
        popup.resolver = { (completions.ownerOf(it) ?: next.requestManager).resolveCompletionItem(it) }
        thread {
            val ok = runCatching { next.connectBlocking(false) }.getOrDefault(false)
            // Penjaga: tanpa ini server Tailwind mati tiap ganti tab dan harus memuat ulang
            if (ok && tailwindExt != null && current.ready.add("tailwind-$tailwindExt")) runCatching {
                current.project.createEditor(
                    File(current.root, ".limone-penjaga-tw.$tailwindExt").path, id
                ).connectBlocking(false)
            }
            activity.runOnUiThread {
                if (document !== next) return@runOnUiThread
                if (ok) {
                    decorate(next)
                    semantic.start(next, file)
                } else toast("IntelliSense tidak tersambung")
            }
        }
    }

    /**
     * Memasang tampilan popup buatan sendiri. sora membuat jendela baru setelah server tersambung,
     * jadi ini diperiksa ulang, bukan dipasang sekali saat editor diberikan.
     */
    private fun decorate(document: LspEditor) {
        document.hoverWindow?.let {
            if (it.layout !is SmallHoverLayout) {
                it.layout = SmallHoverLayout()
                it.setEnabled(false)
            }
        }
        document.signatureHelpWindow?.let {
            if (it.layout !is HintSignatureLayout) it.layout = HintSignatureLayout { popup.aboveHeight }
        }
    }

    private fun offerInstall(missing: List<Package>, file: File, workspace: File) {
        val names = missing.map { it.label }
        if (installing || declined.containsAll(names)) return
        installing = true
        AlertDialog.Builder(activity)
            .setTitle("Pasang IntelliSense ${names.joinToString(" dan ")}?")
            .setMessage("npm akan mengunduh ${missing.flatMap { it.npm }.joinToString(", ")}. Perlu internet.")
            .setPositiveButton("Pasang") { _, _ -> install(missing, file, workspace) }
            .setNegativeButton("Nanti") { _, _ -> installing = false; declined.addAll(names) }
            .setOnCancelListener { installing = false }
            .show()
    }

    private fun install(missing: List<Package>, file: File, workspace: File) {
        val label = missing.joinToString(" dan ") { it.label }
        log("Memasang language server $label...")
        thread {
            val result = runCatching {
                bootstrap.home.mkdirs()
                npm(bootstrap.home, listOf("install", "-g") + missing.flatMap { it.npm })
            }
            activity.runOnUiThread {
                installing = false
                if (result.getOrNull() == 0 && missing.all { it.installed }) {
                    log("Selesai. Tekan tombol kembali untuk menutup catatan ini.")
                    if (wanted == file) {
                        // Server dimulai ulang supaya paket yang baru terpasang ikut didaftarkan
                        stop()
                        attach(file, workspace)
                    }
                } else {
                    declined.addAll(missing.map { it.label })
                    log("GAGAL memasang: ${result.exceptionOrNull() ?: "kode keluar ${result.getOrNull()}"}")
                }
            }
        }
    }

    fun servers(): List<Server> {
        val current = session
        fun running(vararg groups: String) = current != null && groups.any { it in current.ready }
        val tailwindOn = current?.ready?.any { it.startsWith("tailwind-") } == true
        return listOf(
            Server("TypeScript", typescript.installed, running("ts"), false),
            Server(WEB_NAME, web.installed, running("html", "htm", "css", "scss", "less", "json", "jsonc"), false),
            Server("Tailwind CSS", tailwind.installed, tailwindOn, false)
        ) + specs().map { Server(it.name, packageOf(it).installed, running(*it.extensions.toTypedArray()), true) }
    }

    /** Pemasangan dari halaman Settings. */
    fun install(label: String, workspace: File) {
        if (!bootstrap.installed) return toast("Buka Terminal sekali untuk memasang Node")
        if (installing) return toast("Pemasangan lain masih berjalan")
        val missing = when (label) {
            "TypeScript" -> listOf(typescript)
            // Emmet ikut dipasang bersama HTML/CSS
            WEB_NAME -> listOf(web, emmet)
            "Tailwind CSS" -> listOf(tailwind)
            else -> specs().filter { it.name == label }.map(::packageOf)
        }
        if (missing.isEmpty()) return
        installing = true
        install(missing, wanted ?: workspace, workspace)
    }

    /** Mengembalikan pesan bila isian tidak sah. */
    fun addServer(spec: ServerSpec): String? {
        ServerSpec.problem(spec)?.let { return it }
        val list = specs()
        if (list.any { it.name == spec.name }) return "Nama itu sudah dipakai"
        if (list.any { other -> other.extensions.any { it in spec.extensions } }) return "Ekstensi itu sudah punya server"
        Prefs.set(activity, "servers", ServerSpec.encode(list + spec))
        stop()
        return null
    }

    fun removeServer(name: String) {
        Prefs.set(activity, "servers", ServerSpec.encode(specs().filterNot { it.name == name }))
        stop()
    }

    /** Menghentikan server: saat workspace berganti atau aplikasi ditutup. */
    fun stop() {
        val keep = wanted
        detach()
        wanted = keep
        val old = session ?: return
        session = null
        thread { runCatching { old.project.dispose() }.onFailure { Log.w(TAG, "Gagal menghentikan server", it) } }
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()

    private companion object {
        const val TAG = "Lsp"
        const val WEB_NAME = "HTML, CSS, JSON"
    }
}
