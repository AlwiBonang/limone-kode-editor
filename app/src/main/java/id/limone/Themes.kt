package id.limone

import java.io.File
import java.util.zip.ZipInputStream

/** Satu tema warna format VS Code yang sudah digabung (include sudah diurai). */
class ThemeData(
    val name: String,
    val dark: Boolean,
    private val colors: Map<String, String>,
    private val rules: List<Any?>,
    private val semantic: Map<*, *>
) {
    val background get() = color("editor.background") ?: if (dark) "#1E1E1E" else "#FFFFFF"
    val foreground get() = color("editor.foreground") ?: global("foreground") ?: if (dark) "#D4D4D4" else "#333333"

    fun color(key: String) = colors[key]?.takeIf(::isColor)

    private fun global(key: String) = rules.map { it.obj() }.filter { it["scope"] == null }
        .mapNotNull { it["settings"].obj()[key].str() }.lastOrNull()?.takeIf(::isColor)

    /** Warna token untuk satu scope TextMate: aturan paling khusus menang, sama kuat maka yang terakhir. */
    fun token(scope: String): String? {
        var best: String? = null
        var score = 0
        rules.forEach { rule ->
            val map = rule.obj()
            val color = map["settings"].obj()["foreground"].str()?.takeIf(::isColor) ?: return@forEach
            val scopes = map["scope"].let { s -> s.str()?.split(',') ?: s.list().mapNotNull { it.str() } }
            scopes.map { it.trim() }.forEach {
                if ((scope == it || scope.startsWith("$it.")) && it.length >= score) {
                    best = color
                    score = it.length
                }
            }
        }
        return best
    }

    fun tokenOr(vararg scopes: String) = scopes.firstNotNullOfOrNull { token(it) } ?: foreground

    /** Warna untuk token semantik LSP; semanticTokenColors tema didahulukan. */
    fun semantic(type: String, readonly: Boolean): String? {
        val own = (if (readonly) semantic["$type.readonly"] ?: semantic["*.readonly"] else null) ?: semantic[type]
        (own.str() ?: own.obj()["foreground"].str())?.takeIf(::isColor)?.let { return it }
        val scopes = when (type) {
            "namespace" -> arrayOf("entity.name.namespace", "entity.name.type")
            "type", "class", "interface", "enum", "typeParameter", "struct" ->
                arrayOf("entity.name.type.$type", "entity.name.type", "support.class")
            "function", "method", "member" -> arrayOf("entity.name.function", "support.function")
            "variable", "property" ->
                if (readonly) arrayOf("variable.other.constant", "variable") else arrayOf("variable.other.readwrite", "variable")
            "parameter" -> arrayOf("variable.parameter", "variable")
            "enumMember" -> arrayOf("variable.other.enummember", "constant")
            else -> return null
        }
        return scopes.firstNotNullOfOrNull { token(it) }
    }

    /** Tiga titik contoh warna di daftar tema: keyword, fungsi, string. */
    fun dots() = listOf(
        tokenOr("keyword.control", "keyword"), tokenOr("entity.name.function"), tokenOr("string")
    )

    companion object {
        fun isColor(value: String) =
            value.startsWith("#") && value.length in intArrayOf(4, 5, 7, 9) && value.drop(1).all { it.digitToIntOrNull(16) != null }

        /** #RGB, #RRGGBB, atau #RRGGBBAA (urutan VS Code) menjadi ARGB Android. */
        fun argb(value: String): Int {
            var hex = value.drop(1)
            if (hex.length < 6) hex = hex.map { "$it$it" }.joinToString("")
            val rgb = hex.take(6).toLong(16)
            val alpha = if (hex.length == 8) hex.drop(6).toLong(16) else 255L
            return ((alpha shl 24) or rgb).toInt()
        }

        fun parse(text: String, fallbackName: String = "Tema"): ThemeData {
            val root = Json.parse(text).obj()
            val colors = root["colors"].obj().entries
                .mapNotNull { (k, v) -> v.str()?.let { k.toString() to it } }.toMap()
            val rules = root["tokenColors"].list().ifEmpty { root["settings"].list() }
            val type = root["type"].str() ?: root["uiTheme"].str() ?: ""
            val dark = !(type.contains("light") || type == "vs")
            return ThemeData(root["name"].str() ?: fallbackName, dark, colors, rules, root["semanticTokenColors"].obj())
        }
    }
}

/** Membaca isi arsip ekstensi VS Code (.vsix atau .zip) dengan batas ukuran. */
object Archive {
    private const val LIMIT = 80L * 1024 * 1024

    /** Path di dalam arsip selalu memakai "/" dan tidak boleh keluar dari akarnya. */
    fun normalize(base: String, relative: String): String? {
        val parts = ArrayList<String>()
        (base.split('/') + relative.split('/', '\\')).forEach {
            when (it) {
                "", "." -> {}
                ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
                else -> parts.add(it)
            }
        }
        return parts.joinToString("/")
    }

