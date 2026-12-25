package id.limone

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView

/** Potongan tampilan halaman Settings; ukurannya diukur dari docs/referensi (780 px = 390 dp). */
class Ui(val context: Context, val icons: Typeface) {
    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun color(hex: String) = Color.parseColor(hex)

    fun round(hex: String, radius: Int) = GradientDrawable().apply {
        setColor(color(hex))
        cornerRadius = dp(radius).toFloat()
    }

    fun text(value: CharSequence, size: Float = 14f, hex: String = FG) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color(hex))
        gravity = Gravity.CENTER_VERTICAL
        includeFontPadding = false
    }

    fun icon(glyph: String, size: Float = 16f, hex: String = MUTED) = text(glyph, size, hex).apply {
        typeface = icons
        gravity = Gravity.CENTER
    }

    fun title(value: String) = text(value, 13f, LINK).apply {
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(20), dp(8), dp(20), 0)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(40))
    }

    /** Kartu bersudut 12dp dengan garis pemisah antar baris. */
    fun card(rows: List<View>) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = round(CARD, 12)
        clipToOutline = true
        rows.forEachIndexed { index, row ->
            if (index > 0) addView(View(context).apply { setBackgroundColor(color(LINE)) },
                LinearLayout.LayoutParams(MATCH_PARENT, dp(1)))
            addView(row)
        }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            setMargins(dp(12), 0, dp(12), 0)
        }
    }

    /** Baris 46dp: judul (dan keterangan) di kiri, kontrol di kanan. */
    fun row(name: String, detail: String? = null, control: View? = null, click: (() -> Unit)? = null) =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(46)
            setPadding(dp(14), 0, dp(14), 0)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(name))
                if (detail != null) addView(text(detail, 12f, MUTED).apply { setPadding(0, dp(3), 0, 0) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (control != null) addView(control)
            if (click != null) setOnClickListener { click() }
        }

    /** Nilai terpilih diikuti panah. */
    fun value(label: String) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        if (label.isNotEmpty()) addView(text(label, 14f, MUTED).apply { setPadding(0, 0, dp(8), 0) })
        addView(icon("\uEAB6"))
    }

    fun link(label: String, detail: String?, click: () -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(if (detail == null) 46 else 51)
        setPadding(dp(14), dp(6), dp(14), dp(6))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon("\uEA60", 18f, LINK), LinearLayout.LayoutParams(dp(18), WRAP_CONTENT))
            addView(text(label, 14f, LINK).apply { setPadding(dp(7), 0, 0, 0) })
        })
        if (detail != null) addView(text(detail, 12f, MUTED).apply { setPadding(0, dp(4), 0, 0) })
        setOnClickListener { click() }
    }

    fun button(label: String, primary: Boolean, width: Int, click: () -> Unit) =
        text(label, 13f, if (primary) "#FFFFFF" else FG).apply {
            gravity = Gravity.CENTER
            background = round(if (primary) ACCENT else INPUT, 8)
            layoutParams = LinearLayout.LayoutParams(dp(width), dp(27))
            setOnClickListener { click() }
        }

    /** Sakelar 40x22dp seperti acuan (Switch bawaan bentuknya beda). */
    fun toggle(initial: Boolean, changed: (Boolean) -> Unit): View = object : View(context) {
        private var on = initial
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            isClickable = true
            contentDescription = if (on) "Aktif" else "Nonaktif"
            setOnClickListener {
                on = !on
                contentDescription = if (on) "Aktif" else "Nonaktif"
                invalidate()
                changed(on)
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(dp(40), dp(22))

        override fun onDraw(canvas: Canvas) {
            val radius = height / 2f
            paint.color = color(if (on) ACCENT else INPUT)
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
            paint.color = color(if (on) "#FFFFFF" else MUTED)
            canvas.drawCircle(if (on) width - radius else radius, radius, dp(8).toFloat(), paint)
        }
    }

    fun stepper(value: Int, min: Int, max: Int, changed: (Int) -> Unit) = LinearLayout(context).apply {
        var current = value
        background = round("#1F222A", 8)
        val number = text("$current").apply { gravity = Gravity.CENTER }
        fun side(label: String, hint: String, by: Int) = text(label, 16f).apply {
            gravity = Gravity.CENTER
            contentDescription = hint
            setOnClickListener {
                current = (current + by).coerceIn(min, max)
                number.text = "$current"
                changed(current)
            }
        }
        addView(side("\u2212", "Kurangi", -1), LinearLayout.LayoutParams(dp(32), dp(26)))
        addView(number, LinearLayout.LayoutParams(dp(40), dp(26)))
        addView(side("+", "Tambah", 1), LinearLayout.LayoutParams(dp(32), dp(26)))
    }

    companion object {
        const val BG = "#0B0C0F"
        const val CARD = "#15181F"
        const val LINE = "#242833"
        const val INPUT = "#303238"
        const val FG = "#E6E8EE"
        const val MUTED = "#9AA0AC"
        const val LINK = "#A8C7FA"
        const val ACCENT = "#746EF2"
        const val SELECTED = "#1D3053"
    }
}
