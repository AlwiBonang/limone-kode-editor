package id.limone

import android.content.Context
import android.graphics.Color

/** Warna panel aplikasi diturunkan dari tema aktif. Warna yang tidak terdaftar dipakai apa adanya. */
object Skin {
    private var map: Map<String, Int> = emptyMap()

    /** Dipanggil sebelum tampilan dibangun. */
    fun load(context: Context) {
        map = runCatching { build(Appearance.theme(context)) }.getOrDefault(emptyMap())
    }

    fun parse(hex: String): Int = map[hex.uppercase()] ?: Color.parseColor(hex)

    private fun build(theme: ThemeData): Map<String, Int> {
        // Dark+ bawaan mempertahankan warna rancangan asli
        if (theme.name == "darkplus") return emptyMap()
        val bg = ThemeData.argb(theme.background)
        val fg = ThemeData.argb(theme.foreground)
        fun mix(a: Int, b: Int, t: Float) = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
        )
        // Warna tema yang tembus pandang dicampur ke latar supaya panel tetap pekat
        fun pick(vararg keys: String, fallback: () -> Int): Int {
            val found = keys.firstNotNullOfOrNull { theme.color(it) } ?: return fallback()
            val color = ThemeData.argb(found)
            return mix(bg, color, Color.alpha(color) / 255f)
        }
        val panel = pick("sideBar.background", "activityBar.background") { mix(bg, fg, 0.04f) }
        val card = pick("editorWidget.background") { mix(bg, fg, 0.06f) }
        val accent = pick("focusBorder", "button.background", "activityBarBadge.background") { Color.parseColor("#746EF2") }
        val selected = pick("list.activeSelectionBackground") { mix(bg, accent, 0.3f) }
        val input = pick("input.background") { mix(bg, fg, 0.14f) }
        val link = pick("textLink.foreground") { accent }
        val line = mix(bg, fg, 0.12f)
        val text = pick("sideBar.foreground") { fg }
        val soft = mix(bg, fg, 0.8f)
        val muted = mix(bg, fg, 0.62f)
        val result = HashMap<String, Int>()
        fun set(color: Int, vararg hexes: String) = hexes.forEach { result[it] = color }
        set(bg, "#0B0C0F", "#0C0E13")
        set(panel, "#11141D", "#17191E", "#1B202B", "#1E2227", "#1F222A")
        set(card, "#15181F")
        set(line, "#242833", "#2A2D34", "#2A2F3A", "#2E3440")
        set(input, "#303238")
        set(text, "#E6E8EE")
        set(soft, "#C9CCD6", "#CCCCCC", "#A9AFBA")
        set(muted, "#9AA0AC", "#8A8F9C", "#7D828C", "#555B66")
        set(link, "#A8C7FA", "#ABCDF9")
        set(accent, "#746EF2", "#8B7CF0", "#4A72F5")
        set(selected, "#1D3053", "#162643", "#2B4A8B")
        // Popup autocomplete mengikuti warna saran milik tema bila ada
        set(pick("editorSuggestWidget.background", "editorWidget.background") { panel }, "#17191E")
        set(pick("editorSuggestWidget.selectedBackground", "list.activeSelectionBackground") { selected }, "#2A2D34")
        set(pick("editorSuggestWidget.border", "editorWidget.border") { line }, "#2E3440")
        set(pick("editorSuggestWidget.highlightForeground") { accent }, "#42A5F5")
        return result
    }
}
