package com.reelix.app.data.log

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CrashLogEntry(
    val fileName: String,
    val timestampMs: Long,
    val title: String,
    val content: String,
)

/**
 * 本地崩溃日志存储：把未捕获异常写入应用私有目录并只保留最近 [maxFiles] 份，
 * 方便电视端不接电脑时在设置页「关于」直接排查闪退原因。
 */
class CrashLogStore(
    private val crashDir: File,
    private val maxFiles: Int = DEFAULT_MAX_FILES,
) {
    fun record(
        threadName: String,
        throwable: Throwable,
        versionName: String,
        versionCode: Int,
        deviceInfo: String,
        nowMs: Long = System.currentTimeMillis(),
    ): File {
        crashDir.mkdirs()
        val file = nextFile(nowMs)
        val body = formatReport(
            threadName = threadName,
            throwable = throwable,
            versionName = versionName,
            versionCode = versionCode,
            deviceInfo = deviceInfo,
            nowMs = nowMs,
        )
        file.writeText(body, Charsets.UTF_8)
        pruneOldFiles()
        return file
    }

    fun listEntries(): List<CrashLogEntry> {
        val files = crashFiles().sortedByDescending { it.name }
        return files.mapNotNull { file ->
            runCatching {
                val content = file.readText(Charsets.UTF_8)
                val ts = parseTimestampMs(file.name) ?: file.lastModified()
                val firstExceptionLine = content.lineSequence()
                    .firstOrNull { it.startsWith("异常: ") || it.startsWith("Exception: ") }
                    ?.removePrefix("异常: ")
                    ?.removePrefix("Exception: ")
                    ?.take(60)
                    ?: file.name
                CrashLogEntry(
                    fileName = file.name,
                    timestampMs = ts,
                    title = firstExceptionLine,
                    content = content,
                )
            }.getOrNull()
        }
    }

    fun clearAll() {
        crashFiles().forEach { runCatching { it.delete() } }
    }

    private fun crashFiles(): List<File> {
        val list = crashDir.listFiles() ?: return emptyList()
        return list.filter { it.isFile && it.name.startsWith(FILE_PREFIX) && it.name.endsWith(FILE_EXT) }
    }

    private fun nextFile(nowMs: Long): File {
        val base = "$FILE_PREFIX$nowMs"
        var candidate = File(crashDir, "$base$FILE_EXT")
        var seq = 1
        while (candidate.exists()) {
            candidate = File(crashDir, "${base}_$seq$FILE_EXT")
            seq++
        }
        return candidate
    }

    private fun pruneOldFiles() {
        val files = crashFiles().sortedByDescending { it.name }
        if (files.size <= maxFiles) return
        files.drop(maxFiles).forEach { runCatching { it.delete() } }
    }

    private fun parseTimestampMs(fileName: String): Long? {
        val raw = fileName.removePrefix(FILE_PREFIX).removeSuffix(FILE_EXT)
        return raw.substringBefore('_').toLongOrNull()
    }

    private fun formatReport(
        threadName: String,
        throwable: Throwable,
        versionName: String,
        versionCode: Int,
        deviceInfo: String,
        nowMs: Long,
    ): String {
        val timeText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(nowMs))
        val stack = StringWriter().also { sw ->
            PrintWriter(sw).use { pw -> throwable.printStackTrace(pw) }
        }.toString()
        return buildString {
            appendLine("时间: $timeText")
            appendLine("版本: $versionName ($versionCode)")
            appendLine("设备: $deviceInfo")
            appendLine("线程: $threadName")
            appendLine("异常: ${throwable.javaClass.name}: ${throwable.message.orEmpty()}")
            appendLine()
            append(stack)
        }
    }

    companion object {
        const val DEFAULT_MAX_FILES = 5
        private const val FILE_PREFIX = "crash-"
        private const val FILE_EXT = ".log"

        fun forContext(context: Context): CrashLogStore =
            CrashLogStore(File(context.applicationContext.filesDir, "crashes"))
    }
}
