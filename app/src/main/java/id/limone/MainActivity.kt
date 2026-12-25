package id.limone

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
    private lateinit var keys: HorizontalScrollView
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
        val saveButton = label("\uEB4B", 20f).apply {
            typeface = codicon
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 0)
            contentDescription = "Simpan"
            setOnClickListener {
                val tab = active
                if (tab == null) toast("Belum ada file terbuka")
                else if (save(tab)) toast("Tersimpan: ${tab.file.name}")
            }
        }
        val quickButton = label("\uEA6D", 20f).apply {
            typeface = codicon
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 0)
            contentDescription = "Buka cepat"
            setOnClickListener { explorer.quickOpen() }
        }
        val formatButton = label("\uEBCF", 20f).apply {
            typeface = codicon
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 0)
            contentDescription = "Format dokumen"
            setOnClickListener {
                // Hanya server bahasa yang bisa memformat; tanpa itu formatter sora tidak melakukan apa-apa
                when {
                    active == null -> toast("Belum ada file terbuka")
                    editor.editorLanguage !is LspLanguage -> toast("Format belum tersedia untuk file ini")
                    !editor.formatCodeAsync() -> toast("Format masih berjalan")
                }
            }
        }
        testButton = label("\uEA85", 20f).apply {
            typeface = codicon
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 0)
            contentDescription = "Terminal"
            setOnClickListener { openTerminal() }
        }
        val bar = LinearLayout(this).apply {
            setBackgroundColor(PANEL)
            gravity = Gravity.CENTER_VERTICAL
            addView(menu, LinearLayout.LayoutParams(dp(52), MATCH_PARENT))
            addView(tabScroll, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(quickButton, LinearLayout.LayoutParams(dp(44), MATCH_PARENT))
            addView(formatButton, LinearLayout.LayoutParams(dp(44), MATCH_PARENT))
            addView(saveButton, LinearLayout.LayoutParams(dp(44), MATCH_PARENT))
            addView(testButton, LinearLayout.LayoutParams(dp(44), MATCH_PARENT))
        }

        editor = CodeEditor(this).apply {
            setTypefaceText(mono)
            setTypefaceLineNumber(mono)
            setTextSize(14f)
            setColorScheme(SchemeVS2019())
            isEditable = false
        }
        Syntax.setup(assets, editor).onFailure { toast("Warna sintaks gagal dimuat: ${it.message}") }
        val completion = CompletionPopup(editor, codicon, mono)
        editor.replaceComponent(EditorAutoCompletion::class.java, completion)
        // Perbandingan ditunda sebentar supaya mengetik di file besar tidak tersendat
        editor.subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
            editor.removeCallbacks(checkDirty)
            editor.postDelayed(checkDirty, 300)
        }
        keys = buildKeys()
        crumbs = label("", 12f).apply {
            setBackgroundColor(PANEL)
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
            addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, dp(44)))
            addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, dp(220)))
        }
        drawer = buildDrawer(codicon)
        terminalBootstrap = Bootstrap(applicationContext)
        terminal = Terminal(this, terminalBootstrap, codicon, mono)
        lsp = Lsp(this, terminalBootstrap, editor, completion) { line ->
            runOnUiThread { logScroll.visibility = View.VISIBLE }
            log(line)
        }
        setContentView(FrameLayout(this).apply {
            addView(main)
            addView(terminal)
            addView(drawer)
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
    private fun buildKeys(): HorizontalScrollView {
        val row = LinearLayout(this)
        fun key(value: String, hint: String, icon: Boolean = false, action: () -> Unit) {
            val button = label(value, if (icon) 20f else 15f).apply {
                if (icon) typeface = icons
                gravity = Gravity.CENTER
                contentDescription = hint
                minWidth = dp(46)
                setPadding(dp(10), 0, dp(10), 0)
                setOnClickListener { action() }
            }
            row.addView(button, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        fun press(code: Int) {
            editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        key("\uEAE2", "Undo", true) { editor.undo() }
        key("\uEBB0", "Redo", true) { editor.redo() }
        key("Tab", "Tab") { editor.insertText("\t", 1) }
        key("\u2190", "Kiri") { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        key("\u2191", "Atas") { press(KeyEvent.KEYCODE_DPAD_UP) }
        key("\u2193", "Bawah") { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        key("\u2192", "Kanan") { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        listOf("<", ">", "{", "}", "(", ")", "/", "=", "\"", "'").forEach { symbol ->
            key(symbol, symbol) { editor.insertText(symbol, 1) }
        }
        return HorizontalScrollView(this).apply {
            setBackgroundColor(PANEL)
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(row, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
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
            content.addView(if (name == "Files") explorer else label("$name belum dibuat", 14f))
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
            item.setOnClickListener { select(item, name) }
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

    private fun showDrawer(show: Boolean) {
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
        crumbs.text = path.replace("/", "  \u203A  ")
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
                if (tab === active) setBackgroundColor(Color.parseColor("#0B0C0F"))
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
                setOnClickListener { show(tab) }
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
