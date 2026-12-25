package id.limone

/** Apakah kursor ada di daftar kelas (className, class, atau @apply). Sengaja tanpa API Android. */
object ClassContext {
    /** Karakter yang memunculkan saran kelas sebelum ada huruf. Spasi sengaja tidak termasuk. */
    const val TRIGGERS = "-:/["

    private val pattern = Regex("""(\bclass(Name)?\s*=\s*\{?\s*(["'`])(?:(?!\3).)*$)|(@apply\s[^;{}]*$)""")

    fun matches(beforeCursor: String) = pattern.containsMatchIn(beforeCursor)
}
