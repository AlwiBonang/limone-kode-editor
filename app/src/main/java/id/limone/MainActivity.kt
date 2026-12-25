package id.limone

import android.os.Build
import android.widget.PopupMenu
import android.text.style.TypefaceSpan
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion
import org.eclipse.lsp4j.TextEdit
import android.widget.EditText
import android.app.Activity
import android.app.AlertDialog
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.rosemoe.sora.lsp.editor.LspLanguage
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import io.github.rosemoe.sora.widget.schemes.SchemeVS2019
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var editor: CodeEditor
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var testButton: TextView

    private lateinit var drawer: FrameLayout
    private lateinit var explorer: Explorer
    private lateinit var tabBar: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var icons: Typeface
    private lateinit var keys: LinearLayout
    private lateinit var crumbs: TextView

    /** Satu file terbuka. content menyimpan teks beserta riwayat undo-nya. */
    private class Tab(val file: File, var content: Content, var saved: String) {
        var dirty = false
        var line = 0
        var column = 0
    }

    private val tabs = mutableListOf<Tab>()
    private var active: Tab? = null
    private var pending: Intent? = null
    private lateinit var terminalBootstrap: Bootstrap
    private lateinit var terminal: Terminal
    private lateinit var lsp: Lsp
    private lateinit var outline: Outline
    private lateinit var settings: SettingsPage
    private val FONT_REQUEST = 41
    private val autoSave = Runnable { active?.let { save(it) } }
    private val checkDirty = Runnable { updateDirty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mono = Typeface.createFromAsset(assets, "fonts/JetBrainsMono-Regular.ttf")
        val codicon = Typeface.createFromAsset(assets, "fonts/codicon.ttf")
        window.statusBarColor = PANEL
        icons = codicon

        val menu = label("\uEB94", 22f).apply {
            typeface = codicon
            setOnClickListener { showDrawer(true) }
        }
        tabBar = LinearLayout(this)
        tabScroll = HorizontalScrollView(this).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            addView(tabBar)
        }
        val bar = LinearLayout(this).apply {
            setBackgroundColor(PANEL)
            gravity = Gravity.CENTER_VERTICAL
            addView(menu, LinearLayout.LayoutParams(dp(52), MATCH_PARENT))
            addView(tabScroll, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }

        editor = CodeEditor(this).apply {
            setTypefaceText(mono)
            setTypefaceLineNumber(mono)
            setTextSize(14f)
            setColorScheme(SchemeVS2019())
            isBlockLineEnabled = false
            isEditable = false
        }
        Syntax.setup(assets, editor).onFailure { toast("Warna sintaks gagal dimuat: ${it.message}") }
        val completion = CompletionPopup(editor, codicon, mono)
        editor.replaceComponent(EditorAutoCompletion::class.java, completion)
        // Perbandingan ditunda sebentar supaya mengetik di file besar tidak tersendat
        editor.subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
            editor.removeCallbacks(checkDirty)
            editor.postDelayed(checkDirty, 300)
            editor.removeCallbacks(autoSave)
            if (Prefs.flag(this, "autoSave")) editor.postDelayed(autoSave, 1500)
        }
        keys = buildKeys()
        crumbs = label("", 12f).apply {
            setBackgroundColor(Color.parseColor("#0B0C0F"))
            setTextColor(Color.parseColor("#8A8F9C"))
            isSingleLine = true
            // Bila terlalu panjang, bagian depan yang dipotong supaya nama file tetap terlihat
            ellipsize = TextUtils.TruncateAt.START
            visibility = View.GONE
            setOnClickListener {
                val tab = active ?: return@setOnClickListener
                showDrawer(true)
                explorer.reveal(tab.file)
            }
        }
        renderTabs()

        logView = TextView(this).apply {
            typeface = mono
            textSize = 12f
            setTextColor(Color.parseColor("#E6E8EE"))
            setTextIsSelectable(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        logScroll = ScrollView(this).apply {
            setBackgroundColor(PANEL)
            visibility = View.GONE
            addView(logView)
        }

        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0C0F"))
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)))
            addView(crumbs, LinearLayout.LayoutParams(MATCH_PARENT, dp(28)))
            addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(buildStatus(), LinearLayout.LayoutParams(MATCH_PARENT, dp(26)))
            addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, dp(88)))
            addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, dp(220)))
        }
        drawer = buildDrawer(codicon)
        terminalBootstrap = Bootstrap(applicationContext)
        terminal = Terminal(this, terminalBootstrap, codicon, mono)
        lsp = Lsp(this, terminalBootstrap, editor, completion) { line ->
            runOnUiThread { logScroll.visibility = View.VISIBLE }
            log(line)
        }
        outline = Outline(this, load = { done ->
            val tab = active
            if (tab == null) done(Result.failure(IllegalStateException("Belum ada file terbuka")))
            else lsp.symbols(tab.file, done)
        }, row = { open -> explorer.section("\uEB86", "Outline", open) }, jump = { symbol ->
            val line = symbol.line.coerceIn(0, editor.text.lineCount - 1)
            editor.setSelection(line, symbol.column.coerceIn(0, editor.text.getColumnCount(line)))
            showDrawer(false)
        })
        // Di atas Recent Files, seperti di acuan
        explorer.addView(outline, explorer.childCount - 1)
        settings = SettingsPage(
            this, ::applyEditorPrefs, ::restartServer, lsp::servers,
            install = { name ->
                settings.visibility = View.GONE
                lsp.install(name, explorer.workspaceDir)
            },
            importFont = ::importFont
        )
        applyEditorPrefs()
        // Gutter menyatu dengan editor dan tanpa garis pemisah, seperti di acuan
        editor.colorScheme.setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, Color.parseColor("#0B0C0F"))
        editor.colorScheme.setColor(EditorColorScheme.LINE_DIVIDER, Color.TRANSPARENT)
        editor.colorScheme.setColor(EditorColorScheme.LINE_NUMBER, Color.parseColor("#555B66"))
        setContentView(FrameLayout(this).apply {
            addView(main)
            addView(terminal)
            addView(drawer)
            addView(settings)
        })
        if (savedInstanceState == null) openIncoming(intent)
    }

    /** Ctrl+P dari keyboard fisik. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Di terminal, Ctrl+P milik bash
        if (terminal.visibility != View.VISIBLE && event.keyCode == KeyEvent.KEYCODE_P && event.isCtrlPressed) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) explorer.quickOpen()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Baris tombol di atas keyboard. */
    private fun buildKeys(): LinearLayout {
        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#15191F"))
            visibility = View.GONE
        }
        return rows
    }

    /** Mengisi baris tombol pintasan sesuai pilihan di Settings; 0 baris = disembunyikan. */
    private fun fillKeys() {
        keys.removeAllViews()
        val rows = Prefs.number(this, "keyRows", 2)
        val names = Prefs.text(this, "keys", Prefs.DEFAULT_KEYS).split(Regex("\\s+")).filter { it.isNotEmpty() }
        keys.layoutParams = keys.layoutParams.apply { height = dp(44) * rows }
        if (rows == 0 || names.isEmpty()) return
        val perRow = (names.size + rows - 1) / rows
        val codes = mapOf(
            "Esc" to KeyEvent.KEYCODE_ESCAPE, "\u2190" to KeyEvent.KEYCODE_DPAD_LEFT,
            "\u2192" to KeyEvent.KEYCODE_DPAD_RIGHT, "\u2191" to KeyEvent.KEYCODE_DPAD_UP,
            "\u2193" to KeyEvent.KEYCODE_DPAD_DOWN
        )
        names.chunked(perRow).forEach { chunk ->
            val row = LinearLayout(this)
            keys.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            chunk.forEach { name ->
                val button = label(name, 15f).apply {
                    typeface = editor.typefaceText
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, 0)
                    setOnClickListener {
                        val code = codes[name]
                        if (code != null) {
                            editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                            editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                        } else editor.insertText(if (name == "Tab") "\t" else name, 1)
                    }
                }
                row.addView(button, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            }
        }
    }

    /** Memilih file .ttf atau .otf untuk dijadikan font editor. */
    private fun importFont() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        startActivityForResult(intent, FONT_REQUEST)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != FONT_REQUEST) return super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        val temp = File(cacheDir, "font.tmp")
        val loaded = runCatching {
            contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
            // File yang bukan font dilempar di sini, font lama tetap dipakai
            Typeface.Builder(temp).build()!!
            temp.copyTo(File(filesDir, "font.ttf"), overwrite = true)
        }.isSuccess
        if (!loaded) return toast("File itu bukan font yang bisa dibaca")
        Prefs.set(this, "font", 2)
        applyEditorPrefs()
        settings.open()
    }

    /** Baris status: jumlah error dan warning, posisi kursor, bahasa, lalu tombol aksi. */
    private fun buildStatus(): LinearLayout {
        fun item(value: String, hint: String, action: (() -> Unit)? = null) = label(value, 12f).apply {
            setTextColor(Color.parseColor("#9AA0AC"))
            gravity = Gravity.CENTER
            setPadding(dp(7), 0, dp(7), 0)
            contentDescription = hint
            if (action != null) {
                typeface = icons
                textSize = 16f
                setOnClickListener { action() }
            }
        }
        val problems = item("", "Error dan warning")
        val position = item("", "Posisi kursor")
        testButton = item("\uEA85", "Terminal") { openTerminal() }
        val bar = LinearLayout(this).apply {
            setBackgroundColor(PANEL)
            addView(problems, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(position, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            addView(testButton)
        }
        val found = ArrayList<DiagnosticRegion>()
        bar.post(object : Runnable {
            override fun run() {
                found.clear()
                val tab = active
                if (tab != null) editor.diagnostics?.queryInRegion(found, 0, editor.text.length)
                val errors = found.count { it.severity == DiagnosticRegion.SEVERITY_ERROR }
                val warnings = found.count { it.severity == DiagnosticRegion.SEVERITY_WARNING }
                problems.text = SpannableStringBuilder("\uEA87 $errors   \uEA6C $warnings").apply {
                    listOf(indexOf("\uEA87"), indexOf("\uEA6C")).forEach {
                        if (Build.VERSION.SDK_INT >= 28) setSpan(TypefaceSpan(icons), it, it + 1, 0)
                    }
                }
                position.text = if (tab == null) "" else
                    "Ln ${editor.cursor.leftLine + 1}, Col ${editor.cursor.leftColumn + 1}  ${tab.file.extension.uppercase()}"
                bar.postDelayed(this, 500)
            }
        })
        return bar
    }

    private fun buildDrawer(codicon: Typeface): FrameLayout {
        val home = File(filesDir, "home").apply { mkdirs() }
        explorer = Explorer(this, home, codicon, ::openFile, ::saveAll, ::closeMissing) {
            tabs.filter { textOf(it) != it.saved }.map { it.file }
        }
        val content = FrameLayout(this).apply {
            setBackgroundColor(PANEL)
            isClickable = true
        }

        // Geser activity bar ke arah tepi layar untuk menutup drawer
        val activityBar = object : LinearLayout(this) {
            private var startX = 0f
            private var startY = 0f
            private val slop = ViewConfiguration.get(context).scaledTouchSlop

            private fun swiped(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    startX = event.rawX
                    startY = event.rawY
                    return false
                }
                if (event.actionMasked != MotionEvent.ACTION_MOVE) return false
                val dx = (event.rawX - startX) * (if (ACTIVITY_BAR_LEFT) -1 else 1)
                return dx > slop * 2 && dx > abs(event.rawY - startY)
            }

            override fun onInterceptTouchEvent(event: MotionEvent) = swiped(event)

            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (swiped(event)) showDrawer(false)
                return true
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0C0E13"))
            isClickable = true
        }
        val items = mutableListOf<View>()
        fun select(item: View, name: String) {
            items.forEach { it.background = null }
            item.background = GradientDrawable().apply {
                setColor(Color.parseColor("#162643"))
                cornerRadius = dp(8).toFloat()
            }
            content.removeAllViews()
            content.addView(
                when (name) {
                    "Files" -> explorer
                    else -> label("$name belum dibuat", 14f)
                }
            )
        }
        fun add(glyph: String, name: String) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(label(glyph, 26f).apply {
                    typeface = codicon
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, 0)
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(label(name, 11f).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, 0)
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            item.setOnClickListener {
                if (name != "Settings") return@setOnClickListener select(item, name)
                showDrawer(false)
                settings.open()
            }
            items.add(item)
            activityBar.addView(item, LinearLayout.LayoutParams(MATCH_PARENT, dp(64)))
        }
        add("\uEAF0", "Files")
        add("\uEA6D", "Search")
        add("\uEA68", "Git")
        activityBar.addView(View(this), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        add("\uEB51", "Settings")
        select(items[0], "Files")

        val width = resources.displayMetrics.widthPixels - dp(64) - dp(56)
        val sheet = LinearLayout(this).apply {
            val bar = LinearLayout.LayoutParams(dp(64), MATCH_PARENT)
            val panel = LinearLayout.LayoutParams(width, MATCH_PARENT)
            if (ACTIVITY_BAR_LEFT) {
                addView(activityBar, bar)
                addView(content, panel)
            } else {
                addView(content, panel)
                addView(activityBar, bar)
            }
        }
        return FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#99000000"))
            visibility = View.GONE
            setOnClickListener { showDrawer(false) }
            addView(sheet, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
    }

    /** Format berjalan di belakang, jadi simpan menunggu sampai selesai. */
    private fun saveAfterFormat(tab: Tab) {
        editor.postDelayed({
            if (editor.isFormatting) saveAfterFormat(tab)
            // Hasil format diterapkan lewat antrean UI, jadi simpan menyusul di belakangnya
            else editor.post { if (tab === active && save(tab)) toast("Tersimpan: ${tab.file.name}") }
        }, 200)
    }

    private fun applyEditorPrefs() {
        val imported = File(filesDir, "font.ttf")
        val font = when {
            Prefs.number(this, "font", 0) == 1 -> Typeface.MONOSPACE
            Prefs.number(this, "font", 0) == 2 && imported.isFile -> Typeface.createFromFile(imported)
            else -> Typeface.createFromAsset(assets, "fonts/JetBrainsMono-Regular.ttf")
        }
        editor.setTypefaceText(font)
        editor.setTypefaceLineNumber(font)
        fillKeys()
        editor.setTextSize(Prefs.number(this, "fontSize", 14).toFloat())
        editor.tabWidth = Prefs.number(this, "tabSize", 4)
        editor.isWordwrap = Prefs.flag(this, "wordWrap")
    }

    private fun restartServer() {
        lsp.stop()
        val tab = active ?: return
        editor.setEditorLanguage(Syntax.language(tab.file))
        lsp.attach(tab.file, explorer.workspaceDir)
    }

    private fun showDrawer(show: Boolean) {
        if (show) outline.refresh()
        if (show) explorer.refresh()
        drawer.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            // Popup saran melayang di atas semua tampilan, jadi ditutup; ketikan juga tidak boleh ke editor
            lsp.hidePopups()
            drawer.isFocusableInTouchMode = true
            drawer.requestFocus()
            getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                .hideSoftInputFromWindow(drawer.windowToken, 0)
        } else {
            editor.requestFocus()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openIncoming(intent)
    }

    /** Membuka file yang dikirim aplikasi lain lewat "Buka dengan". */
    private fun openIncoming(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW && intent.action != Intent.ACTION_EDIT) return
        // Dibuka lagi dari daftar aplikasi terakhir: kiriman lama tidak diulang
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uri = intent.data ?: return
        // File di penyimpanan HP butuh izin supaya yang diubah file aslinya
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pending = intent
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), INCOMING_REQUEST)
            return
        }
        loadIncoming(uri)
    }

    private fun loadIncoming(uri: Uri) {
        val received = Incoming.resolve(this, uri, File(filesDir, "home"))
            ?: return toast("File tidak bisa dibuka (maks 1 MB)")
        openFile(received.file)
        if (received.copied) toast("Disalin ke home/Diterima; file asli tidak ikut berubah")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == INCOMING_REQUEST) {
            // Ditolak pun tetap dicoba: isinya dibuka sebagai salinan
            pending?.data?.let(::loadIncoming)
            pending = null
            return
        }
        if (requestCode != Explorer.STORAGE_REQUEST) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) explorer.openStorage()
        else toast("Izin penyimpanan ditolak. Aktifkan lewat Info aplikasi > Izin.")
    }

    private fun openFile(file: File) {
        terminal.hide()
        tabs.find { it.file == file }?.let {
            show(it)
            showDrawer(false)
            return
        }
        if (file.length() > 1_000_000) return toast("File terlalu besar (maks 1 MB)")
        // Hanya UTF-8 yang valid, supaya file biner tidak rusak saat disimpan
        val value = runCatching {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.readBytes())).toString()
        }.getOrNull()
        if (value == null || '\u0000' in value) return toast("Bukan file teks")
        val content = Content(value)
        val tab = Tab(file, content, content.toString())
        tabs.add(tab)
        show(tab)
        explorer.addRecent(file)
        showDrawer(false)
    }

    /** Menampilkan tab; posisi kursor tab sebelumnya diingat. null berarti editor kosong. */
    private fun show(tab: Tab?) {
        if (tab != null && tab === active) return
        active?.let {
            it.content = editor.text
            it.line = editor.cursor.leftLine
            it.column = editor.cursor.leftColumn
            it.dirty = it.content.toString() != it.saved
        }
        lsp.detach()
        active = tab
        editor.isEditable = tab != null
        keys.visibility = if (tab == null) View.GONE else View.VISIBLE
        editor.setEditorLanguage(Syntax.language(tab?.file))
        if (tab == null) {
            editor.setText("")
        } else {
            editor.setText(tab.content)
            editor.setSelection(tab.line, tab.column)
            lsp.attach(tab.file, explorer.workspaceDir)
        }
        renderTabs()
    }

    /** Mengganti nama simbol di bawah kursor di semua file yang dilaporkan server. */
    private fun renameSymbol() {
        val tab = active ?: return toast("Belum ada file terbuka")
        if (editor.editorLanguage !is LspLanguage) return toast("Rename belum tersedia untuk file ini")
        val line = editor.cursor.leftLine
        val column = editor.cursor.leftColumn
        val text = editor.text.getLineString(line)
        fun part(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'
        var start = column
        var end = column
        while (start > 0 && part(text[start - 1])) start--
        while (end < text.length && part(text[end])) end++
        if (start == end) return toast("Taruh kursor di nama yang mau diganti")
        val old = text.substring(start, end)
        val input = EditText(this).apply {
            setText(old)
            isSingleLine = true
            selectAll()
        }
        AlertDialog.Builder(this).setTitle("Rename $old").setView(input)
            .setPositiveButton("Rename") { _, _ ->
                val name = input.text.toString().trim()
                // Server membaca file lain dari disk, jadi semua tab disimpan dulu
                if (name.isEmpty() || name == old || !saveAll()) return@setPositiveButton
                val before = editor.text.toString()
                lsp.rename(tab.file, line, column, name) { result ->
                    val changes = result.getOrNull()?.let(Rename::changes).orEmpty()
                    when {
                        result.isFailure -> toast("Rename gagal: ${result.exceptionOrNull()?.message}")
                        active !== tab || editor.text.toString() != before -> toast("Rename dibatalkan: file berubah")
                        changes.isEmpty() -> toast("Simbol ini tidak bisa di-rename")
                        changes.keys.any { "/node_modules/" in it.path } ->
                            toast("Rename dibatalkan: menyentuh node_modules")
                        changes.size == 1 -> applyRename(changes)
                        else -> AlertDialog.Builder(this)
                            .setTitle("Ubah ${changes.size} file?")
                            .setMessage(changes.keys.joinToString("\n") { it.name })
                            .setPositiveButton("Ubah") { _, _ -> applyRename(changes) }
                            .setNegativeButton("Batal", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** File terbuka diubah lewat tabnya (bisa di-undo), file lain langsung di disk. */
    private fun applyRename(changes: Map<File, List<TextEdit>>) {
        val failed = mutableListOf<String>()
        for ((file, edits) in changes) {
            val tab = tabs.find { it.file.canonicalPath == file.canonicalPath }
            runCatching {
                if (tab != null) {
                    Rename.apply(if (tab === active) editor.text else tab.content, edits)
                    check(save(tab))
                } else {
                    val content = Content(
                        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.readBytes())).toString()
                    )
                    Rename.apply(content, edits)
                    file.writeText(content.toString())
                }
            }.onFailure { failed.add(file.name) }
        }
        toast(if (failed.isEmpty()) "Rename selesai" else "Gagal diubah: ${failed.joinToString()}")
    }

    private fun updateDirty() {
        val tab = active ?: return
        val dirty = editor.text.toString() != tab.saved
        if (dirty != tab.dirty) {
            tab.dirty = dirty
            renderTabs()
        }
    }

    private fun textOf(tab: Tab) = (if (tab === active) editor.text else tab.content).toString()

    /** Menyimpan satu tab bila berubah. false berarti gagal. */
    private fun save(tab: Tab): Boolean {
        val value = textOf(tab)
        if (value == tab.saved) return true
        return runCatching { tab.file.writeText(value) }
            .onSuccess {
                tab.saved = value
                tab.dirty = false
                renderTabs()
            }
            .onFailure { toast("Gagal menyimpan ${tab.file.name}") }
            .isSuccess
    }

    /** Semua tab dicoba disimpan, walau salah satunya gagal. */
    private fun saveAll(): Boolean = tabs.map { save(it) }.all { it }

    private fun close(tab: Tab) {
        if (textOf(tab) == tab.saved) return remove(tab)
        AlertDialog.Builder(this).setTitle("Simpan perubahan ${tab.file.name}?")
            .setPositiveButton("Simpan") { _, _ -> if (save(tab)) remove(tab) }
            .setNegativeButton("Buang") { _, _ -> remove(tab) }
            .setNeutralButton("Batal", null)
            .show()
    }

    private fun remove(tab: Tab) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        tabs.removeAt(index)
        if (tab === active) {
            active = null
            show(tabs.getOrNull(index) ?: tabs.lastOrNull())
        }
        renderTabs()
    }

    /** Menutup tab yang filenya sudah dihapus, dipindah, atau diganti nama. */
    private fun closeMissing() {
        tabs.filter { !it.file.exists() }.forEach { remove(it) }
    }

    private fun renderCrumbs() {
        val file = active?.file
        crumbs.visibility = if (file == null) View.GONE else View.VISIBLE
        if (file == null) return
        val home = File(filesDir, "home").path + "/"
        val storage = Environment.getExternalStorageDirectory().path + "/"
        val path = if (file.path.startsWith(home)) "Home/" + file.path.removePrefix(home)
        else file.path.removePrefix(storage)
        val text = SpannableStringBuilder(path.substringBeforeLast('/', "").replace("/", "  \u203A  "))
        if (text.isNotEmpty()) text.append("  \u203A  ")
        FileBadge.of(file)?.let { (badge, color) ->
            val start = text.length
            text.append(badge)
            text.setSpan(ForegroundColorSpan(color), start, text.length, 0)
            text.append("  ")
        }
        crumbs.text = text.append(file.name)
    }

    private fun tabMenu(anchor: View, tab: Tab) {
        val menu = PopupMenu(this, anchor)
        listOf("Simpan", "Format dokumen", "Rename simbol", "Undo", "Redo").forEach { menu.menu.add(it) }
        menu.setOnMenuItemClickListener {
            when (it.title.toString()) {
                "Simpan" -> if (Prefs.flag(this, "formatOnSave") && editor.editorLanguage is LspLanguage &&
                    editor.formatCodeAsync()
                ) saveAfterFormat(tab) else if (save(tab)) toast("Tersimpan: ${tab.file.name}")
                "Format dokumen" -> when {
                    editor.editorLanguage !is LspLanguage -> toast("Format belum tersedia untuk file ini")
                    !editor.formatCodeAsync() -> toast("Format masih berjalan")
                }
                "Rename simbol" -> renameSymbol()
                "Undo" -> editor.undo()
                else -> editor.redo()
            }
            true
        }
        menu.show()
    }

    private fun renderTabs() {
        renderCrumbs()
        tabBar.removeAllViews()
        if (tabs.isEmpty()) {
            tabBar.addView(label("Limone Kode Editor", 16f), LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            return
        }
        tabs.forEach { tab ->
            // Nama kembar dibedakan dengan nama foldernya
            val twin = tabs.any { it !== tab && it.file.name == tab.file.name }
            val name = if (twin) "${tab.file.parentFile?.name}/${tab.file.name}" else tab.file.name
            val item = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                if (tab === active) background = LayerDrawable(
                    arrayOf(ColorDrawable(Color.parseColor("#746EF2")), ColorDrawable(Color.parseColor("#0B0C0F")))
                ).apply { setLayerInset(1, 0, dp(2), 0, 0) }
                FileBadge.of(tab.file)?.let { (badge, color) ->
                    addView(label(badge, 12f).apply {
                        setTextColor(color)
                        typeface = Typeface.DEFAULT_BOLD
                        setPadding(dp(12), 0, 0, 0)
                    }, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
                }
                addView(label(name, 14f).apply {
                    isSingleLine = true
                    setPadding(dp(12), 0, dp(4), 0)
                }, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
                // Titik = belum disimpan; keduanya menutup tab bila diketuk
                addView(label(if (tab.dirty) "\uEA71" else "\uEA76", 14f).apply {
                    typeface = icons
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, 0)
                    contentDescription = "Tutup $name"
                    setOnClickListener { close(tab) }
                }, LinearLayout.LayoutParams(dp(32), MATCH_PARENT))
                // Acuan tidak punya tombol di bar atas: aksi file ada di tab aktif
                setOnClickListener { if (tab === active) tabMenu(it, tab) else show(tab) }
            }
            tabBar.addView(item, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            if (tab === active) item.post {
                tabScroll.requestChildRectangleOnScreen(item, android.graphics.Rect(0, 0, item.width, item.height), false)
            }
        }
    }

    override fun onPause() {
        // Keluar aplikasi tetap menyimpan, supaya tidak hilang bila proses dimatikan Android
        saveAll()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            settings.visibility == View.VISIBLE -> settings.visibility = View.GONE
            drawer.visibility == View.VISIBLE -> showDrawer(false)
            terminal.visibility == View.VISIBLE -> terminal.hide()
            logScroll.visibility == View.VISIBLE -> logScroll.visibility = View.GONE
            else -> super.onBackPressed()
        }
    }

    /** Membuka terminal; bootstrap dipasang dulu bila belum ada. */
    private fun openTerminal() {
        lsp.hidePopups()
        val bootstrap = terminalBootstrap
        if (bootstrap.installed) {
            logScroll.visibility = View.GONE
            terminal.show(explorer.workspaceDir)
            return
        }
        testButton.isEnabled = false
        logView.text = ""
        logScroll.visibility = View.VISIBLE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread {
            val result = runCatching { bootstrap.install(::log) }
            runOnUiThread {
                testButton.isEnabled = true
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                result.onSuccess { if (bootstrap.installed) openTerminal() else log("GAGAL: bootstrap tidak lengkap") }
                    .onFailure { log("GAGAL: $it") }
            }
        }
    }

    private fun log(line: String) {
        runOnUiThread {
            logView.append(line + "\n")
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun label(value: String, size: Float) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Color.parseColor("#E6E8EE"))
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(14), 0)
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        editor.removeCallbacks(checkDirty)
        lsp.stop()
        editor.release()
        terminal.close()
        super.onDestroy()
    }

    private companion object {
        const val ACTIVITY_BAR_LEFT = true
        private const val INCOMING_REQUEST = 2
        val PANEL = Color.parseColor("#11141D")
    }
}
