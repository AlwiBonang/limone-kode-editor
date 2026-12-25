package id.limone

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.Inflater

/** Tema ikon file VS Code yang sudah diekstrak. */
class IconTheme private constructor(private val folder: File, private val root: Map<*, *>) {
    class Icon(val file: File?, val glyph: String?, val color: String?, val font: File?)

    private val definitions = root["iconDefinitions"].obj()

    private fun table(key: String) = root[key].obj().entries
        .associate { it.key.toString().lowercase() to it.value.toString() }

    private val fileNames = table("fileNames")
    private val extensions = table("fileExtensions")
    private val folderNames = table("folderNames")
    private val folderOpen = table("folderNamesExpanded")
    private val languages = table("languageIds")

    /** Urutan: nama file, ekstensi terpanjang, bahasa, lalu ikon default. */
    fun idFor(name: String, directory: Boolean, open: Boolean): String? {
        val lower = name.lowercase()
        if (directory) {
            return (if (open) folderOpen[lower] else null) ?: folderNames[lower]
                ?: (if (open) root["folderExpanded"].str() else null) ?: root["folder"].str()
        }
        fileNames[lower]?.let { return it }
        var dot = lower.indexOf('.')
        while (dot >= 0) {
            extensions[lower.substring(dot + 1)]?.let { return it }
            dot = lower.indexOf('.', dot + 1)
        }
        val extension = lower.substringAfterLast('.', "")
        LANGUAGES[extension]?.let { id -> languages[id]?.let { return it } }
        return root["file"].str()
    }

    private var top = folder

    private fun inside(path: String): File? {
        val file = File(folder, path).canonicalFile
        return file.takeIf { it.isFile && it.path.startsWith(top.canonicalPath + File.separator) }
    }

    fun icon(name: String, directory: Boolean, open: Boolean): Icon? {
        val definition = definitions[idFor(name, directory, open) ?: return null].obj()
        definition["iconPath"].str()?.let { path -> return inside(path)?.let { Icon(it, null, null, null) } }
        val code = definition["fontCharacter"].str() ?: return null
        val glyph = if (code.startsWith("\\")) {
            String(Character.toChars(code.drop(1).toIntOrNull(16) ?: return null))
        } else code
        val fonts = root["fonts"].list().map { it.obj() }
        val font = fonts.firstOrNull { it["id"] == definition["fontId"] } ?: fonts.firstOrNull() ?: return null
        val source = font["src"].list().map { it.obj() }
            .firstNotNullOfOrNull { item -> item["path"].str()?.let(::inside) } ?: return null
        return Icon(null, glyph, definition["fontColor"].str(), source)
    }

    companion object {
        private val LANGUAGES = mapOf(
            "js" to "javascript", "mjs" to "javascript", "cjs" to "javascript", "jsx" to "javascriptreact",
            "ts" to "typescript", "tsx" to "typescriptreact", "html" to "html", "htm" to "html", "css" to "css",
            "scss" to "scss", "less" to "less", "json" to "json", "jsonc" to "jsonc", "md" to "markdown",
            "php" to "php", "py" to "python", "java" to "java", "kt" to "kotlin", "sh" to "shellscript",
            "xml" to "xml", "yml" to "yaml", "yaml" to "yaml"
        )

        /** [directory] berisi hasil ekstrak; [index] memilih tema bila paketnya punya lebih dari satu. */
        fun load(directory: File, index: Int = 0): IconTheme {
            val manifest = requireNotNull(Archive.manifest(directory)) { "package.json tidak ditemukan" }
            val themes = Json.parse(manifest.readText()).obj()["contributes"].obj()["iconThemes"].list()
            require(themes.isNotEmpty()) { "Ekstensi ini tidak berisi tema ikon" }
            val path = requireNotNull(themes.getOrNull(index).obj()["path"].str()) { "Tema ikon tanpa path" }
            val file = File(manifest.parentFile, path).canonicalFile
            require(file.path.startsWith(directory.canonicalPath + File.separator) && file.isFile) { "File tema ikon tidak ada" }
            require(file.length() < 8_000_000) { "File tema ikon terlalu besar" }
            val theme = IconTheme(file.parentFile!!, Json.parse(file.readText()).obj())
            theme.top = directory
            theme.convertFonts()
            return theme
        }

        /** Font WOFF (dipakai Seti) tidak dibaca Android, jadi dibongkar menjadi TTF. */
        fun woffToSfnt(woff: ByteArray): ByteArray {
            fun int(at: Int) = (0 until 4).fold(0) { sum, i -> (sum shl 8) or (woff[at + i].toInt() and 255) }
            require(woff.size > 44 && int(0) == 0x774F4646) { "Bukan font WOFF" }
            val flavor = int(4)
            val count = int(12) ushr 16
            require(count in 1..200) { "Font WOFF rusak" }
            val tables = (0 until count).map { i ->
                val at = 44 + i * 20
                val offset = int(at + 4)
                val packed = int(at + 8)
                val size = int(at + 12)
                require(size in 0..20_000_000 && packed in 0..size && offset >= 0 && offset + packed <= woff.size) { "Font WOFF rusak" }
                val data = if (packed == size) woff.copyOfRange(offset, offset + size) else ByteArray(size).also { out ->
                    val inflater = Inflater()
                    inflater.setInput(woff, offset, packed)
                    var done = 0
                    while (done < size && !inflater.finished()) {
                        val n = inflater.inflate(out, done, size - done)
                        if (n == 0) break
                        done += n
                    }
                    inflater.end()
                    require(done == size) { "Font WOFF rusak" }
                }
                Triple(int(at), int(at + 16), data)
            }
            val bytes = ByteArrayOutputStream()
            val out = DataOutputStream(bytes)
            var selector = 0
            while (1 shl (selector + 1) <= count) selector++
            out.writeInt(flavor)
            out.writeShort(count)
            out.writeShort((1 shl selector) * 16)
            out.writeShort(selector)
            out.writeShort(count * 16 - (1 shl selector) * 16)
            var offset = 12 + 16 * count
            tables.forEach { (tag, checksum, data) ->
                out.writeInt(tag)
                out.writeInt(checksum)
                out.writeInt(offset)
                out.writeInt(data.size)
                offset += (data.size + 3) and 3.inv()
            }
            tables.forEach { (_, _, data) ->
                out.write(data)
                repeat((4 - data.size % 4) % 4) { out.write(0) }
            }
            return bytes.toByteArray()
        }
    }

    private fun convertFonts() {
        root["fonts"].list().forEach { font ->
            font.obj()["src"].list().forEach { source ->
                val path = source.obj()["path"].str() ?: return@forEach
                val file = inside(path) ?: return@forEach
                if (!file.name.endsWith(".woff", true)) return@forEach
                val target = File(file.path + ".ttf")
                if (!target.isFile) runCatching { target.writeBytes(woffToSfnt(file.readBytes())) }
            }
        }
    }

    /** File font yang dipakai untuk menggambar: hasil konversi bila aslinya WOFF. */
    fun drawable(font: File) = File(font.path + ".ttf").takeIf { it.isFile } ?: font
}
