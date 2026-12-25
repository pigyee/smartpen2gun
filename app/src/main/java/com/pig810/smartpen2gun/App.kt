package com.pig810.smartpen2gun

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把没捕获到的异常写成文件，方便真机没连 adb 时也能把崩溃原因拿出来。
 * 文件在 App 的外部私有目录里：/sdcard/Android/data/com.pig810.smartpen2gun/files/crash-*.txt
 * （文件管理器能直接看到，卸载时一起删掉，不需要任何权限）。同时照常打 logcat。
 */
object CrashLog {
    private const val TAG = "smartpen2gun-crash"
    private const val PREFIX = "crash-"
    private const val KEEP = 5

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try {
                write(app, thread, e, "fatal")
            } catch (_: Throwable) {
                // 记录失败也不能影响系统自己的崩溃处理
            }
            previous?.uncaughtException(thread, e)
        }
    }

    fun write(context: Context, thread: Thread, e: Throwable, kind: String): File? {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        dir.mkdirs()
        dir.listFiles { f -> f.name.startsWith(PREFIX) }
            ?.sortedBy { it.name }
            ?.dropLast(KEEP - 1)
            ?.forEach { it.delete() }

        val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(dir, "$PREFIX$time-$kind.txt")
        val info = try {
            context.packageManager.getPackageInfo(context.packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        val trace = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()
        file.writeText(
            buildString {
                appendLine("app: ${context.packageName} v${info?.versionName} (${info?.versionCode})")
                appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}  Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine("abis: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
                appendLine("thread: ${thread.name}   kind: $kind")
                appendLine()
                append(trace)
            }
        )
        Log.e(TAG, "written to ${file.absolutePath}", e)
        return file
    }
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
