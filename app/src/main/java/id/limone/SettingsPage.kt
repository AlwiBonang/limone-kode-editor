package id.limone

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Semua pilihan yang disimpan di HP. */
object Prefs {
    const val DEFAULT_KEYS = "Tab Esc \u2190 \u2192 \u2191 \u2193 { } < > ( ) / = \" '"
    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun flag(context: Context, key: String, default: Boolean = false) = prefs(context).getBoolean(key, default)
    fun number(context: Context, key: String, default: Int) = prefs(context).getInt(key, default)
    fun set(context: Context, key: String, value: Boolean) = prefs(context).edit().putBoolean(key, value).apply()
    fun text(context: Context, key: String, default: String) = prefs(context).getString(key, default) ?: default
    fun set(context: Context, key: String, value: String) = prefs(context).edit().putString(key, value).apply()
    fun set(context: Context, key: String, value: Int) = prefs(context).edit().putInt(key, value).apply()
}

/** Halaman Settings penuh, mengikuti docs/referensi/pengaturan.png. */
class SettingsPage(
    context: Context,
    /** Menerapkan ukuran font, tab size, dan word wrap ke editor. */
    private val applyEditor: () -> Unit,
    private val restart: () -> Unit,
    private val servers: () -> List<Pair<String, Boolean>>,
    private val install: (String) -> Unit,
    private val importFont: () -> Unit
) : LinearLayout(context) {
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private var query = ""

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#0B0C0F"))
        isClickable = true
        visibility = View.GONE
        val top = LinearLayout(context).apply {
            addView(text("\u2190", 22f).apply {
                gravity = Gravity.CENTER
                contentDescription = "Kembali"
                setOnClickListener { this@SettingsPage.visibility = View.GONE }
            }, LayoutParams(dp(52), dp(52)))
            addView(text("Settings", 19f).apply { typeface = Typeface.DEFAULT_BOLD }, LayoutParams(0, dp(52), 1f))
        }
        addView(top)
        val search = EditText(context).apply {
            hint = "Cari pengaturan"
            textSize = 14f
            isSingleLine = true
            setTextColor(Color.parseColor("#E6E8EE"))
            setHintTextColor(Color.parseColor("#9AA0AC"))
            background = round("#303238", 24)
            setPadding(dp(18), 0, dp(18), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s.toString().trim()
                    render()
                }
            })
        }
        addView(search, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)).apply { setMargins(dp(14), 0, dp(14), dp(6)) })
        addView(ScrollView(context).apply { addView(body) }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun open() {
        visibility = View.VISIBLE
        render()
    }

    private fun render() {
        body.removeAllViews()
        section("Editor", listOf(
            "Ukuran font" to stepper("fontSize", 14) { applyEditor() },
            "Font" to value("${FONTS[Prefs.number(context, "font", 0)]}  \u203A") { chooseFont() },
            "Tab size" to value("${Prefs.number(context, "tabSize", 4)}  \u203A") { chooseTab() },
            "Word wrap" to toggle("wordWrap", false) { applyEditor() },
            "Simpan otomatis" to toggle("autoSave", false) {},
            "Format saat simpan" to toggle("formatOnSave", false) {},
            "Tombol pintasan" to value("${keyCount()}  \u203A") { editKeys() }
        ))
        section("Language server", listOf(
            "Autocomplete LSP" to toggle("lsp", true) { restart() },
            "Warna semantik" to toggle("semantic", true) { restart() }
        ) + servers().map { (name, installed) ->
            name to if (installed) value("Terpasang  \u22EF") { confirmRestart(name) }
            else value("Pasang") { install(name) }.apply { setTextColor(Color.parseColor("#A8A4FF")) }
        })
        section("Terminal", listOf(
            "Ukuran font" to stepper("termFont", 12) {},
            "Tombol tambahan" to toggle("termKeys", true) {}
        ))
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        section("Tentang", listOf("Versi, lisensi, atribusi" to value("$version  \u203A") { about(version) }))
    }

    private fun section(title: String, rows: List<Pair<String, View>>) {
        val shown = rows.filter { it.first.contains(query, true) || title.contains(query, true) }
        if (shown.isEmpty()) return
        body.addView(text(title, 13f).apply {
            setTextColor(Color.parseColor("#A8C7FA"))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(24), dp(14), 0, dp(6))
        })
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = round("#15181F", 12)
        }
        shown.forEachIndexed { index, (name, control) ->
            if (index > 0) card.addView(View(context).apply {
                setBackgroundColor(Color.parseColor("#242833"))
            }, LayoutParams(LayoutParams.MATCH_PARENT, 1))
            card.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(12), 0)
                addView(text(name, 14f), LayoutParams(0, dp(52), 1f))
                addView(control)
            })
        }
        body.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(14), 0, dp(14), 0)
        })
    }

    private fun stepper(key: String, default: Int, changed: () -> Unit) = LinearLayout(context).apply {
        background = round("#1F222A", 8)
        val number = value("${Prefs.number(context, key, default)}") {}
        fun change(by: Int) {
            val size = (Prefs.number(context, key, default) + by).coerceIn(8, 32)
            Prefs.set(context, key, size)
            number.text = "$size"
            changed()
        }
        addView(value("\u2212") { change(-1) }.apply { contentDescription = "Perkecil font" })
        addView(number)
        addView(value("+") { change(1) }.apply { contentDescription = "Perbesar font" })
    }

    private fun toggle(key: String, default: Boolean, changed: () -> Unit) = Switch(context).apply {
        isChecked = Prefs.flag(context, key, default)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.parseColor("#9AA0AC")))
        trackTintList = ColorStateList(states, intArrayOf(Color.parseColor("#746EF2"), Color.parseColor("#50535C")))
        setOnCheckedChangeListener { _, value ->
            Prefs.set(context, key, value)
            changed()
        }
    }

    private fun value(label: String, action: () -> Unit) = text(label, 14f).apply {
        setTextColor(Color.parseColor("#9AA0AC"))
        gravity = Gravity.CENTER
        minWidth = dp(40)
        minHeight = dp(40)
        setOnClickListener { action() }
    }

    private fun keyCount(): String {
        if (Prefs.number(context, "keyRows", 2) == 0) return "Disembunyikan"
        val keys = Prefs.text(context, "keys", Prefs.DEFAULT_KEYS).split(Regex("\\s+"))
        return "${keys.count { it.isNotEmpty() }} tombol"
    }

    private fun chooseFont() {
        AlertDialog.Builder(context).setTitle("Font").setItems(arrayOf(FONTS[0], FONTS[1], "Impor .ttf / .otf")) { _, i ->
            if (i == 2) importFont() else {
                Prefs.set(context, "font", i)
                applyEditor()
                render()
            }
        }.show()
    }

    private fun editKeys() {
        val input = EditText(context).apply { setText(Prefs.text(context, "keys", Prefs.DEFAULT_KEYS)) }
        fun save(keys: String, rows: Int) {
            Prefs.set(context, "keys", keys)
            Prefs.set(context, "keyRows", rows)
            applyEditor()
            render()
        }
        AlertDialog.Builder(context).setTitle("Tombol pintasan (pisahkan dengan spasi)").setView(input)
            .setPositiveButton("Lanjut") { _, _ ->
                val rows = arrayOf("Sembunyikan", "1 baris", "2 baris", "3 baris")
                AlertDialog.Builder(context).setTitle("Jumlah baris")
                    .setItems(rows) { _, i -> save(input.text.toString(), i) }.show()
            }
            .setNeutralButton("Bawaan") { _, _ -> save(Prefs.DEFAULT_KEYS, 2) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun chooseTab() {
        val sizes = arrayOf("2", "4", "8")
        AlertDialog.Builder(context).setTitle("Tab size").setItems(sizes) { _, index ->
            Prefs.set(context, "tabSize", sizes[index].toInt())
            applyEditor()
            render()
        }.show()
    }

    private fun confirmRestart(name: String) {
        AlertDialog.Builder(context).setTitle(name)
            .setItems(arrayOf("Mulai ulang server")) { _, _ -> restart() }.show()
    }

    private fun about(version: String?) {
        AlertDialog.Builder(context).setTitle("Limone $version")
            .setMessage("sora-editor (LGPL-2.1)\nCodicons (CC BY 4.0)\nJetBrains Mono (OFL 1.1)")
            .setPositiveButton("Tutup", null).show()
    }

    private fun text(label: String, size: Float) = TextView(context).apply {
        text = label
        textSize = size
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(Color.parseColor("#E6E8EE"))
    }

    private fun round(color: String, radius: Int) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(radius).toFloat()
    }

    private val FONTS get() = arrayOf("JetBrains Mono", "Monospace sistem", "Impor")

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
