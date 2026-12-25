package id.limone

import android.graphics.Color
import java.io.File

/** Lencana huruf berwarna per jenis file, seperti di docs/referensi. */
object FileBadge {
    fun of(file: File): Pair<String, Int>? {
        val (label, color) = when (file.extension.lowercase()) {
            "ts", "tsx", "mts", "cts" -> "TS" to "#4FA3E3"
            "js", "jsx", "mjs", "cjs" -> "JS" to "#E8C84A"
            "css", "scss", "less" -> "#" to "#8B7CF0"
            "html", "htm", "xml" -> "<>" to "#E8834A"
            "json", "jsonc" -> "{}" to "#E8C84A"
            "md" -> "M" to "#7FB2E8"
            "py" -> "PY" to "#4FA3E3"
            "php" -> "PHP" to "#8B7CF0"
            "kt", "kts" -> "KT" to "#B98AE8"
            "java" -> "J" to "#E8834A"
            else -> return null
        }
        return label to Color.parseColor(color)
    }
}
