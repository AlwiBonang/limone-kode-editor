package id.limone

import android.graphics.Color
import android.util.Log
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.StyleReceiver
import io.github.rosemoe.sora.lang.analysis.StyleUpdateRange
import io.github.rosemoe.sora.lang.brackets.BracketsProvider
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticsContainer
import io.github.rosemoe.sora.lang.styling.Span
import io.github.rosemoe.sora.lang.styling.SpanFactory
import io.github.rosemoe.sora.lang.styling.Spans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.color.ConstColor
import io.github.rosemoe.sora.lang.styling.color.ResolvableColor
import io.github.rosemoe.sora.lang.styling.inlayHint.InlayHintsContainer
import io.github.rosemoe.sora.lang.styling.span.SpanColorResolver
import io.github.rosemoe.sora.lang.styling.span.SpanExtAttrs
import io.github.rosemoe.sora.lsp.client.languageserver.requestmanager.DefaultRequestManager
import io.github.rosemoe.sora.lsp.editor.LspEditor
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.CodeEditor
import org.eclipse.lsp4j.SemanticTokensParams
import org.eclipse.lsp4j.TextDocumentIdentifier
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Warna semantik Dark+ di atas warna TextMate. sora 0.24.7 belum menggambar StylePatch,
 * jadi span TextMate dipecah dan diberi warna saat renderer membacanya.
 */
class SemanticColors(private val editor: CodeEditor) {
    private class Token(val start: Int, val end: Int, val color: SpanColorResolver)

    @Volatile
    private var tokens: Map<Int, List<Token>> = emptyMap()
    private var version = 0
    private var document: LspEditor? = null
    private var file: File? = null
    private val later = Runnable { request() }

    init {
        editor.subscribeEvent(ContentChangeEvent::class.java) { event, _ ->
            version++
            shift(event.action, event.changeStart, event.changeEnd)
            editor.removeCallbacks(later)
            if (document != null) editor.postDelayed(later, 700)
        }
    }

    fun start(document: LspEditor, file: File) {
        this.document = document
        this.file = file
        request()
        // Server yang baru menyala kadang belum punya jawaban pada permintaan pertama
        editor.postDelayed(later, 3000)
    }

    fun reset() {
        editor.removeCallbacks(later)
        version++
        document = null
        file = null
        tokens = emptyMap()
    }

    private fun request() {
        if (!Prefs.flag(editor.context, "semantic", true)) return
        val current = document ?: return
        val path = file ?: return
        val asked = version
        val manager = current.requestManagers.filterIsInstance<DefaultRequestManager>()
            .firstOrNull { it.capabilities.semanticTokensProvider != null } ?: return
        thread {
            runCatching {
                val legend = manager.capabilities.semanticTokensProvider.legend
                val params = SemanticTokensParams(TextDocumentIdentifier(path.toURI().toString()))
                val data = manager.server.textDocumentService.semanticTokensFull(params)
                    .get(10, TimeUnit.SECONDS)?.data.orEmpty()
                val result = HashMap<Int, MutableList<Token>>()
                var line = 0
                var column = 0
                for (i in 0 until data.size / 5) {
                    val down = data[i * 5]
                    line += down
                    column = if (down == 0) column + data[i * 5 + 1] else data[i * 5 + 1]
                    val type = legend.tokenTypes.getOrNull(data[i * 5 + 3]) ?: continue
                    val bits = data[i * 5 + 4]
                    val readonly = legend.tokenModifiers.withIndex()
                        .any { it.value == "readonly" && bits and (1 shl it.index) != 0 }
                    val color = colorOf(type, readonly) ?: continue
                    result.getOrPut(line) { mutableListOf() }.add(Token(column, column + data[i * 5 + 2], color))
                }
                result
            }.onSuccess { result ->
                editor.post {
                    if (asked != version || document !== current) return@post
                    tokens = result
                    editor.styles?.let { editor.setStyles(it) }
                }
            }.onFailure { Log.w("SemanticColors", "Gagal mengambil token", it) }
        }
    }

