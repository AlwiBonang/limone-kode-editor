package id.limone

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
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

/** Popup saran selebar area teks: ikon codicon, detail di baris terpilih, dokumentasi lewat tombol info. */
class CompletionPopup(
    private val code: CodeEditor,
    private val codicon: Typeface,
    private val mono: Typeface
) : EditorAutoCompletion(code) {

    /** Diisi Lsp untuk dokumen aktif (completionItem/resolve). */
    var resolver: ((LspItem) -> CompletableFuture<LspItem>?)? = null

    /** Tinggi petunjuk parameter yang menempati ruang tepat di atas baris kursor. */
    var reservedAbove: () -> Int = { 0 }

    /** Tinggi popup bila sedang berada di atas baris kursor, selain itu 0. */
    var aboveHeight = 0
        private set

    /** Dipanggil setelah popup berpindah atau tertutup, supaya petunjuk parameter ikut menyesuaikan. */
    var onMoved: () -> Unit = {}

    private val rows = Rows()
    private val resolved = IdentityHashMap<LspItem, LspItem>()
    private var listHeight = 0
    private var panelHeight = 0
    /** Ruang di sisi baris kursor tempat popup berada. */
    private var space = 0
    private var shown: LimoneItem? = null
    /** Panel dokumentasi hanya tampil setelah tombol info diketuk. */
    private var docsOpen = false

    private lateinit var panel: LinearLayout
    private lateinit var signature: TextView
    private lateinit var documentation: TextView

    init {
        setLayout(Frame())
        setAdapter(rows)
        code.colorScheme.setColor(EditorColorScheme.COMPLETION_WND_TEXT_MATCHED, Skin.parse(MATCHED))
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
        reservedAbove = { 0 }
        resolved.clear()
        shown = null
        hide()
    }

    /** Hasil dari server yang datang setelah editor ditinggalkan tidak boleh memunculkan popup. */
    override fun show() {
        if (code.hasFocus()) super.show()
    }

    override fun hide() {
        docsOpen = false
        super.hide()
        released()
    }

    // Geser cepat menutup popup lewat dismiss, bukan hide
    override fun dismiss() {
        super.dismiss()
        released()
    }

    private fun released() {
        if (aboveHeight == 0) return
        aboveHeight = 0
        onMoved()
    }

    /** Tinggi yang diberikan sora hanya untuk daftar; panel dokumentasi ditambahkan di bawahnya. */
    override fun setSize(width: Int, height: Int) {
        listHeight = height
        place(width)
    }

    /** Dipanggil sora saat mengetik, dan juga saat kode digeser dengan jari (scrollEditor = false). */
    override fun updateCompletionWindowPosition(scrollEditor: Boolean) {
        val bottom = cursorBottom()
        // Baris kursor sudah digulir keluar layar: popup ditutup
        if (!scrollEditor && isShowing && (bottom < 0 || bottom - code.rowHeight > code.height)) {
            hide()
            return
        }
        place((code.width - left()).toInt())
    }

    /** Tepi bawah baris kursor, dihitung dari atas editor. */
    private fun cursorBottom(): Int {
        val cursor = code.cursor
        return (code.layout.getCharLayoutOffset(cursor.rightLine, cursor.rightColumn)[0] - code.offsetY).toInt()
    }

    /** Mulai dari tepi area teks sampai tepi kanan editor. */
    private fun left() = code.measureTextRegionOffset().coerceIn(0f, code.dpUnit * MAX_LEFT)

    /** Popup di bawah baris kursor; pindah ke atas bila di bawah tidak muat dan di atas lebih lega. */
    private fun place(width: Int) {
        val row = dp(ROW)
        val bottom = cursorBottom()
        val top = bottom - code.rowHeight
        // Di atas baris, sisakan tempat untuk petunjuk parameter di atas popup ini
        val room = top - reservedAbove()
        val below = code.height - bottom
        val count = rows.count
        val needed = row * (if (count == 0) ROWS else minOf(count, ROWS)) + panelHeight + border()
        val above = needed > below && room > below
        space = if (above) room else below
        // Selalu kelipatan tinggi baris supaya baris terakhir tidak terpotong
        maxHeight = row * ((space - panelHeight - border()) / row).coerceIn(2, ROWS)
        if (count > 0) listHeight = minOf(row * count, maxHeight)
        val total = listHeight + panelHeight + border()
        val y = if (above) top - total else bottom
        setLocation(left().toInt() + code.offsetX, y + code.offsetY)
        super.setSize(width, total)
        aboveHeight = if (above && count > 0) total else 0
        onMoved()
    }

    /** Garis tepi atas dan bawah. */
    private fun border() = dp(1) * 2

    private fun showInfo(item: LimoneItem) {
        if (rows.count == 0) return
        if (shown !== item) {
            shown = item
            render(item)
        }
        // Detail diminta ke server hanya bila panel info sedang dibuka
        if (docsOpen) resolve(item) { if (shown === item) render(item) }
    }

    private fun toggleDocs(item: LimoneItem) {
        docsOpen = !docsOpen
        shown = item
        render(item)
        resolve(item) {
            if (shown === item) render(item)
        }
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
        if (docsOpen && (shownDetail.isNotEmpty() || doc.isNotEmpty())) {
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
            place(width)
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
                // Detail di baris terpilih baru tersedia setelah resolve
                rows.notifyDataSetChanged()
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
        setTextColor(Skin.parse(color))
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
                addView(View(context).apply { setBackgroundColor(Skin.parse(BORDER)) },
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
                    setColor(Skin.parse("#17191E"))
                    setStroke(dp(1), Skin.parse(BORDER))
                    cornerRadius = 4 * code.dpUnit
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

    private class Holder(val icon: TextView, val label: TextView, val source: TextView, val info: TextView)

    private inner class Rows : EditorCompletionAdapter() {
        override fun getItemHeight() = dp(ROW)

        override fun getView(position: Int, convertView: View?, parent: ViewGroup, isCurrentCursorPosition: Boolean): View {
            val view = convertView ?: createRow()
            val holder = view.tag as Holder
            val item = getItem(position)
            // Belum ada pilihan berarti baris pertama yang akan diterima, jadi itu yang disorot
            val selected = isCurrentCursorPosition || (currentPosition == -1 && position == 0)
            view.setBackgroundColor(if (selected) Skin.parse("#2A2D34") else Color.TRANSPARENT)
            val (glyph, color) = icon(item.kind)
            holder.icon.text = glyph
            holder.icon.setTextColor(Skin.parse(color))
            holder.label.text = bold(item.label)
            holder.label.paintFlags = if (item.deprecated) {
                holder.label.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                holder.label.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
            val detail = (item as? LimoneItem)?.let { resolved[it.source]?.detail } ?: item.desc
            holder.source.text = detail
            holder.source.visibility = if (selected) View.VISIBLE else View.GONE
            holder.info.visibility = if (selected && item is LimoneItem) View.VISIBLE else View.GONE
            holder.info.setOnClickListener { if (item is LimoneItem) toggleDocs(item) }
            if (selected && item is LimoneItem) code.post { showInfo(item) }
            return view
        }

        private fun createRow(): View {
            val icon = text(14f, "#CCCCCC", codicon).apply { gravity = Gravity.CENTER }
            val label = text(13.5f, "#A9AFBA").apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            val source = text(11f, "#9AA0AC").apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.MIDDLE
                maxWidth = dp(150)
            }
            // Codicon "info"; tidak mengambil fokus supaya ketukan baris tetap memilih saran
            val info = text(14f, "#9AA0AC", codicon).apply {
                text = "\uEA74"
                gravity = Gravity.CENTER
                isFocusable = false
            }
            return LinearLayout(code.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = AbsListView.LayoutParams(MATCH_PARENT, dp(ROW))
                setPadding(dp(4), 0, dp(2), 0)
                addView(icon, LinearLayout.LayoutParams(dp(24), WRAP_CONTENT))
                addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
                addView(source, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
                addView(info, LinearLayout.LayoutParams(dp(28), MATCH_PARENT))
                tag = Holder(icon, label, source, info)
            }
        }
    }

    /** Huruf yang cocok (sudah diwarnai sora) sekaligus ditebalkan. */
    private fun bold(label: CharSequence): CharSequence {
        if (label !is Spanned) return label
        return SpannableString(label).apply {
            label.getSpans(0, label.length, ForegroundColorSpan::class.java).forEach {
                setSpan(StyleSpan(Typeface.BOLD), label.getSpanStart(it), label.getSpanEnd(it), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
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
        const val ROW = 22
        const val ROWS = Suggest.MAX
        /** Batas jarak dari tepi kiri, bila area nomor baris sangat lebar. */
        const val MAX_LEFT = 48
        const val MATCHED = "#42A5F5"
        const val BORDER = "#2E3440"
    }
}
