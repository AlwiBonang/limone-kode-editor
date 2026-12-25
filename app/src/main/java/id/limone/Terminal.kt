package id.limone

import kotlin.math.roundToInt
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File

/** Beberapa sesi bash dari bootstrap. Sesi tetap hidup saat panel disembunyikan. */
class Terminal(
    private val activity: Activity,
    private val bootstrap: Bootstrap,
    icons: Typeface,
    mono: Typeface
) : LinearLayout(activity), TerminalViewClient, TerminalSessionClient {

    private val view = TerminalView(activity, null)
    private class Tab(val number: Int, var session: TerminalSession, var name: String = "bash $number")

    private val sessions = mutableListOf<Tab>()
    private var active: Tab? = null
    private val session: TerminalSession? get() = active?.session
    private val tabs = LinearLayout(activity)
    private var directory: File? = null
    private var textSize = dp(Prefs.number(activity, "termFont", 12))
    private lateinit var keyBar: HorizontalScrollView
    private var ctrl = false
    private var alt = false
    private val ctrlKey: TextView
    private val altKey: TextView

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.BLACK)
        isClickable = true
        visibility = View.GONE
        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#11141D"))
            addView(HorizontalScrollView(activity).apply {
                addView(tabs, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            }, LayoutParams(0, MATCH_PARENT, 1f))
            // Sesi baru, tutup sesi, mulai ulang sesi, dan sembunyikan panel
            fun button(glyph: String, name: String, action: () -> Unit) = addView(label(glyph, 20f).apply {
                typeface = icons
                contentDescription = name
                setOnClickListener { action() }
            }, LayoutParams(dp(44), MATCH_PARENT))
            button("\uEA60", "Sesi baru") { add() }
            button("\uEA81", "Tutup sesi") { confirmRemove() }
            button("\uEB37", "Mulai ulang sesi") { restart() }
            button("\uEA76", "Sembunyikan terminal") { hide() }
        }
        addView(header, LayoutParams(MATCH_PARENT, dp(48)))
        view.setTerminalViewClient(this)
        view.setTextSize(textSize)
        view.setTypeface(mono)
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        addView(view, LayoutParams(MATCH_PARENT, 0, 1f))

        val keys = LinearLayout(activity)
        fun key(name: String, action: () -> Unit) = label(name, 14f).apply {
            gravity = Gravity.CENTER
            setOnClickListener { action() }
            keys.addView(this, LayoutParams(dp(48), MATCH_PARENT))
        }
        key("Esc") { press(KeyEvent.KEYCODE_ESCAPE) }
        key("Tab") { press(KeyEvent.KEYCODE_TAB) }
        ctrlKey = key("Ctrl") { ctrl = !ctrl; highlight() }
        altKey = key("Alt") { alt = !alt; highlight() }
        key("\u2190") { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        key("\u2191") { press(KeyEvent.KEYCODE_DPAD_UP) }
        key("\u2193") { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        key("\u2192") { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        listOf("/", "-", "|", "~").forEach { symbol ->
            key(symbol) { view.inputCodePoint(symbol[0].code, false, false) }
        }
        keyBar = HorizontalScrollView(activity).apply {
            setBackgroundColor(Color.parseColor("#11141D"))
            addView(keys, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        addView(keyBar, LayoutParams(MATCH_PARENT, dp(44)))
    }

    /** Sesi baru mulai di folder [dir]; sesi yang sudah ada dipakai lagi. */
    fun show(dir: File) {
        directory = dir
        visibility = View.VISIBLE
        textSize = dp(Prefs.number(activity, "termFont", 12))
        view.setTextSize(textSize)
        keyBar.visibility = if (Prefs.flag(activity, "termKeys", true)) View.VISIBLE else View.GONE
        if (sessions.isEmpty()) add()
        view.requestFocus()
        keyboard(true)
    }

    fun hide() {
        keyboard(false)
        visibility = View.GONE
    }

    /** Mematikan semua sesi. */
    fun close() {
        sessions.forEach { it.session.finishIfRunning() }
        sessions.clear()
        active = null
    }

    private fun add() {
        // Nomor terkecil yang belum dipakai
        val number = generateSequence(1) { it + 1 }.first { n -> sessions.none { it.number == n } }
        val tab = Tab(number, create())
        sessions.add(tab)
        select(tab)
    }

    private fun select(tab: Tab) {
        active = tab
        view.attachSession(tab.session)
        view.onScreenUpdated()
        drawTabs()
    }

    private fun confirmRemove() {
        val tab = active ?: return
        if (!tab.session.isRunning) {
            remove(tab)
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("Tutup sesi ${tab.name}?")
            .setMessage("Proses di sesi ini akan dihentikan.")
            .setPositiveButton("Tutup") { _, _ -> remove(tab) }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Menutup sesi terakhir sekaligus menyembunyikan panel. */
    private fun remove(tab: Tab) {
        val index = sessions.indexOf(tab)
        if (index < 0) return
        tab.session.finishIfRunning()
        sessions.removeAt(index)
        if (sessions.isEmpty()) {
            active = null
            drawTabs()
            hide()
        } else if (tab === active) {
            select(sessions[index.coerceAtMost(sessions.lastIndex)])
        } else {
            drawTabs()
        }
    }

    private fun restart() {
        val tab = active ?: return
        tab.session.finishIfRunning()
        tab.session = create()
        select(tab)
    }

    private fun create(): TerminalSession {
        val dir = directory?.takeIf { it.isDirectory && it.canRead() } ?: bootstrap.home
        return TerminalSession(bootstrap.bash, dir.path, arrayOf("-bash"), bootstrap.terminalEnvironment(), 2000, this)
    }

    /** Nama kosong mengembalikan nama bawaan. */
    private fun rename(tab: Tab) {
        val input = EditText(activity).apply {
            setSingleLine()
            setText(tab.name)
            selectAll()
        }
        AlertDialog.Builder(activity)
            .setTitle("Ganti nama sesi")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                tab.name = input.text.toString().trim().ifEmpty { "bash ${tab.number}" }
                drawTabs()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun drawTabs() {
        tabs.removeAllViews()
        sessions.forEach { tab ->
            val name = if (tab.session.isRunning || tab.session.emulator == null) tab.name else "${tab.name} (selesai)"
            tabs.addView(label(name, 14f).apply {
                setPadding(dp(14), 0, dp(14), 0)
                if (tab === active) setBackgroundColor(Color.parseColor("#1D3053"))
                setOnClickListener {
                    select(tab)
                    view.requestFocus()
                }
                setOnLongClickListener {
                    rename(tab)
                    true
                }
            }, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
    }

    private fun keyboard(show: Boolean) {
        val input = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (show) view.post { input.showSoftInput(view, 0) } else input.hideSoftInputFromWindow(windowToken, 0)
    }

    private fun press(code: Int) {
        var mod = 0
        if (readControlKey()) mod = mod or KeyHandler.KEYMOD_CTRL
        if (readAltKey()) mod = mod or KeyHandler.KEYMOD_ALT
        if (session?.isRunning == true) view.handleKeyCode(code, mod)
    }

    private fun highlight() {
        ctrlKey.setBackgroundColor(if (ctrl) Color.parseColor("#1D3053") else Color.TRANSPARENT)
        altKey.setBackgroundColor(if (alt) Color.parseColor("#1D3053") else Color.TRANSPARENT)
    }

    private fun label(value: String, size: Float) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(Color.parseColor("#E6E8EE"))
        gravity = Gravity.CENTER
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    // Ctrl dan Alt berlaku untuk satu tombol berikutnya
    override fun readControlKey(): Boolean = ctrl.also { if (it) { ctrl = false; highlight() } }
    override fun readAltKey(): Boolean = alt.also { if (it) { alt = false; highlight() } }
    override fun readShiftKey() = false
    override fun readFnKey() = false

    override fun onScale(scale: Float): Float {
        if (scale in 0.9f..1.1f) return scale
        textSize = (textSize + if (scale > 1f) 2 else -2).coerceIn(dp(8), dp(28))
        view.setTextSize(textSize)
        // Hasil cubit disimpan supaya sama dengan angka di Settings
        Prefs.set(activity, "termFont", (textSize / activity.resources.displayMetrics.density).roundToInt())
        return 1f
    }

    override fun onSingleTapUp(e: MotionEvent) {
        view.requestFocus()
        keyboard(true)
    }

    /** Setelah shell keluar, Enter memulai sesi baru. */
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
        if (keyCode != KeyEvent.KEYCODE_ENTER || session.isRunning) return false
        restart()
        return true
    }

    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false
    override fun onEmulatorSet() {}

    override fun onTextChanged(changedSession: TerminalSession) {
        if (changedSession === session) view.onScreenUpdated()
    }

    override fun onTitleChanged(changedSession: TerminalSession) {}
    override fun onSessionFinished(finishedSession: TerminalSession) = drawTabs()

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("terminal", text))
    }

    override fun onPasteTextFromClipboard(session: TerminalSession) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val value = clipboard.primaryClip?.getItemAt(0)?.coerceToText(activity) ?: return
        session.emulator?.paste(value.toString())
    }

    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) = view.invalidate()
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun getTerminalCursorStyle(): Int? = null

    override fun logError(tag: String?, message: String?) {}
    override fun logWarn(tag: String?, message: String?) {}
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
    override fun logStackTrace(tag: String?, e: Exception?) {}
}