    private fun resolver(hex: String): SpanColorResolver {
        val color = ConstColor(Color.parseColor(hex))
        return object : SpanColorResolver {
            override fun getForegroundColor(span: Span): ResolvableColor = color
            override fun getBackgroundColor(span: Span): ResolvableColor? = null
        }
    }

    private val typeColor = resolver("#4EC9B0")
    private val functionColor = resolver("#DCDCAA")
    private val variableColor = resolver("#9CDCFE")
    private val constantColor = resolver("#4FC1FF")

    private fun colorOf(type: String, readonly: Boolean) = when (type) {
        "namespace", "type", "class", "interface", "enum", "typeParameter", "struct" -> typeColor
        "function", "method", "member" -> functionColor
        "variable", "property" -> if (readonly) constantColor else variableColor
        "parameter" -> variableColor
        "enumMember" -> constantColor
        else -> null
    }

    /** Menggeser token mengikuti ketikan sampai jawaban baru dari server datang. */
    private fun shift(action: Int, start: CharPosition, end: CharPosition) {
        val old = tokens
        if (old.isEmpty()) return
        if (action == ContentChangeEvent.ACTION_SET_NEW_TEXT) {
            tokens = emptyMap()
            return
        }
        val inserted = action == ContentChangeEvent.ACTION_INSERT
        val lines = end.line - start.line
        val result = HashMap<Int, MutableList<Token>>()
        fun put(line: Int, from: Int, to: Int, color: SpanColorResolver) {
            if (to > from) result.getOrPut(line) { mutableListOf() }.add(Token(from, to, color))
        }
        old.keys.sorted().forEach { line ->
            old.getValue(line).forEach { t ->
                if (inserted) {
                    when {
                        line < start.line -> put(line, t.start, t.end, t.color)
                        line > start.line -> put(line + lines, t.start, t.end, t.color)
                        t.end < start.column -> put(line, t.start, t.end, t.color)
                        t.start >= start.column ->
                            put(end.line, end.column + t.start - start.column, end.column + t.end - start.column, t.color)
                        else -> put(line, t.start, if (lines == 0) t.end + end.column - start.column else start.column, t.color)
                    }
                } else {
                    when {
                        line < start.line -> put(line, t.start, t.end, t.color)
                        line > end.line -> put(line - lines, t.start, t.end, t.color)
                        else -> {
                            if (line == start.line) put(line, t.start, minOf(t.end, start.column), t.color)
                            if (line == end.line && t.end > end.column) put(
                                start.line, start.column + maxOf(t.start - end.column, 0),
                                start.column + t.end - end.column, t.color
                            )
                        }
                    }
                }
            }
        }
        tokens = result
    }

    /** Membungkus bahasa TextMate supaya span-nya melewati kelas ini. */
    fun wrap(base: Language): Language {
        // Dimatikan di Settings: bahasa asli dipakai tanpa lapisan apa pun
        if (!Prefs.flag(editor.context, "semantic", true)) return base
        val inner = base.analyzeManager
        val manager = object : AnalyzeManager by inner {
            override fun setReceiver(receiver: StyleReceiver?) {
                inner.setReceiver(receiver?.let { Receiver(it, this) })
            }
        }
        return object : Language by base {
            override fun getAnalyzeManager(): AnalyzeManager = manager
            override fun getQuickQuoteHandler() = base.quickQuoteHandler
            override fun getIndentAdvance(
                content: ContentReference, line: Int, column: Int, spaceCountOnLine: Int, tabCountOnLine: Int
            ) = base.getIndentAdvance(content, line, column, spaceCountOnLine, tabCountOnLine)
        }
    }

