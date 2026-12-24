package id.limone

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import io.github.rosemoe.sora.lsp.editor.hover.DefaultHoverLayout
import io.github.rosemoe.sora.lsp.editor.hover.HoverLayout
import io.github.rosemoe.sora.lsp.editor.signature.DefaultSignatureHelpLayout
import io.github.rosemoe.sora.lsp.editor.signature.SignatureHelpLayout
import kotlin.math.min

/** Popup info (hover) dan bantuan parameter bawaan sora, dibuat kecil. Isinya bisa digulir. */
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

class SmallSignatureLayout(private val base: SignatureHelpLayout = DefaultSignatureHelpLayout()) :
    SignatureHelpLayout by base {
    override fun createView(inflater: LayoutInflater): View = small(base.createView(inflater))

    override fun onTextSizeChanged(oldSize: Float, newSize: Float) = Unit
}
