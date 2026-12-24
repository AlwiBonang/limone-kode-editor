package id.limone

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.SchemeVS2019
import java.io.File
import java.nio.ByteBuffer
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var editor: CodeEditor
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var testButton: TextView

    private lateinit var drawer: FrameLayout
    private lateinit var explorer: Explorer
    private lateinit var titleView: TextView
    private var current: File? = null
    private var savedText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mono = Typeface.createFromAsset(assets, "fonts/JetBrainsMono-Regular.ttf")
        val codicon = Typeface.createFromAsset(assets, "fonts/codicon.ttf")
        window.statusBarColor = PANEL

        val menu = label("\uEB94", 22f).apply {
            typeface = codicon
            setOnClickListener { showDrawer(true) }
        }
        titleView = label("Limone Kode Editor", 16f).apply { isSingleLine = true }
        testButton = label("Uji Node", 14f).apply {
            setTextColor(Color.parseColor("#ABCDF9"))
            setOnClickListener { testNode() }
        }
        val bar = LinearLayout(this).apply {
            setBackgroundColor(PANEL)
            gravity = Gravity.CENTER_VERTICAL
            addView(menu, LinearLayout.LayoutParams(dp(52), MATCH_PARENT))
            addView(titleView, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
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

        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0C0F"))
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)))
            addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, dp(220)))
        }
        drawer = buildDrawer(codicon)
        setContentView(FrameLayout(this).apply {
            addView(main)
            addView(drawer)
        })
    }

    private fun buildDrawer(codicon: Typeface): FrameLayout {
        val home = File(filesDir, "home").apply { mkdirs() }
        explorer = Explorer(this, home, codicon, ::openFile, ::save, ::checkCurrent)
        val content = FrameLayout(this).apply {
            setBackgroundColor(PANEL)
            isClickable = true
        }

        val activityBar = LinearLayout(this).apply {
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
        drawer.visibility = if (show) View.VISIBLE else View.GONE
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode != Explorer.STORAGE_REQUEST) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) explorer.openStorage()
        else toast("Izin penyimpanan ditolak. Aktifkan lewat Info aplikasi > Izin.")
    }

    private fun openFile(file: File) {
        if (!save()) return
        if (file.length() > 1_000_000) return toast("File terlalu besar (maks 1 MB)")
        // Hanya UTF-8 yang valid, supaya file biner tidak rusak saat disimpan
        val value = runCatching {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.readBytes())).toString()
        }.getOrNull()
        if (value == null || '\u0000' in value) return toast("Bukan file teks")
        current = file
        editor.setText(value)
        savedText = editor.text.toString()
        titleView.text = file.name
        showDrawer(false)
    }

    /** Menyimpan file terbuka bila berubah. false berarti gagal. */
    private fun save(): Boolean {
        val file = current ?: return true
        val value = editor.text.toString()
        if (value == savedText) return true
        return runCatching { file.writeText(value) }
            .onSuccess { savedText = value }
            .onFailure { toast("Gagal menyimpan ${file.name}") }
            .isSuccess
    }

    private fun checkCurrent() {
        if (current?.exists() == false) {
            current = null
            editor.setText("")
            titleView.text = "Limone Kode Editor"
        }
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            drawer.visibility == View.VISIBLE -> showDrawer(false)
            logScroll.visibility == View.VISIBLE -> logScroll.visibility = View.GONE
            else -> super.onBackPressed()
        }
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
        const val ACTIVITY_BAR_LEFT = true
        val PANEL = Color.parseColor("#11141D")
    }
}
