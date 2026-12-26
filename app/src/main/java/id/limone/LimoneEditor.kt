package id.limone

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import io.github.rosemoe.sora.text.ContentLine
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/** CodeEditor dengan garis indentasi per tingkat (diatur di Settings > Editor). */
class LimoneEditor(context: Context) : CodeEditor(context) {
    var indentGuides = false
        set(value) {
            field = value
            invalidate()
        }

    // Tidak boleh diisi saat konstruksi CodeEditor memanggil balik, jadi dibuat saat pertama dipakai
    private val guidePaint by lazy { Paint() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!indentGuides) return
        // Sama seperti renderer sora: batalkan geseran scroll View agar koordinatnya koordinat layar
        val save = canvas.save()
        canvas.translate(offsetX.toFloat(), offsetY.toFloat())
        drawGuides(canvas)
        canvas.restoreToCount(save)
    }

    private fun drawGuides(canvas: Canvas) {
        val content = text
        val unit = indentUnit()
        val space = textPaint.measureText(" ")
        val first = firstVisibleLine.coerceAtLeast(0)
        val last = lastVisibleLine.coerceAtMost(content.lineCount - 1)
        // Warna mengikuti tema: warna teks dengan transparansi tinggi
        guidePaint.color = (colorScheme.getColor(EditorColorScheme.TEXT_NORMAL) and 0x00FFFFFF) or 0x28000000
        guidePaint.strokeWidth = resources.displayMetrics.density.coerceAtLeast(1f)
        // Gutter yang disematkan tidak boleh tertimpa garis
        val minX = if (isLineNumberPinned) measureTextRegionOffset() else 0f

        for (line in first..last) {
            var indent = indentOf(content.getLine(line))
            // Baris kosong meneruskan garis blok di sekitarnya
            if (indent < 0) indent = minOf(nearIndent(line, -1), nearIndent(line, 1))
            if (indent <= 0) continue
            val left = getCharOffsetX(line, 0)
            val top = getCharOffsetY(line, 0) - rowHeight
            val bottom = getCharOffsetY(line, content.getColumnCount(line))
            var column = 0
            while (column < indent) {
                val x = left + column * space + guidePaint.strokeWidth
                if (x >= minX) canvas.drawLine(x, top, x, bottom, guidePaint)
                column += unit
            }
        }
    }

    /** Lebar indentasi dalam kolom; -1 bila baris kosong. */
    private fun indentOf(line: ContentLine): Int {
        var column = 0
        for (i in 0 until line.length) {
            when (line[i]) {
                ' ' -> column++
                '\t' -> column += tabWidth - column % tabWidth
                else -> return column
            }
        }
        return -1
    }

    private fun nearIndent(from: Int, step: Int): Int {
        var line = from + step
        var left = 100
        while (line in 0 until text.lineCount && left-- > 0) {
            val indent = indentOf(text.getLine(line))
            if (indent >= 0) return indent
            line += step
        }
        return 0
    }

    /**
     * Lebar satu tingkat: kenaikan indentasi yang paling sering muncul di file.
     * Bukan indentasi terkecil, karena lanjutan komentar blok sering 3 spasi.
     */
    private fun indentUnit(): Int {
        val steps = IntArray(9)
        var previous = 0
        for (line in 0 until minOf(text.lineCount, 500)) {
            val indent = indentOf(text.getLine(line))
            if (indent < 0) continue
            val step = indent - previous
            if (step in 2..8) steps[step]++
            previous = indent
        }
        var unit = 0
        for (step in 2..8) if (steps[step] > 0 && (unit == 0 || steps[step] > steps[unit])) unit = step
        return if (unit == 0) tabWidth.coerceAtLeast(1) else unit
    }
}
