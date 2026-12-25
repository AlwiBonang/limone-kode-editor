package id.limone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.caverock.androidsvg.SVG
import java.io.File

/** Pilihan tema warna, font, dan tema ikon beserta file yang diimpor. */
object Appearance {
    class Choice(val id: String, val name: String)

    private fun themeFolder(context: Context) = File(context.filesDir, "themes")
    private fun fontFolder(context: Context) = File(context.filesDir, "fonts")
    private fun iconFolder(context: Context) = File(context.filesDir, "iconthemes")

    // ---- Tema warna ----

    private val builtinThemes = listOf(
        Choice("darkplus", "Dark+ (bawaan)"), Choice("darcula", "Darcula"),
        Choice("solarized-dark", "Solarized Dark"), Choice("quiet-light", "Quiet Light")
    )

    fun themes(context: Context) = builtinThemes +
        themeFolder(context).listFiles().orEmpty().filter { it.extension == "json" }.sortedBy { it.name }
            .map { Choice("user:${it.nameWithoutExtension}", ThemeData.parse(it.readText(), it.nameWithoutExtension).name) }

    fun themeId(context: Context) = Prefs.text(context, "theme", "darkplus")

    fun themeName(context: Context) = themes(context).firstOrNull { it.id == themeId(context) }
        ?.name?.removeSuffix(" (bawaan)") ?: "Dark+"

    fun themeText(context: Context, id: String): String = when {
        id.startsWith("user:") -> File(themeFolder(context), id.removePrefix("user:") + ".json").readText()
        id == "darkplus" -> context.assets.open("textmate/dark_plus.json").bufferedReader().use { it.readText() }
        else -> context.assets.open("themes/$id.json").bufferedReader().use { it.readText() }
    }

    private var cached: Pair<String, ThemeData>? = null

    /** Tema aktif; bila filenya rusak atau hilang, kembali ke Dark+. */
    fun theme(context: Context): ThemeData {
        val id = themeId(context)
        cached?.takeIf { it.first == id }?.let { return it.second }
        val data = runCatching { ThemeData.parse(themeText(context, id)) }
            .getOrElse { ThemeData.parse(themeText(context, "darkplus")) }
        cached = id to data
        return data
    }

    fun forgetTheme() {
        cached = null
    }

    fun importTheme(context: Context, source: File, name: String): List<String> =
        ThemeImport.run(source, name, File(context.cacheDir, "theme-import"), themeFolder(context))
            .map { "user:$it" }.also { cached = null }

    fun deleteTheme(context: Context, id: String) {
        File(themeFolder(context), id.removePrefix("user:") + ".json").delete()
        if (themeId(context) == id) Prefs.set(context, "theme", "darkplus")
        cached = null
    }

    // ---- Font ----

    private fun hasUbuntu(context: Context) = context.assets.list("fonts").orEmpty().contains(UBUNTU)

    fun fonts(context: Context): List<Choice> {
        val old = File(context.filesDir, "font.ttf")
        // Font yang diimpor versi lama dipindahkan ke folder font
        if (old.isFile) {
            fontFolder(context).mkdirs()
            old.renameTo(File(fontFolder(context), "Impor.ttf"))
        }
        return listOfNotNull(
            Choice("jetbrains", "JetBrains Mono"),
            Choice("ubuntu", "Ubuntu").takeIf { hasUbuntu(context) },
            Choice("system", "Monospace sistem")
        ) + fontFolder(context).listFiles().orEmpty().sortedBy { it.name }
            .map { Choice("file:${it.name}", it.nameWithoutExtension) }
    }

    fun fontId(context: Context): String {
        val saved = Prefs.text(context, "fontId", "")
        if (saved.isNotEmpty()) return saved
        return when (Prefs.number(context, "font", 0)) {
            1 -> "system"
            2 -> "file:Impor.ttf"
            else -> "jetbrains"
        }
    }

    fun fontName(context: Context) =
        fonts(context).firstOrNull { it.id == fontId(context) }?.name ?: "JetBrains Mono"

    fun font(context: Context, id: String = fontId(context)): Typeface {
        fun jetbrains() = Typeface.createFromAsset(context.assets, "fonts/JetBrainsMono-Regular.ttf")
        return runCatching {
            when {
                id == "system" -> Typeface.MONOSPACE
                id == "ubuntu" -> Typeface.createFromAsset(context.assets, "fonts/$UBUNTU")
                id.startsWith("file:") -> Typeface.createFromFile(File(fontFolder(context), id.removePrefix("file:")))
                else -> jetbrains()
            }
        }.getOrElse { jetbrains() }
    }