    /** sora menolak style dari manager yang bukan milik bahasa aktif, jadi pengirimnya diganti [owner]. */
    private inner class Receiver(private val target: StyleReceiver, private val owner: AnalyzeManager) : StyleReceiver {
        private var source: Styles? = null
        private var wrapped: Styles? = null

        /** Objek hasil dipertahankan supaya pembaruan sebagian tetap dikenali editor. */
        @Synchronized
        private fun wrapStyles(styles: Styles): Styles {
            val result = wrapped?.takeIf { source === styles } ?: Styles(null, false).also {
                source = styles
                wrapped = it
            }
            val spans = styles.spans
            if ((result.spans as? Overlay)?.base !== spans) result.spans = spans?.let { Overlay(it) }
            result.lineStyles = styles.lineStyles
            result.styleTypeCount = styles.styleTypeCount
            result.blocks = styles.blocks
            result.suppressSwitch = styles.suppressSwitch
            result.indentCountMode = styles.indentCountMode
            return result
        }

        override fun setStyles(sourceManager: AnalyzeManager, styles: Styles?) =
            target.setStyles(owner, styles?.let { wrapStyles(it) })

        override fun setStyles(sourceManager: AnalyzeManager, styles: Styles?, action: Runnable?) =
            target.setStyles(owner, styles?.let { wrapStyles(it) }, action)

        override fun updateStyles(sourceManager: AnalyzeManager, styles: Styles, range: StyleUpdateRange) =
            target.updateStyles(owner, wrapStyles(styles), range)

        override fun setDiagnostics(sourceManager: AnalyzeManager, diagnostics: DiagnosticsContainer?) =
            target.setDiagnostics(owner, diagnostics)

        override fun setInlayHints(sourceManager: AnalyzeManager, inlayHints: InlayHintsContainer?) =
            target.setInlayHints(owner, inlayHints)

        override fun updateBracketProvider(sourceManager: AnalyzeManager, provider: BracketsProvider?) =
            target.updateBracketProvider(owner, provider)
    }

    private inner class Overlay(val base: Spans) : Spans by base {
        override fun read(): Spans.Reader {
            val reader = base.read()
            return object : Spans.Reader by reader {
                private var merged: List<Span>? = null

                override fun moveToLine(line: Int) {
                    reader.moveToLine(line)
                    merged = tokens[line]?.let { found ->
                        runCatching { merge(line, reader.getSpansOnLine(line), found) }
                            .onFailure { Log.w("SemanticColors", "Gagal menggabung warna", it) }.getOrNull()
                    }
                }

                override fun getSpanCount() = merged?.size ?: reader.spanCount
                override fun getSpanAt(index: Int): Span = merged?.get(index) ?: reader.getSpanAt(index)
                override fun getSpansOnLine(line: Int): List<Span> {
                    val spans = reader.getSpansOnLine(line)
                    return tokens[line]?.let { runCatching { merge(line, spans, it) }.getOrNull() } ?: spans
                }
            }
        }
    }

    private fun merge(number: Int, spans: List<Span>, line: List<Token>): List<Span> {
        if (spans.isEmpty() || number < 0 || number >= editor.text.lineCount) return spans
        // Potongan tidak boleh melewati panjang baris
        val length = editor.text.getColumnCount(number)
        val cuts = sortedSetOf<Int>()
        spans.forEach { cuts.add(it.column) }
        line.forEach { token -> listOf(token.start, token.end).filter { it < length }.forEach { cuts.add(it) } }
        var index = 0
        return cuts.map { column ->
            while (index + 1 < spans.size && spans[index + 1].column <= column) index++
            val source = spans[index]
            val token = line.firstOrNull { column >= it.start && column < it.end }
            // Span TextMate bisa berjenis NoExt yang menolak setSpanExt, jadi token memakai span baru
            if (token == null) source.copy().also { it.column = column }
            else SpanFactory.obtain(column, source.style).also {
                it.setSpanExt(SpanExtAttrs.EXT_COLOR_RESOLVER, token.color)
            }
        }
    }
}
