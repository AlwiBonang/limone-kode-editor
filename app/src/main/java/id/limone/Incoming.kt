package id.limone

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import java.io.ByteArrayOutputStream
import java.io.File

/** File kiriman aplikasi lain ("Buka dengan"). copied: hanya salinan, file asli tidak ikut berubah. */
class Incoming(val file: File, val copied: Boolean) {

    companion object {
        private const val MAX = 1_000_000

        /** Memakai file aslinya bila path-nya bisa dibaca dan ditulis; selain itu disalin ke home/Diterima. */
        fun resolve(context: Context, uri: Uri, home: File): Incoming? = runCatching {
            val real = realPath(context, uri)
            if (real != null && real.isFile && real.canRead() && real.canWrite()) return Incoming(real, false)
            if (uri.scheme != "content") return null
            val data = context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (out.size() <= MAX) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            } ?: return null
            if (data.size > MAX) return null
            val dir = File(home, "Diterima").apply { mkdirs() }
            // Nama dari aplikasi lain: ambil bagian akhirnya saja, dan jangan menimpa isi yang berbeda
            val name = File(displayName(context, uri) ?: "file.txt").name.takeUnless { it == "." || it == ".." } ?: "file.txt"
            var target = File(dir, name)
            var n = 1
            while (target.exists() && !(target.isFile && target.readBytes().contentEquals(data))) {
                target = File(dir, "${n++}-$name")
            }
            if (!target.exists()) target.writeBytes(data)
            Incoming(target, true)
        }.getOrNull()

        /** Hanya path di penyimpanan HP, supaya aplikasi lain tidak bisa menunjuk file pribadi Limone. */
        private fun realPath(context: Context, uri: Uri): File? {
            val top = Environment.getExternalStorageDirectory().canonicalPath
            val path = when {
                uri.scheme == "file" -> uri.path
                uri.authority == context.packageName + ".file" -> return uri.path?.let(::File)
                uri.authority == "com.android.externalstorage.documents" -> {
                    val id = DocumentsContract.getDocumentId(uri)
                    if (id.startsWith("primary:")) "$top/" + id.removePrefix("primary:") else null
                }
                // Penyedia lain: tanyakan ke sistem file mana yang sebenarnya dibuka
                else -> context.contentResolver.openFileDescriptor(uri, "r")?.use {
                    Os.readlink("/proc/self/fd/${it.fd}")
                }
            } ?: return null
            val file = File(path).canonicalFile
            return file.takeIf { it.path.startsWith(top + File.separator) }
        }

        private fun displayName(context: Context, uri: Uri) =
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
    }
}
