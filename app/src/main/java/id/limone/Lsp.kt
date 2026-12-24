package id.limone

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
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import kotlin.concurrent.thread

/**
 * Language server TypeScript untuk JS, JSX, TS, dan TSX (T5a).
 * Semua fungsi publik dipanggil dari UI thread.
 */
class Lsp(
    private val activity: Activity,
    private val bootstrap: Bootstrap,
    private val editor: CodeEditor,
    private val popup: CompletionPopup,
    private val log: (String) -> Unit
) {
    /** Satu workspace = satu proses server. */
    private class Session(val root: File, val project: LspProject, val server: TypeScriptServer) {
        var ready = false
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
    private var declined = false
    private var hinted = false
    private val completions = CompletionCache()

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
    private val errorLog = File(activity.cacheDir, "lsp-typescript.log")

    private fun languageId(file: File) = when (file.extension.lowercase()) {
        "ts", "mts", "cts" -> "typescript"
        "tsx" -> "typescriptreact"
        "js", "mjs", "cjs" -> "javascript"
        "jsx" -> "javascriptreact"
        else -> null
    }

    /** Dipanggil setelah isi file terpasang di editor. */
    fun attach(file: File, workspace: File) {
        if (languageId(file) == null) return
        wanted = file
        if (!bootstrap.installed) {
            if (!hinted) toast("Buka Terminal sekali untuk memasang Node, supaya IntelliSense aktif")
            hinted = true
            return
        }
        if (!serverScript.exists() || !tsserver.exists()) return offerInstall(file, workspace)
        val root = if (file.path.startsWith(workspace.path + "/")) workspace else file.parentFile ?: workspace
        val current = session
        if (current != null && current.root == root) {
            if (current.ready) open(current, file)
            return
        }
        stop()
        start(root)
    }

    /** Dipanggil sebelum isi editor diganti, supaya perubahan itu tidak terkirim ke file lama. */
    fun detach() {
        wanted = null
        popup.reset()
        completions.clear()
        val old = document ?: return
        document = null
        runCatching { old.dispose() }.onFailure { Log.w(TAG, "Gagal menutup dokumen", it) }
    }

    private fun start(root: File) {
        Timeout[Timeouts.INIT] = 45_000
        Timeout[Timeouts.COMPLETION] = 8_000
        val environment = bootstrap.processEnvironment()
        val command = listOf(node.path, serverScript.path, "--stdio")
        val server = TypeScriptServer(
            CustomLanguageServerDefinition.ServerConnectProvider { NodeProcess(command, environment, root, errorLog) },
            tsserver.path
        )
        val project = LspProject(root.path)
        project.addServerDefinition(server)
        completions.install(project)
        val next = Session(root, project, server)
        session = next
        toast("Menyalakan TypeScript...")
        thread {
            // Dokumen penjaga (tidak dibuat di disk) menahan server tetap hidup saat semua tab ditutup
            val ok = runCatching {
                project.createEditor(File(root, ".limone-penjaga.ts").path, "typescript").connectBlocking(false)
            }.getOrDefault(false)
            activity.runOnUiThread {
                if (session !== next) return@runOnUiThread
                if (!ok) {
                    stop()
                    val detail = runCatching { errorLog.readText().takeLast(1500) }.getOrDefault("")
                    log("TypeScript gagal menyala.\n$detail")
                    return@runOnUiThread
                }
                next.ready = true
                toast("TypeScript siap")
                wanted?.let { open(next, it) }
            }
        }
    }

    private fun open(current: Session, file: File) {
        val id = languageId(file) ?: return
        if (document != null) return
        current.server.current = id
        val next = current.project.createEditor(file.path, id)
        document = next
        next.wrapperLanguage = Syntax.language(file)
        // Di sora 0.24.7 garis error hanya digambar bila inlay hint aktif
        next.isEnableInlayHint = true
        next.editor = editor
        popup.reservedAbove = { next.signatureHelpWindow?.takeIf { it.isShowing }?.height ?: 0 }
        // Harus setelah editor dipasang: baru saat itu LspLanguage menjadi bahasa editor
        (editor.editorLanguage as? LspLanguage)?.completionItemProvider =
            CompletionItemProvider { item, events, _ -> LimoneItem(item, events, completions.prefixFor(item)) }
        popup.resolver = { next.requestManager.resolveCompletionItem(it) }
        thread {
            val ok = runCatching { next.connectBlocking(false) }.getOrDefault(false)
            activity.runOnUiThread {
                if (document !== next) return@runOnUiThread
                if (ok) decorate(next) else toast("IntelliSense tidak tersambung")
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

    private fun offerInstall(file: File, workspace: File) {
        if (installing || declined) return
        installing = true
        AlertDialog.Builder(activity)
            .setTitle("Pasang IntelliSense TypeScript?")
            .setMessage("npm akan mengunduh typescript@5 dan typescript-language-server. Perlu internet.")
            .setPositiveButton("Pasang") { _, _ -> install(file, workspace) }
            .setNegativeButton("Nanti") { _, _ -> installing = false; declined = true }
            .setOnCancelListener { installing = false }
            .show()
    }

    private fun install(file: File, workspace: File) {
        log("Memasang language server TypeScript...")
        thread {
            val result = runCatching {
                bootstrap.home.mkdirs()
                File(bootstrap.prefix, "tmp").mkdirs()
                // TypeScript 7 tidak lagi menyertakan tsserver.js, jadi dikunci di versi 5
                val process = ProcessBuilder(
                    node.path, File(modules, "npm/bin/npm-cli.js").path,
                    "install", "-g", "typescript@5", "typescript-language-server"
                ).redirectErrorStream(true).apply { environment().putAll(bootstrap.processEnvironment()) }.start()
                process.inputStream.bufferedReader().forEachLine(log)
                process.waitFor()
            }
            activity.runOnUiThread {
                installing = false
                if (result.getOrNull() == 0 && serverScript.exists() && tsserver.exists()) {
                    log("Selesai. Tekan tombol kembali untuk menutup catatan ini.")
                    if (wanted == file) attach(file, workspace)
                } else {
                    declined = true
                    log("GAGAL memasang: ${result.exceptionOrNull() ?: "kode keluar ${result.getOrNull()}"}")
                }
            }
        }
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
    }
}
