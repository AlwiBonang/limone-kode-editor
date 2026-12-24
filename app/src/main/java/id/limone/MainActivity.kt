package id.limone

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.SchemeVS2019
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var editor: CodeEditor
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var testButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mono = Typeface.createFromAsset(assets, "fonts/JetBrainsMono-Regular.ttf")
        val codicon = Typeface.createFromAsset(assets, "fonts/codicon.ttf")
        window.statusBarColor = PANEL

        val menu = label("\uEB94", 22f).apply {
            typeface = codicon
            setOnClickListener { toast("Explorer menyusul di tahap 2") }
        }
        val title = label("Limone Kode Editor", 16f)
        testButton = label("Uji Node", 14f).apply {
            setTextColor(Color.parseColor("#ABCDF9"))
            setOnClickListener { testNode() }
        }
        val bar = LinearLayout(this).apply {
            setBackgroundColor(PANEL)
            gravity = Gravity.CENTER_VERTICAL
            addView(menu, LinearLayout.LayoutParams(dp(52), MATCH_PARENT))
            addView(title, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(testButton, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }

        editor = CodeEditor(this).apply {
            setTypefaceText(mono)
            setTypefaceLineNumber(mono)
            setTextSize(14f)
            setColorScheme(SchemeVS2019())
            setText("export function App() {\n  return <h1>Limone</h1>\n}\n")
        }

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

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0C0F"))
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)))
            addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, dp(220)))
        })
    }

    private fun testNode() {
        testButton.isEnabled = false
        logView.text = ""
        logScroll.visibility = View.VISIBLE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread {
            try {
                val bootstrap = Bootstrap(applicationContext)
                bootstrap.install(::log)
                val code = bootstrap.shell(
                    "echo \"node \$(node -v)\"; echo \"npm \$(npm -v)\"; git --version; " +
                        "node -e 'console.log(process.platform, process.arch)'",
                    ::log
                )
                log("Selesai, kode keluar $code")
            } catch (e: Exception) {
                log("GAGAL: $e")
            } finally {
                runOnUiThread {
                    testButton.isEnabled = true
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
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
        editor.release()
        super.onDestroy()
    }

    private companion object {
        val PANEL = Color.parseColor("#11141D")
    }
}
