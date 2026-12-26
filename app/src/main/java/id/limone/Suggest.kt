package id.limone

/** Memilih saran terbaik sebelum item popup dibuat. */
object Suggest {
    const val MAX = 6

    /** Makin kecil makin cocok; null berarti tidak cocok. */
    fun score(candidate: String, prefix: String): Int? {
        if (prefix.isEmpty()) return 0
        if (candidate.startsWith(prefix)) return if (candidate.length == prefix.length) 0 else 1
        if (candidate.startsWith(prefix, ignoreCase = true)) return 2
        if (candidate.isEmpty() || !candidate[0].equals(prefix[0], ignoreCase = true)) return null
        var next = 1
        for (i in 1 until candidate.length) {
            if (next < prefix.length && candidate[i].equals(prefix[next], ignoreCase = true)) next++
        }
        return if (next == prefix.length) 3 else null
    }

    fun <T> top(items: List<T>, text: (T) -> String, prefix: (T) -> String, sort: (T) -> String): List<T> =
        items.mapNotNull { item -> score(text(item), prefix(item))?.let { it to item } }
            .sortedWith(compareBy<Pair<Int, T>> { it.first }.thenBy { sort(it.second) })
            .take(MAX)
            .map { it.second }
}
