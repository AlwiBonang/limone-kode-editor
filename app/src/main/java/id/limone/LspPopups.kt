package id.limone

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import io.github.rosemoe.sora.lsp.editor.hover.DefaultHoverLayout
import io.github.rosemoe.sora.lsp.editor.hover.HoverLayout
import io.github.rosemoe.sora.lsp.editor.signature.SignatureHelpLayout
import io.github.rosemoe.sora.lsp.editor.signature.SignatureHelpWindow
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import org.eclipse.lsp4j.SignatureHelp
import kotlin.math.min

/** Popup info (hover) bawaan sora dibuat kecil dan bisa digulir; petunjuk parameter digambar sendiri. */
private const val WIDTH_DP = 260
private const val HEIGHT_DP = 96
private const val TEXT_SP = 11.5f

/** Membatasi ukuran isi; batas bawaan jendela sora terlalu besar untuk layar HP. */
private class SmallBox(context: Context) : FrameLayout(context) {
    private fun limit(spec: Int, dp: Int): Int {
        val max = (dp * resources.displayMetrics.density).toInt()
        val size = if (MeasureSpec.getMode(spec) == MeasureSpec.UNSPECIFIED) max else min(MeasureSpec.getSize(spec), max)
        return MeasureSpec.makeMeasureSpec(size, MeasureSpec.AT_MOST)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        super.onMeasure(limit(widthMeasureSpec, WIDTH_DP), limit(heightMeasureSpec, HEIGHT_DP))
}

private fun shrinkText(view: View) {
    if (view is TextView) view.textSize = TEXT_SP
    if (view is ViewGroup) for (i in 0 until view.childCount) shrinkText(view.getChildAt(i))
}

private fun small(content: View): View {
    shrinkText(content)
    return SmallBox(content.context).apply {
        addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}

class SmallHoverLayout(private val base: HoverLayout = DefaultHoverLayout()) : HoverLayout by base {
    override fun createView(inflater: LayoutInflater): View = small(base.createView(inflater))

    // Ukuran teks popup tetap, tidak ikut membesar saat editor di-zoom
    override fun onTextSizeChanged(oldSize: Float, newSize: Float) = Unit
}

/** Petunjuk parameter: teks tipis tanpa kotak di atas baris kursor, parameter aktif ditebalkan. */
class HintSignatureLayout(
    /** Tinggi popup saran yang sedang menempati ruang tepat di atas baris. */
    private val completionHeight: () -> Int
) : SignatureHelpLayout {
    private lateinit var window: SignatureHelpWindow
    private lateinit var hint: TextView

    override fun attach(window: SignatureHelpWindow) {
        this.window = window
    }

    override fun createView(inflater: LayoutInflater): View {
        // Lebar ditentukan sendiri; batas bawaan jendela sora hanya 72% editor
        hint = object : TextView(inflater.context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val editor = window.editor
                val width = editor.width - editor.measureTextRegionOffset().toInt().coerceIn(0, editor.width / 4)
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
            }
        }
        // Tanpa ini setText kedua kali crash (NPE di checkForRelayout): jendela sora tidak memberi LayoutParams
        hint.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        hint.textSize = 12.5f
        hint.maxLines = 3
        val density = inflater.context.resources.displayMetrics.density
        val side = (6 * density).toInt()
        val edge = (2 * density).toInt()
        hint.setPadding(side, edge, side, edge)
        return hint
    }

    override fun applyColorScheme(colorScheme: EditorColorScheme, typeface: Typeface) {
        hint.typeface = typeface
        hint.setTextColor(Color.parseColor("#7D828C"))
        // Sama dengan latar editor, supaya kode di belakangnya tidak bertumpuk dengan teks
        hint.setBackgroundColor(colorScheme.getColor(EditorColorScheme.WHOLE_BACKGROUND))
    }

    override fun renderSignatures(signatureHelp: SignatureHelp) {
        val signatures = signatureHelp.signatures
        if (signatures.isEmpty()) return
        val signature = signatures[(signatureHelp.activeSignature ?: 0).coerceIn(0, signatures.lastIndex)]
        val index = signature.activeParameter ?: signatureHelp.activeParameter ?: 0
        val text = SpannableString(signature.label)
        signature.parameters?.getOrNull(index)?.label?.let { label ->
            val start: Int
            val end: Int
            if (label.isLeft) {
                // Dicari setelah "(" supaya tidak cocok dengan nama fungsinya
                start = signature.label.indexOf(label.left, signature.label.indexOf('(') + 1)
                end = start + label.left.length
            } else {
                start = label.right.first
                end = label.right.second
            }
            if (start >= 0 && end <= text.length && start < end) {
                text.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.setSpan(ForegroundColorSpan(Color.parseColor("#E6E8EE")), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        hint.text = text
        hint.post {
            place()
            // Popup saran di atas baris dihitung ulang supaya menyisakan tempat untuk petunjuk ini
            val completion = window.editor.getComponent(EditorAutoCompletion::class.java)
            if (completion.isShowing) completion.updateCompletionWindowPosition(false)
        }
    }

    /**
     * sora menengahkan jendela di kursor; petunjuk ini dirapatkan ke area teks, di atas baris,
     * atau di atas popup saran bila popup itu yang menempel di baris.
     */
    fun place() {
        if (!::window.isInitialized || !window.isShowing) return
        val editor = window.editor
        val cursor = editor.cursor.left()
        val x = editor.measureTextRegionOffset().toInt().coerceIn(0, (editor.width - window.width).coerceAtLeast(0))
        val top = editor.getCharOffsetY(cursor.line, cursor.column) - editor.rowHeight
        val y = top - completionHeight() - window.height
        // Tidak muat tanpa menumpuk: lebih baik disembunyikan
        if (y >= 0) window.setLocationAbsolutely(x, y.toInt()) else window.dismiss()
    }

    override fun onTextSizeChanged(oldSize: Float, newSize: Float) = Unit
}
