package id.limone

/** Satu tombol pintasan: label yang tampil dan aksinya. */
data class Shortcut(val label: String, val type: String, val value: String) {
    companion object {
        const val TEXT = "teks"
        const val KEY = "tombol"
        const val COMMAND = "perintah"

        val KEYS = listOf("Tab", "Esc", "Kiri", "Kanan", "Atas", "Bawah")
        val COMMANDS = listOf("Undo", "Redo", "Simpan", "Cari", "Format")
        private val PAIRS = listOf("()", "[]", "{}", "<>", "\"\"", "''", "``")

        /** Posisi kursor setelah menyisipkan: di tengah bila teksnya sepasang. */
        fun cursor(text: String) = if (text in PAIRS) 1 else text.length

        /** Label gaya lama (dipisah spasi) menjadi aksi. */
        fun of(label: String) = when (label) {
            "Tab" -> Shortcut(label, KEY, "Tab")
            "Esc" -> Shortcut(label, KEY, "Esc")
            "\u2190" -> Shortcut(label, KEY, "Kiri")
            "\u2192" -> Shortcut(label, KEY, "Kanan")
            "\u2191" -> Shortcut(label, KEY, "Atas")
            "\u2193" -> Shortcut(label, KEY, "Bawah")
            else -> Shortcut(label, TEXT, label)
        }

        val DEFAULTS = "Tab Esc \u2190 \u2192 \u2191 \u2193 { } < > ( ) / = \" '".split(' ').map(::of)

        private fun clean(value: String) = value.replace('\t', ' ').replace('\n', ' ')

        fun encode(list: List<Shortcut>) =
            list.joinToString("\n") { "${clean(it.label)}\t${it.type}\t${clean(it.value)}" }

        fun decode(text: String) = text.split('\n').mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 3 || parts[0].isEmpty()) null else Shortcut(parts[0], parts[1], parts[2])
        }
    }
}
