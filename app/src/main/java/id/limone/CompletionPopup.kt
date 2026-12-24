package id.limone

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.AbsListView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.completion.CompletionItemKind
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.component.CompletionLayout
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import io.github.rosemoe.sora.widget.component.EditorCompletionAdapter
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import java.util.IdentityHashMap
import java.util.concurrent.CompletableFuture
import org.eclipse.lsp4j.CompletionItem as LspItem

/** Popup saran ala VS Code (docs/referensi/editor.png): ikon codicon, sumber, dan panel dokumentasi. */
class CompletionPopup(
    private val code: CodeEditor,
    private val codicon: Typeface,
    private val mono: Typeface
) : EditorAutoCompletion(code) {

    /** Diisi Lsp untuk dokumen aktif (completionItem/resolve). */
    var resolver: ((LspItem) -> CompletableFuture<LspItem>?)? = null

    private val rows = Rows()
    private val resolved = IdentityHashMap<LspItem, LspItem>()
    private var listHeight = 0
    private var panelHeight = 0
    /** Ruang dari bawah baris kursor sampai bawah editor. */
    private var space = 0
    private var shown: LimoneItem? = null

    private lateinit var panel: LinearLayout
    private lateinit var signature: TextView
    private lateinit var documentation: TextView

    init {
        setLayout(Frame())
        setAdapter(rows)
        code.colorScheme.setColor(EditorColorScheme.COMPLETION_WND_TEXT_MATCHED, Color.parseColor("#6CB6FF"))
        code.subscribeEvent(ContentChangeEvent::class.java) { event, _ -> onEdit(event) }
    }

    /** Jeda lebih lama dari batas pembatalan sora (70 ms); kurang dari itu popup malah ditutup. */
    private val reopen = Runnable {
        val cursor = code.cursor
        if (cursor.isSelected || cursor.leftColumn == 0) return@Runnable
        val before = code.text.getLine(cursor.leftLine)[cursor.leftColumn - 1]
        if (before.isLetterOrDigit() || before == '_' || before == '$' || before == '.') requireCompletion()
    }

    /**
     * sora hanya memperbarui saran saat menghapus bila popup sedang terbuka. Di HP tidak ada
     * Ctrl+Space, jadi menghapus satu huruf juga membuka popup lagi.
     */
    private fun onEdit(event: ContentChangeEvent) {
        code.removeCallbacks(reopen)
        val oneCharDeleted = event.action == ContentChangeEvent.ACTION_DELETE && !event.isCausedByUndoManager &&
            event.changeStart.line == event.changeEnd.line && event.changeEnd.column - event.changeStart.column == 1
        // Popup terbuka tanpa teks composing sudah ditangani sora sendiri
        if (oneCharDeleted && (!isShowing || code.hasComposingText())) code.postDelayed(reopen, 100)
    }

    fun reset() {
        resolver = null
        resolved.clear()
        shown = null
        hide()
    }

    /** Tinggi yang diberikan sora hanya untuk daftar; panel dokumentasi ditambahkan di bawahnya. */
    override fun setSize(width: Int, height: Int) {
        listHeight = height
        super.setSize(width, height + panelHeight + border())
    }

    override fun updateCompletionWindowPosition(scrollEditor: Boolean) {
        val dp = code.dpUnit
        val cursor = code.cursor
        val rowHeight = code.rowHeight
        var top = code.layout.getCharLayoutOffset(cursor.rightLine, cursor.rightColumn)[0] - code.offsetY + rowHeight / 2f
        var rest = code.height - top
        val wanted = dp * (ROW * 4 + PANEL_MAX)
        if (rest < wanted && scrollEditor) {
            var offset = 0
            // Gulung editor ke atas, tapi baris kursor tetap terlihat
            while (rest < wanted && top - rowHeight >= rowHeight && code.offsetY + offset + rowHeight <= code.scrollMaxY) {
                rest += rowHeight
                top -= rowHeight
                offset += rowHeight
            }
            code.scroller.startScroll(code.offsetX, code.offsetY, 0, offset, 0)
        }
        val margin = dp * 8
        val width = minOf(code.width - margin * 2, dp * MAX_WIDTH).toInt()
        val left = minOf(code.updateCursorAnchor() - dp * 40, code.width - width - margin).coerceAtLeast(margin)
        val row = dp(ROW)
        space = rest.toInt()
        // Selalu kelipatan tinggi baris supaya baris terakhir tidak terpotong
        maxHeight = row * ((space - dp(PANEL_MAX) - border()) / row).coerceIn(2, 5)
        setLocation(left.toInt() + code.offsetX, top.toInt() + code.offsetY)
        super.setSize(width, listHeight + panelHeight + border())
    }

    /** Garis tepi atas dan bawah. */
    private fun border() = dp(1) * 2

    private fun showInfo(item: LimoneItem) {
        if (rows.count == 0) return
        if (shown !== item) {
            shown = item
            render(item)
        }
        resolve(item) { if (shown === item) render(item) }
    }

    private fun render(item: LimoneItem) {
        val detail = resolved[item.source]?.detail ?: item.source.detail ?: ""
        val doc = (resolved[item.source]?.documentation ?: item.source.documentation)
            ?.let { if (it.isLeft) it.left else it.right.value }
            ?.lines()?.filterNot { it.startsWith("```") }?.joinToString("\n")?.trim() ?: ""
        // Kata kunci hanya mengulang labelnya, tidak perlu panel
        val shownDetail = if (detail == item.source.label) "" else detail
        signature.text = shownDetail
        signature.visibility = if (shownDetail.isEmpty()) View.GONE else View.VISIBLE
        documentation.text = doc
        documentation.visibility = if (doc.isEmpty()) View.GONE else View.VISIBLE
        var next = 0
        if (shownDetail.isNotEmpty() || doc.isNotEmpty()) {
            panel.visibility = View.VISIBLE
            panel.measure(
                View.MeasureSpec.makeMeasureSpec(width - border(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            next = panel.measuredHeight
            // Tidak muat (keyboard terbuka di layar pendek): daftar lebih penting
            if (next > space - listHeight - border()) next = 0
        }
        panel.visibility = if (next == 0) View.GONE else View.VISIBLE
        if (next != panelHeight) {
            panelHeight = next
            super.setSize(width, listHeight + panelHeight + border())
        }
    }

    private val waiting = IdentityHashMap<LspItem, CompletableFuture<LspItem>>()

    /** Mengambil detail, dokumentasi, dan baris auto import. */
    private fun resolve(item: LimoneItem, done: () -> Unit) {
        val source = item.source
        if (resolved.containsKey(source)) return
        val future = waiting[source] ?: resolver?.invoke(source)?.also { waiting[source] = it } ?: return
        future.whenComplete { result, _ ->
            code.post {
                waiting.remove(source)
                if (result == null) return@post
                if (resolved.size > 300) resolved.clear()
                if (result.additionalTextEdits != null) source.additionalTextEdits = result.additionalTextEdits
                resolved[source] = result
                done()
            }
        }
    }

    /** Ketuk baris: tunggu resolve sebentar supaya auto import tidak terlewat. */
    private fun accept(position: Int) {
        if (position >= rows.count) return
        val item = rows.getItem(position) as? LimoneItem
        if (item == null || resolver == null || resolved.containsKey(item.source)) {
            select(position)
            return
        }
        var finished = false
        val finish = Runnable {
            if (!finished && isShowing && position < rows.count && rows.getItem(position) === item) {
                finished = true
                select(position)
            }
        }
        resolve(item) { finish.run() }
        code.postDelayed(finish, 1500)
    }

    private fun dp(value: Int) = (value * code.dpUnit).toInt()

    private fun text(size: Float, color: String, face: Typeface? = null) = TextView(code.context).apply {
        textSize = size
        setTextColor(Color.parseColor(color))
        if (face != null) typeface = face
        includeFontPadding = false
    }

    private inner class Frame : CompletionLayout {
        private lateinit var list: ListView

        override fun setEditorCompletion(completion: EditorAutoCompletion) = Unit

        override fun inflate(context: Context): View {
            list = ListView(context).apply {
                dividerHeight = 0
                selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
                setOnItemClickListener { _, _, position, _ -> accept(position) }
            }
            signature = text(11.5f, "#E6E8EE", mono).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            documentation = text(11f, "#9AA0AC").apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(3), 0, 0)
            }
            panel = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                addView(View(context).apply { setBackgroundColor(Color.parseColor(BORDER)) },
                    LinearLayout.LayoutParams(MATCH_PARENT, dp(1)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    addView(signature)
                    addView(documentation)
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            return LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#15191F"))
                    setStroke(dp(1), Color.parseColor(BORDER))
                    cornerRadius = 8 * code.dpUnit
                }
                clipToOutline = true
                setPadding(dp(1), dp(1), dp(1), dp(1))
                addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(panel, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
        }

        override fun getCompletionList(): ListView = list

        // Warna popup tetap (DESIGN.md), tidak mengikuti skema sora
        override fun onApplyColorScheme(colorScheme: EditorColorScheme) = Unit

        override fun setLoading(loading: Boolean) = Unit

        override fun ensureListPositionVisible(position: Int, incrementPixels: Int) {
            list.post { list.smoothScrollToPosition(position) }
        }
    }

    private class Holder(val icon: TextView, val label: TextView, val source: TextView)

    private inner class Rows : EditorCompletionAdapter() {
        override fun getItemHeight() = dp(ROW)

        override fun getView(position: Int, convertView: View?, parent: ViewGroup, isCurrentCursorPosition: Boolean): View {
            val view = convertView ?: createRow()
            val holder = view.tag as Holder
            val item = getItem(position)
            // Belum ada pilihan berarti baris pertama yang akan diterima, jadi itu yang disorot
            val selected = isCurrentCursorPosition || (currentPosition == -1 && position == 0)
            view.setBackgroundColor(if (selected) Color.parseColor("#1D3053") else Color.TRANSPARENT)
            val (glyph, color) = icon(item.kind)
            holder.icon.text = glyph
            holder.icon.setTextColor(Color.parseColor(color))
            holder.label.text = item.label
            holder.label.paintFlags = if (item.deprecated) {
                holder.label.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                holder.label.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
            holder.source.text = item.desc
            if (selected && item is LimoneItem) code.post { showInfo(item) }
            return view
        }

        private fun createRow(): View {
            val icon = text(14f, "#CCCCCC", codicon).apply { gravity = Gravity.CENTER }
            val label = text(13f, "#D4D4D4", mono).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            val source = text(11f, "#9AA0AC").apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.MIDDLE
                maxWidth = dp(100)
            }
            return LinearLayout(code.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = AbsListView.LayoutParams(MATCH_PARENT, dp(ROW))
                setPadding(dp(4), 0, dp(8), 0)
                addView(icon, LinearLayout.LayoutParams(dp(24), WRAP_CONTENT))
                addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
                addView(source, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
                tag = Holder(icon, label, source)
            }
        }
    }

    /** Glyph codicon symbol-* dan warna bawaan VS Code tema gelap. */
    private fun icon(kind: CompletionItemKind?): Pair<String, String> {
        val purple = "#B180D7"
        val blue = "#75BEFF"
        val orange = "#EE9D28"
        val plain = "#CCCCCC"
        return when (kind) {
            CompletionItemKind.Method, CompletionItemKind.Function, CompletionItemKind.Constructor -> "\uEA8C" to purple
            CompletionItemKind.Field -> "\uEB5F" to blue
            CompletionItemKind.Variable -> "\uEA88" to blue
            CompletionItemKind.Class -> "\uEB5B" to orange
            CompletionItemKind.Interface -> "\uEB61" to blue
            CompletionItemKind.Module -> "\uEA8B" to plain
            CompletionItemKind.Property -> "\uEB65" to plain
            CompletionItemKind.Unit -> "\uEA96" to plain
            CompletionItemKind.Value, CompletionItemKind.Enum -> "\uEA95" to orange
            CompletionItemKind.EnumMember -> "\uEB5E" to blue
            CompletionItemKind.Keyword -> "\uEB62" to plain
            CompletionItemKind.Snippet -> "\uEB66" to plain
            CompletionItemKind.Color -> "\uEB5C" to plain
            CompletionItemKind.File -> "\uEB60" to plain
            CompletionItemKind.Folder -> "\uEA83" to plain
            CompletionItemKind.Reference -> "\uEB36" to plain
            CompletionItemKind.Constant -> "\uEB5D" to plain
            CompletionItemKind.Struct -> "\uEA91" to plain
            CompletionItemKind.Event -> "\uEA86" to orange
            CompletionItemKind.Operator -> "\uEB64" to plain
            CompletionItemKind.TypeParameter -> "\uEA92" to plain
            else -> "\uEA93" to plain
        }
    }

    private companion object {
        const val ROW = 28
        const val MAX_WIDTH = 300
        /** Perkiraan tinggi panel terbesar: dua baris tanda tangan dan satu baris dokumentasi. */
        const val PANEL_MAX = 64
        const val BORDER = "#2E3440"
    }
}
