package id.limone

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Bagian lipat Outline di Explorer: daftar simbol file yang sedang aktif. */
class Outline(
    context: Context,
    private val load: ((Result<List<Symbol>>) -> Unit) -> Unit,
    private val jump: (Symbol) -> Unit,
    private val row: (Boolean) -> View
) : LinearLayout(context) {
    class Symbol(val name: String, val depth: Int, val line: Int, val column: Int, val endLine: Int = line)

    private var open = false
    private var generation = 0
    private val header = android.widget.FrameLayout(context)
    private val list = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = object : ScrollView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(dp(200), View.MeasureSpec.AT_MOST))
        }
    }

    init {
        orientation = VERTICAL
        scroll.addView(list)
        scroll.visibility = View.GONE
        header.addView(row(false))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        header.setOnClickListener {
            open = !open
            header.removeAllViews()
            header.addView(row(open))
            scroll.visibility = if (open) View.VISIBLE else View.GONE
            refresh()
        }
    }

    fun refresh() {
        // Jawaban permintaan lama diabaikan
        val request = ++generation
        list.removeAllViews()
        if (!open) return
        list.addView(text("Memuat..."))
        load { result ->
            if (request != generation) return@load
            list.removeAllViews()
            val symbols = result.getOrNull()
            if (symbols == null) list.addView(text(result.exceptionOrNull()?.message ?: "Gagal memuat"))
            else if (symbols.isEmpty()) list.addView(text("Tidak ada simbol"))
            else symbols.take(300).forEach { symbol ->
                val row = text(symbol.name).apply {
                    setPadding(dp(20 + 14 * symbol.depth), 0, dp(8), 0)
                    setOnClickListener { jump(symbol) }
                }
                list.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, dp(32)))
            }
        }
    }

    private fun text(value: String) = TextView(context).apply {
        text = value
        textSize = 14f
        isSingleLine = true
        gravity = android.view.Gravity.CENTER_VERTICAL
        setTextColor(Color.parseColor("#E6E8EE"))
        setPadding(dp(8), 0, dp(8), 0)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
