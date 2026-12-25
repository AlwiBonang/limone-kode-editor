package id.limone

/** Language server tambahan berbasis npm, disimpan sebagai data. */
data class ServerSpec(
    val name: String,
    val npm: String,
    val command: String,
    val args: String,
    val extensions: List<String>,
    val languageId: String
) {
    companion object {
        val PRESET = ServerSpec("Intelephense", "intelephense", "intelephense", "--stdio", listOf("php"), "php")

        /** Ekstensi yang sudah dilayani server bawaan. */
        val BUILT_IN = setOf(
            "ts", "tsx", "mts", "cts", "js", "jsx", "mjs", "cjs", "html", "htm", "css", "scss", "less", "json", "jsonc"
        )

        /** null berarti sah. */
        fun problem(spec: ServerSpec): String? = when {
            spec.name.isBlank() -> "Nama belum diisi"
            !spec.npm.matches(Regex("(@[a-z0-9._~-]+/)?[a-z0-9][a-z0-9._~-]*(@[A-Za-z0-9.^~-]+)?")) -> "Nama paket npm tidak sah"
            !spec.command.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]*")) -> "Perintah tidak sah"
            spec.extensions.isEmpty() || spec.extensions.any { !it.matches(Regex("[a-z0-9]+")) } -> "Ekstensi tidak sah"
            spec.extensions.any { it in BUILT_IN } -> "Ekstensi itu sudah dilayani server bawaan"
            spec.languageId.isBlank() -> "languageId belum diisi"
            else -> null
        }

        fun encode(list: List<ServerSpec>) = Json.write(list.map {
            mapOf(
                "name" to it.name, "npm" to it.npm, "command" to it.command, "args" to it.args,
                "extensions" to it.extensions, "languageId" to it.languageId
            )
        })

        fun decode(text: String): List<ServerSpec> = runCatching {
            Json.parse(text).list().map { it.obj() }.map { m ->
                ServerSpec(
                    m["name"].str()!!, m["npm"].str()!!, m["command"].str()!!, m["args"].str() ?: "--stdio",
                    m["extensions"].list().mapNotNull { it.str() }, m["languageId"].str()!!
                )
            }.filter { problem(it) == null }
        }.getOrDefault(emptyList())
    }
}
