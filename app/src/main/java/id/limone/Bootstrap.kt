package id.limone

import android.content.Context
import android.system.Os
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.zip.ZipInputStream

/** Memasang bootstrap (bash, node, npm, git) dan menjalankan perintah di dalamnya. */
class Bootstrap(private val context: Context) {

    val prefix = File(context.filesDir, "usr")
    val home = File(context.filesDir, "home")
    val bash: String get() = File(prefix, "bin/bash").path

    /** Lingkungan untuk sesi terminal interaktif. */
    fun terminalEnvironment(): Array<String> {
        home.mkdirs()
        File(prefix, "tmp").mkdirs()
        fixScriptPaths()
        val env = HashMap(System.getenv())
        env.putAll(prefixEnvironment())
        env["HOME"] = home.path
        env["TERM"] = "xterm-256color"
        env["COLORTERM"] = "truecolor"
        return env.map { "${it.key}=${it.value}" }.toTypedArray()
    }

    /**
     * Skrip bawaan termux-tools masih menunjuk /data/data/com.termux. Hanya skrip teks yang diubah;
     * diperiksa tiap sesi karena pembaruan paket bisa mengembalikannya.
     */
    private fun fixScriptPaths() {
        val scripts = listOf("bin", "etc", "etc/profile.d").flatMap { File(prefix, it).listFiles().orEmpty().toList() }
        scripts.filter { it.isFile && !Files.isSymbolicLink(it.toPath()) && it.length() < 200_000 }.forEach { file ->
            runCatching {
                val isScript = file.name.endsWith(".sh") ||
                    file.inputStream().use { it.read() == '#'.code && it.read() == '!'.code }
                if (!isScript) return@runCatching
                val text = file.readText(Charsets.ISO_8859_1)
                val fixed = text.replace("/data/data/com.termux/", "/data/data/${context.packageName}/")
                // writeText menimpa isi saja, izin eksekusi tetap
                if (fixed != text) file.writeText(fixed, Charsets.ISO_8859_1)
            }
        }
    }

    /** Lingkungan untuk proses tanpa terminal (npm, language server). */
    fun processEnvironment(): Map<String, String> = prefixEnvironment() + ("HOME" to home.path)

    private fun prefixEnvironment(): Map<String, String> {
        val env = mutableMapOf(
            "PREFIX" to prefix.path,
            "TMPDIR" to File(prefix, "tmp").path,
            "PATH" to File(prefix, "bin").path,
            "LANG" to "en_US.UTF-8"
        )
        listOf("lib/libtermux-exec-ld-preload.so", "lib/libtermux-exec.so")
            .map { File(prefix, it) }
            .firstOrNull { it.exists() }
            ?.let { env["LD_PRELOAD"] = it.path }
        return env
    }

    val installed: Boolean
        get() = File(prefix, "bin/node").exists() && File(prefix, "bin/bash").exists()

    fun install(log: (String) -> Unit) {
        if (installed) return
        val zip = File(context.cacheDir, "bootstrap.zip")
        val staging = File(context.filesDir, "usr-staging")
        try {
            download(zip, log)
            log("Mengekstrak...")
            run("/system/bin/sh", "-c", "rm -rf '${staging.path}' '${prefix.path}'", log = log)
            extract(zip, staging)
            if (!staging.renameTo(prefix)) throw IOException("Gagal memindahkan hasil ekstrak")
        } finally {
            zip.delete()
        }
        val secondStage = File(prefix, "etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh")
        if (secondStage.exists()) {
            log("Menjalankan konfigurasi tahap kedua...")
            shell(secondStage.path, log)
        }
    }

    private fun download(target: File, log: (String) -> Unit) {
        val connection = URL(URL_BOOTSTRAP).openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            val total = connection.contentLengthLong
            var done = 0L
            var shown = -10L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        val percent = if (total > 0) done * 100 / total else 0
                        if (percent >= shown + 10) {
                            shown = percent
                            log("Mengunduh bootstrap $percent%")
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun extract(zip: File, staging: File) {
        staging.mkdirs()
        val root = staging.canonicalPath + File.separator
        val symlinks = mutableListOf<Pair<String, File>>()
        fun inside(name: String): File {
            val file = File(staging, name)
            if (!(file.canonicalPath + File.separator).startsWith(root)) throw IOException("Entri zip tidak sah: $name")
            return file
        }
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (entry.name == "SYMLINKS.txt") {
                    input.readBytes().toString(Charsets.UTF_8).lineSequence().filter { it.isNotBlank() }.forEach {
                        val parts = it.split("←")
                        if (parts.size != 2) throw IOException("Baris symlink tidak sah: $it")
                        symlinks += parts[0] to File(staging, parts[1])
                    }
                    continue
                }
                val file = inside(entry.name)
                if (entry.isDirectory) {
                    file.mkdirs()
                } else {
                    file.parentFile?.mkdirs()
                    file.outputStream().use { input.copyTo(it) }
                    Os.chmod(file.path, 448) // 0700
                }
            }
        }
        if (symlinks.isEmpty()) throw IOException("SYMLINKS.txt tidak ada")
        for ((target, link) in symlinks) {
            link.parentFile?.mkdirs()
            Os.symlink(target, link.path)
        }
    }

    /** Menjalankan perintah dengan bash milik bootstrap. Mengembalikan kode keluar. */
    fun shell(command: String, log: (String) -> Unit): Int =
        run(File(prefix, "bin/bash").path, "-c", command, log = log)

    private fun run(vararg command: String, log: (String) -> Unit): Int {
        home.mkdirs()
        File(prefix, "tmp").takeIf { prefix.exists() }?.mkdirs()
        val builder = ProcessBuilder(*command).redirectErrorStream(true)
        builder.directory(home)
        builder.environment().apply {
            put("HOME", home.path)
            // Hanya untuk program bootstrap, bukan shell sistem
            if (command[0].startsWith(prefix.path)) putAll(prefixEnvironment())
        }
        val process = builder.start()
        process.outputStream.close()
        process.inputStream.bufferedReader().forEachLine(log)
        return process.waitFor()
    }

    private companion object {
        const val URL_BOOTSTRAP =
            "https://github.com/AlwiBonang/limone-kode-editor/releases/download/bootstrap/bootstrap-aarch64.zip"
    }
}
