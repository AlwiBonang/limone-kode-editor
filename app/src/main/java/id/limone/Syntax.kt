package id.limone

import android.content.res.AssetManager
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
    private const val THEME = "textmate/dark_plus.json"

    /** Dipanggil sekali per activity. Gagal dimuat berarti editor tetap polos, bukan crash. */
    fun setup(assets: AssetManager, editor: CodeEditor) = runCatching {
        FileProviderRegistry.getInstance().addFileProvider(AssetsFileResolver(assets))
        val themes = ThemeRegistry.getInstance()
        val stream = assets.open(THEME)
        val model = ThemeModel(IThemeSource.fromInputStream(stream, THEME, null), "darkplus")
        model.isDark = true
        themes.loadTheme(model)
        themes.setTheme("darkplus")
        GrammarRegistry.getInstance().loadGrammars("textmate/languages.json")
        editor.colorScheme = TextMateColorScheme.create(themes)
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
