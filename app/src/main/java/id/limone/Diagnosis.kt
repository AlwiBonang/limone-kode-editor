package id.limone

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.ScrollView
import android.widget.TextView
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import kotlin.concurrent.thread

/** Sementara: membaca keadaan pewarnaan saat teks berubah putih. */
object Diagnosis {
    fun show(activity: Activity, editor: CodeEditor) {
        val state = state(activity, editor)
        thread {
            val log = runCatching {
                // Aplikasi hanya bisa membaca log miliknya sendiri, tanpa izin tambahan
                val process = ProcessBuilder("logcat", "-d", "-v", "brief", "*:W").redirectErrorStream(true).start()
                process.inputStream.bufferedReader().readLines().takeLast(60).joinToString("\n")
            }.getOrElse { "logcat gagal: $it" }
            activity.runOnUiThread { dialog(activity, "$state\n\n== LOG ==\n$log") }
        }
    }

    private fun state(activity: Activity, editor: CodeEditor): String = buildString {
        fun part(name: String, read: () -> Any?) {
            appendLine("$name: ${runCatching(read).getOrElse { "gagal ($it)" }}")
        }
        fun hex(id: Int) = "#%08X".format(editor.colorScheme.getColor(id))
        part("bahasa") { editor.editorLanguage.javaClass.name }
        part("tema") { "${Appearance.themeId(activity)} / ${ThemeRegistry.getInstance().currentThemeModel?.name}" }
        part("skema") { editor.colorScheme.javaClass.simpleName }
        part("teks biasa") { hex(EditorColorScheme.TEXT_NORMAL) }
        part("styles") { editor.styles?.spans?.let { "${it.javaClass.simpleName}, ${it.lineCount} baris" } ?: "kosong" }
        part("jumlah baris file") { editor.text.lineCount }
        // Format tiap span: kolom=id warna/warna
        runCatching {
            val reader = editor.styles!!.spans!!.read()
            for (line in 0 until minOf(editor.text.lineCount, 15)) {
                part("baris ${line + 1}") {
                    reader.getSpansOnLine(line).take(6).joinToString(" ") {
                        val id = TextStyle.getForegroundColorId(it.style)
                        "${it.column}=$id/${hex(id)}"
                    }
                }
            }
        }
        appendLine("== THREAD ==")
        Thread.getAllStackTraces().filterKeys { it.name.startsWith("AsyncAnalyzer") }.forEach { (worker, stack) ->
            appendLine("${worker.name} ${worker.state}")
            stack.take(8).forEach { appendLine("  $it") }
        }
        appendLine("main:")
        Thread.currentThread().stackTrace.take(3).forEach { appendLine("  $it") }
    }

    private fun dialog(activity: Activity, report: String) {
        if (activity.isFinishing) return
        val text = TextView(activity).apply {
            this.text = report
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(32, 16, 32, 16)
        }
        AlertDialog.Builder(activity)
            .setTitle("Diagnosa warna")
            .setView(ScrollView(activity).apply { addView(text) })
            .setPositiveButton("Salin") { _, _ ->
                (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("diagnosa", report))
            }
            .setNegativeButton("Tutup", null)
            .show()
    }
}
