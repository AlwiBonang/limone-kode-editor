package id.limone

import android.content.Context
import android.graphics.Color
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel
import io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver
import io.github.rosemoe.sora.widget.CodeEditor
import org.eclipse.tm4e.core.registry.IThemeSource
import java.io.File

/** Warna sintaks: grammar TextMate dan tema Dark+ dari VS Code (assets/textmate). */
object Syntax {
    /** Dipanggil sekali per activity. Gagal dimuat berarti editor tetap polos, bukan crash. */
    fun setup(context: Context, editor: CodeEditor) = runCatching {
        FileProviderRegistry.getInstance().addFileProvider(AssetsFileResolver(context.assets))
        // GrammarRegistry harus sudah ada sebelum tema dipasang: ia hanya menerima tema lewat
        // pendengar yang didaftarkan saat pertama dibuat. Kalau terlambat, semua token putih.
        GrammarRegistry.getInstance()
        // Tema impor yang rusak tidak boleh mematikan semua warna sintaks
        applyTheme(context, editor).onFailure {
            Prefs.set(context, "theme", "darkplus")
            Appearance.forgetTheme()
            applyTheme(context, editor).getOrThrow()
        }
        GrammarRegistry.getInstance().loadGrammars("textmate/languages.json")
    }

    private val loaded = HashSet<String>()

    /** Memasang tema pilihan. Pemanggil perlu memasang ulang bahasa editor sesudahnya. */
    fun applyTheme(context: Context, editor: CodeEditor) = runCatching {
        val text = runCatching { Appearance.themeText(context, Appearance.themeId(context)) }
            .getOrElse { Appearance.themeText(context, "darkplus") }
        // ThemeRegistry tidak mengganti tema bernama sama, jadi nama mengikuti isinya
        val name = "limone-${text.hashCode()}"
        val data = Appearance.theme(context)
        val themes = ThemeRegistry.getInstance()
        if (name !in loaded) {
            val json = Json.parse(text).obj().toMutableMap<Any?, Any?>().apply { put("name", name) }
            val stream = Json.write(json).byteInputStream()
            val model = ThemeModel(IThemeSource.fromInputStream(stream, "$name.json", null), name)
            model.isDark = data.dark
            themes.loadTheme(model)
            loaded.add(name)
        }
        themes.setTheme(name)
        val scheme = TextMateColorScheme.create(themes)
        editor.colorScheme = scheme
        fun set(key: Int, hex: String?) {
            if (hex != null) scheme.setColor(key, ThemeData.argb(hex))
        }
        val background = data.background
        set(EditorColorScheme.WHOLE_BACKGROUND, background)
        set(EditorColorScheme.TEXT_NORMAL, data.foreground)
        // Gutter menyatu dengan editor dan tanpa garis pemisah, seperti di acuan
        set(EditorColorScheme.LINE_NUMBER_BACKGROUND, background)
        scheme.setColor(EditorColorScheme.LINE_DIVIDER, Color.TRANSPARENT)
        set(EditorColorScheme.LINE_NUMBER, data.color("editorLineNumber.foreground") ?: "#555B66")
        set(EditorColorScheme.CURRENT_LINE, data.color("editor.lineHighlightBackground") ?: if (data.dark) "#15181F" else "#00000010")
        set(EditorColorScheme.SELECTION_INSERT, data.color("editorCursor.foreground") ?: if (data.dark) "#A8C7FA" else "#333333")
        set(EditorColorScheme.SELECTED_TEXT_BACKGROUND, data.color("editor.selectionBackground"))
        set(EditorColorScheme.COMPLETION_WND_TEXT_MATCHED, "#42A5F5")
    }

    fun language(file: File?): Language {
        val scope = when (file?.extension?.lowercase()) {
            "html", "htm" -> "text.html.basic"
            "css" -> "source.css"
            "js", "mjs", "cjs" -> "source.js"
            "jsx" -> "source.js.jsx"
            "ts", "mts", "cts" -> "source.ts"
            "tsx" -> "source.tsx"
            "json" -> if (file.name.startsWith("tsconfig") || file.name.startsWith("jsconfig")) "source.json.comments" else "source.json"
            "jsonc" -> "source.json.comments"
            "md", "markdown" -> "text.html.markdown"
            else -> return EmptyLanguage()
        }
        // Saran kata belum dinyalakan; completion menyusul lewat LSP (T5)
        return runCatching<Language> { TextMateLanguage.create(scope, false) }.getOrElse { EmptyLanguage() }
    }
}