    fun importFont(context: Context, source: File, name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        require(extension == "ttf" || extension == "otf") { "Pilih file .ttf atau .otf" }
        require(source.length() < 30_000_000) { "File font terlalu besar" }
        // File yang bukan font dilempar di sini
        Typeface.Builder(source).build() ?: error("File itu bukan font yang bisa dibaca")
        fontFolder(context).mkdirs()
        val target = File(fontFolder(context), name.substringAfterLast('/'))
        source.copyTo(target, overwrite = true)
        return "file:${target.name}"
    }

    fun deleteFont(context: Context, id: String) {
        File(fontFolder(context), id.removePrefix("file:")).delete()
        if (fontId(context) == id) Prefs.set(context, "fontId", "jetbrains")
    }

    // ---- Tema ikon file ----

    fun iconThemes(context: Context) = listOf(Choice("", "Bawaan")) +
        iconFolder(context).listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }
            .map { Choice(it.name, it.name) }

    fun iconThemeId(context: Context) = Prefs.text(context, "iconTheme", "")

    fun iconThemeName(context: Context) = iconThemeId(context).ifEmpty { "Bawaan" }

    private var icons: Pair<String, IconTheme?>? = null
    private val bitmaps = LruCache<String, Bitmap>(300)

    fun iconTheme(context: Context, id: String = iconThemeId(context)): IconTheme? {
        icons?.takeIf { it.first == id }?.let { return it.second }
        val theme = if (id.isEmpty()) null else runCatching { IconTheme.load(File(iconFolder(context), id)) }.getOrNull()
        icons = id to theme
        return theme
    }

    /** Dijalankan di thread latar belakang. */
    fun importIcons(context: Context, source: File, name: String): String {
        val id = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-', '.').ifEmpty { "ikon" }
        val temp = File(context.cacheDir, "icon-import")
        temp.deleteRecursively()
        temp.mkdirs()
        try {
            Archive.extract(source, temp)
            IconTheme.load(temp)
            val target = File(iconFolder(context), id)
            target.deleteRecursively()
            target.parentFile?.mkdirs()
            check(temp.renameTo(target) || temp.copyRecursively(target, true)) { "Gagal menyimpan tema ikon" }
        } finally {
            temp.deleteRecursively()
        }
        icons = null
        bitmaps.evictAll()
        return id
    }

    fun deleteIcons(context: Context, id: String) {
        if (id.isEmpty()) return
        File(iconFolder(context), id).deleteRecursively()
        if (iconThemeId(context) == id) Prefs.set(context, "iconTheme", "")
        icons = null
        bitmaps.evictAll()
    }

    /** Ikon dari tema impor; null berarti pakai ikon bawaan Limone. */
    fun iconView(
        context: Context, name: String, directory: Boolean, open: Boolean = false, size: Int = 18,
        themeId: String = iconThemeId(context)
    ): View? {
        val theme = iconTheme(context, themeId) ?: return null
        val icon = runCatching { theme.icon(name, directory, open) }.getOrNull() ?: return null
        val pixels = (size * context.resources.displayMetrics.density).toInt()
        val glyph = icon.glyph
        if (glyph != null) return runCatching {
            TextView(context).apply {
                typeface = Typeface.createFromFile(theme.drawable(icon.font!!))
                text = glyph
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextSize(0, pixels * 1.2f)
                setTextColor(icon.color?.takeIf(ThemeData.Companion::isColor)?.let(ThemeData.Companion::argb) ?: Color.parseColor("#E6E8EE"))
            }
        }.getOrNull()
        val file = icon.file ?: return null
        val key = "${file.path}@$pixels"
        val bitmap = bitmaps.get(key) ?: runCatching { render(file, pixels) }.getOrNull()
            ?.also { bitmaps.put(key, it) } ?: return null
        return ImageView(context).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
    }

    private fun render(file: File, pixels: Int): Bitmap? {
        if (!file.name.endsWith(".svg", true)) {
            val source = BitmapFactory.decodeFile(file.path) ?: return null
            return Bitmap.createScaledBitmap(source, pixels, pixels, true)
        }
        if (file.length() > 1_000_000) return null
        val svg = file.inputStream().use { SVG.getFromInputStream(it) }
        if (svg.documentViewBox == null && svg.documentWidth > 0 && svg.documentHeight > 0) {
            svg.setDocumentViewBox(0f, 0f, svg.documentWidth, svg.documentHeight)
        }
        svg.setDocumentWidth("100%")
        svg.setDocumentHeight("100%")
        val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
        svg.renderToCanvas(Canvas(bitmap), RectF(0f, 0f, pixels.toFloat(), pixels.toFloat()))
        return bitmap
    }

    private const val UBUNTU = "UbuntuMono-Regular.ttf"
}
