package id.limone

import android.content.Context
import android.graphics.Color
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Pilihan Language Server yang disimpan di HP. */
object ServerPrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("server", Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean("enabled", true)
    fun semantic(context: Context) = prefs(context).getBoolean("semantic", true)
    fun set(context: Context, key: String, value: Boolean) = prefs(context).edit().putBoolean(key, value).apply()
}

/** Panel Settings bagian Language Server. [restart] menerapkan perubahan ke file aktif. */
class ServerSettings(context: Context, private val restart: () -> Unit) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        setPadding(dp(14), dp(10), dp(14), 0)
        addView(text("Language Server", 18f), row())
        toggle("Aktifkan IntelliSense", "enabled", ServerPrefs.enabled(context))
        toggle("Warna semantik", "semantic", ServerPrefs.semantic(context))
        addView(text("Mulai ulang server", 15f).apply {
            setTextColor(Color.parseColor("#6CB6FF"))
            setOnClickListener { restart() }
        }, row())
    }

    private fun toggle(title: String, key: String, checked: Boolean) {
        val view = Switch(context).apply {
            text = title
            textSize = 15f
            setTextColor(Color.parseColor("#E6E8EE"))
            isChecked = checked
            setOnCheckedChangeListener { _, value ->
                ServerPrefs.set(context, key, value)
                restart()
            }
        }
        addView(view, row())
    }

    private fun row() = LayoutParams(LayoutParams.MATCH_PARENT, dp(48))

    private fun text(value: String, size: Float) = TextView(context).apply {
        text = value
        textSize = size
        gravity = android.view.Gravity.CENTER_VERTICAL
        setTextColor(Color.parseColor("#E6E8EE"))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
