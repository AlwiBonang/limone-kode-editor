package id.limone

import android.app.Activity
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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File

/** Satu sesi bash dari bootstrap. Sesi tetap hidup saat panel disembunyikan. */
class Terminal(
    private val activity: Activity,
    private val bootstrap: Bootstrap,
    icons: Typeface,
    mono: Typeface
) : LinearLayout(activity), TerminalViewClient, TerminalSessionClient {

    private val view = TerminalView(activity, null)
    private var session: TerminalSession? = null
    private var directory: File? = null
    private var textSize = dp(13)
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
            addView(label("Terminal", 16f), LayoutParams(0, MATCH_PARENT, 1f))
            // Mulai ulang sesi, dan sembunyikan panel
            addView(label("\uEB37", 20f).apply { typeface = icons; setOnClickListener { restart() } }, LayoutParams(dp(48), MATCH_PARENT))
            addView(label("\uEA76", 20f).apply { typeface = icons; setOnClickListener { hide() } }, LayoutParams(dp(48), MATCH_PARENT))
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
        addView(HorizontalScrollView(activity).apply {
            setBackgroundColor(Color.parseColor("#11141D"))
            addView(keys, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }, LayoutParams(MATCH_PARENT, dp(44)))
    }

    /** Sesi baru mulai di folder [dir]; sesi yang sudah ada dipakai lagi. */
    fun show(dir: File) {
        directory = dir
        visibility = View.VISIBLE
        if (session == null) start()
        view.requestFocus()
        keyboard(true)
    }

    fun hide() {
        keyboard(false)
        visibility = View.GONE
    }

    fun close() {
        session?.finishIfRunning()
        session = null
    }

    private fun restart() {
        close()
        start()
    }

    private fun start() {
        val dir = directory?.takeIf { it.isDirectory && it.canRead() } ?: bootstrap.home
        val new = TerminalSession(bootstrap.bash, dir.path, arrayOf("-bash"), bootstrap.terminalEnvironment(), 2000, this)
        session = new
        view.attachSession(new)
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
    override fun onSessionFinished(finishedSession: TerminalSession) {}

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