    fun extract(source: File, target: File) {
        var total = 0L
        var count = 0
        val top = target.canonicalPath + File.separator
        ZipInputStream(source.inputStream().buffered()).use { zip ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                val out = File(target, entry.name)
                require(out.canonicalPath.startsWith(top)) { "Arsip berisi path berbahaya" }
                if (entry.isDirectory) continue
                require(++count <= 20_000) { "Arsip terlalu banyak file" }
                out.parentFile?.mkdirs()
                out.outputStream().use { stream ->
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= LIMIT) { "Arsip terlalu besar" }
                        stream.write(buffer, 0, n)
                    }
                }
            }
        }
        require(count > 0) { "Bukan arsip .zip atau .vsix" }
    }

    /** package.json ekstensi: "extension/" pada .vsix, atau di akar / satu folder pada .zip. */
    fun manifest(root: File): File? = listOf(File(root, "extension/package.json"), File(root, "package.json"))
        .firstOrNull { it.isFile }
        ?: root.listFiles()?.map { File(it, "package.json") }?.firstOrNull { it.isFile }
}

/** Impor tema warna: .json langsung, atau semua tema di dalam .vsix/.zip. */
object ThemeImport {
    /** Menggabungkan "include" lalu mengembalikan isi tema. */
    fun merged(file: File, root: File, depth: Int = 0): LinkedHashMap<String, Any?> {
        require(depth < 8) { "include terlalu dalam" }
        require(file.length() < 4_000_000) { "File tema terlalu besar" }
        val own = Json.parse(file.readText()).obj()
        val result = LinkedHashMap<String, Any?>()
        own["include"].str()?.let { include ->
            val base = File(file.parentFile, include).canonicalFile
            require(base.path.startsWith(root.canonicalPath + File.separator)) { "include di luar paket" }
            require(base.isFile) { "File include tidak ada: $include (impor .vsix yang lengkap)" }
            result.putAll(merged(base, root, depth + 1))
        }
        val colors = LinkedHashMap<Any?, Any?>(result["colors"].obj())
        colors.putAll(own["colors"].obj())
        result["colors"] = colors
        result["tokenColors"] = result["tokenColors"].list() + own["tokenColors"].list()
        val semantic = LinkedHashMap<Any?, Any?>(result["semanticTokenColors"].obj())
        semantic.putAll(own["semanticTokenColors"].obj())
        result["semanticTokenColors"] = semantic
        own["name"]?.let { result["name"] = it }
        own["type"]?.let { result["type"] = it }
        return result
    }

    private fun slug(name: String) = name.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').ifEmpty { "tema" }

    private fun save(theme: LinkedHashMap<String, Any?>, name: String, type: String, target: File): String {
        theme["name"] = name
        theme["type"] = type
        val parsed = ThemeData.parse(Json.write(theme))
        require(parsed.color("editor.background") != null || theme["tokenColors"].list().isNotEmpty()) {
            "Bukan tema warna VS Code"
        }
        // Tanpa aturan global, warna teks dasar TextMate bisa hitam
        theme["tokenColors"] = listOf(
            mapOf("settings" to mapOf("foreground" to parsed.foreground, "background" to parsed.background))
        ) + theme["tokenColors"].list()
        val colors = LinkedHashMap<Any?, Any?>(theme["colors"].obj())
        colors["editor.background"] = parsed.background
        colors["editor.foreground"] = parsed.foreground
        theme["colors"] = colors
        target.mkdirs()
        val id = slug(name)
        File(target, "$id.json").writeText(Json.write(theme))
        return id
    }

    /** Mengembalikan id tema yang tersimpan di [target]. [work] folder sementara. */
    fun run(source: File, displayName: String, work: File, target: File): List<String> {
        val zip = source.inputStream().use { it.read() == 'P'.code && it.read() == 'K'.code }
        if (!zip) {
            val theme = merged(source, source.parentFile!!)
            val name = theme["name"].str() ?: displayName.substringBeforeLast('.')
            val type = theme["type"].str()
                ?: if (ThemeData.parse(Json.write(theme)).background.let(::isLight)) "light" else "dark"
            return listOf(save(theme, name, type, target))
        }
        work.deleteRecursively()
        work.mkdirs()
        try {
            Archive.extract(source, work)
            val manifest = requireNotNull(Archive.manifest(work)) { "package.json tidak ditemukan" }
            val themes = Json.parse(manifest.readText()).obj()["contributes"].obj()["themes"].list()
            require(themes.isNotEmpty()) { "Ekstensi ini tidak berisi tema warna" }
            return themes.map { item ->
                val info = item.obj()
                val path = requireNotNull(info["path"].str()) { "Tema tanpa path" }
                val file = File(manifest.parentFile, path).canonicalFile
                require(file.path.startsWith(work.canonicalPath + File.separator) && file.isFile) { "File tema tidak ada" }
                val label = info["label"].str()?.takeIf { !it.startsWith("%") } ?: file.nameWithoutExtension
                save(merged(file, work), label, if (info["uiTheme"].str() == "vs") "light" else "dark", target)
            }
        } finally {
            work.deleteRecursively()
        }
    }

    private fun isLight(color: String): Boolean {
        val c = ThemeData.argb(color)
        return ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) > 1600
    }
}
