package id.limone

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

/** Mencatat penyebab crash lalu menampilkannya. */
class LimoneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Layar log berjalan di proses sendiri; jangan sampai crash di sana berulang terus
        val process = runCatching { File("/proc/self/cmdline").readText().trim('\u0000') }.getOrDefault("")
        if (process.endsWith(":crash")) return

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val shown = runCatching {
                CrashLog.save(this, "Thread: ${thread.name}\n\n${error.stackTraceToString()}")
                CrashLog.show(this)
            }.isSuccess
            if (!shown) previous?.uncaughtException(thread, error)
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
        // Crash native dan aplikasi macet tidak lewat handler di atas; dibaca saat dibuka lagi
        runCatching { CrashLog.checkLastExit(this) }
    }
}

object CrashLog {
    private const val LIMIT = 100_000

    fun file(context: Context) = File(context.filesDir, "crash.txt")

    fun save(context: Context, detail: String) {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val header = "Limone $version\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "${Build.MANUFACTURER} ${Build.MODEL}\n$time\n"
        file(context).writeText((header + detail).take(LIMIT))
    }

    fun show(context: Context) {
        context.startActivity(
            Intent(context, CrashActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
    }

    fun checkLastExit(context: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val manager = context.getSystemService(ActivityManager::class.java)
        val last = manager.getHistoricalProcessExitReasons(null, 0, 10)
            .firstOrNull { it.processName == context.packageName } ?: return
        val cause = when (last.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Crash di kode native"
            ApplicationExitInfo.REASON_ANR -> "Aplikasi tidak merespons (ANR)"
            else -> return
        }
        val seen = context.getSharedPreferences("crash", Context.MODE_PRIVATE)
        if (seen.getLong("time", 0) >= last.timestamp) return
        seen.edit().putLong("time", last.timestamp).apply()
        // Jejak ANR berupa teks; jejak native berbentuk biner sehingga tidak disertakan
        val trace = if (last.reason == ApplicationExitInfo.REASON_ANR) {
            runCatching { last.traceInputStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
        } else ""
        save(context, "$cause\n${last.description.orEmpty()}\nStatus: ${last.status}\n\n$trace")
        show(context)
    }
}

class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = runCatching { CrashLog.file(this).readText() }.getOrDefault("Log tidak bisa dibaca")
        val pad = (16 * resources.displayMetrics.density).toInt()

        val title = TextView(this).apply {
            text = "Limone berhenti karena error"
            textSize = 18f
            setTextColor(Color.WHITE)
        }
        val detail = TextView(this).apply {
            text = report
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.LTGRAY)
            setTextIsSelectable(true)
        }
        val copy = Button(this).apply {
            text = "Salin log"
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Log error Limone", report))
                Toast.makeText(this@CrashActivity, "Log disalin", Toast.LENGTH_SHORT).show()
            }
        }
        val reopen = Button(this).apply {
            text = "Buka Limone lagi"
            setOnClickListener {
                startActivity(Intent(this@CrashActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0B0C0F.toInt())
            setPadding(pad, pad, pad, pad)
            fitsSystemWindows = true
            addView(title)
            addView(ScrollView(context).apply { addView(detail) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(copy)
            addView(reopen)
        })
    }
}
