package id.limone

/** Pembaca dan penulis JSON kecil. Komentar dan koma di akhir diterima, seperti file milik VS Code. */
object Json {
    fun parse(source: String): Any? {
        var i = 0
        fun fail(): Nothing = throw IllegalArgumentException("JSON tidak sah di posisi $i")
        fun skip() {
            while (i < source.length) {
                val c = source[i]
                if (c.isWhitespace() || c == '\uFEFF') i++
                else if (source.startsWith("//", i)) {
                    while (i < source.length && source[i] != '\n') i++
                } else if (source.startsWith("/*", i)) {
                    val end = source.indexOf("*/", i + 2)
                    i = if (end < 0) source.length else end + 2
                } else return
            }
        }
        fun string(): String {
            val out = StringBuilder()
            i++
            while (i < source.length) {
                val c = source[i++]
                if (c == '"') return out.toString()
                if (c != '\\') {
                    out.append(c)
                    continue
                }
                if (i >= source.length) fail()
                when (val e = source[i++]) {
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    'r' -> out.append('\r')
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000C')
                    'u' -> {
                        if (i + 4 > source.length) fail()
                        out.append(source.substring(i, i + 4).toInt(16).toChar())
                        i += 4
                    }
                    else -> out.append(e)
                }
            }
            fail()
        }
        fun value(depth: Int): Any? {
            if (depth > 64) fail()
            skip()
            if (i >= source.length) fail()
            return when (source[i]) {
                '{' -> {
                    i++
                    val map = LinkedHashMap<String, Any?>()
                    while (true) {
                        skip()
                        if (i >= source.length) fail()
                        if (source[i] == '}') break
                        if (source[i] != '"') fail()
                        val key = string()
                        skip()
                        if (i >= source.length || source[i++] != ':') fail()
                        map[key] = value(depth + 1)
                        skip()
                        if (i < source.length && source[i] == ',') i++
                        else if (i >= source.length || source[i] != '}') fail()
                    }
                    i++
                    map
                }
                '[' -> {
                    i++
                    val list = ArrayList<Any?>()
                    while (true) {
                        skip()
                        if (i >= source.length) fail()
                        if (source[i] == ']') break
                        list.add(value(depth + 1))
                        skip()
                        if (i < source.length && source[i] == ',') i++
                        else if (i >= source.length || source[i] != ']') fail()
                    }
                    i++
                    list
                }
                '"' -> string()
                else -> {
                    val start = i
                    while (i < source.length && source[i] !in ",]}/" && !source[i].isWhitespace()) i++
                    when (val word = source.substring(start, i)) {
                        "true" -> true
                        "false" -> false
                        "null" -> null
                        else -> word.toDoubleOrNull() ?: fail()
                    }
                }
            }
        }
        return value(0)
    }

    fun write(value: Any?): String = when (value) {
        null -> "null"
        is String -> buildString {
            append('"')
            value.forEach { c ->
                when {
                    c == '"' || c == '\\' -> append('\\').append(c)
                    c == '\n' -> append("\\n")
                    c < ' ' -> append("\\u%04x".format(c.code))
                    else -> append(c)
                }
            }
            append('"')
        }
        is Map<*, *> -> value.entries.joinToString(",", "{", "}") { write(it.key.toString()) + ":" + write(it.value) }
        is List<*> -> value.joinToString(",", "[", "]") { write(it) }
        else -> value.toString()
    }
}

fun Any?.obj(): Map<*, *> = this as? Map<*, *> ?: emptyMap<Any, Any>()
fun Any?.list(): List<*> = this as? List<*> ?: emptyList<Any>()
fun Any?.str(): String? = this as? String
