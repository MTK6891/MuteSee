package com.mutesee.data

import android.content.Context
import android.os.Build
import com.mutesee.R
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Severity label written at the start of each runtime log line. */
enum class LogLevel(val label: String) {
    Debug("D"),
    Info("I"),
    Warn("W"),
    Error("E"),
}

/**
 * Removes credentials and reduces user-visible paths before a message reaches memory,
 * disk or an exported file. The log must never carry cookies, tokens or signatures.
 */
object LogSanitizer {
    private const val MaxMessageLength = 2000

    private val headerCredential = Regex(
        "(?i)\\b(authorization|cookie|set-cookie|proxy-authorization)\\s*[:=]\\s*([^\\r\\n]+)",
    )
    private val bearer = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+")
    private val querySecret = Regex(
        "(?i)([?&])(token|access_token|refresh_token|id_token|key|api_key|sig|sign|signature|auth|session|sessionid|password|passwd|pwd|code)=([^&\\s]+)",
    )
    private val pairSecret = Regex(
        "(?i)\\b(token|access_token|refresh_token|id_token|api_key|secret|password|passwd|pwd|sign|sig)=([^&\\s,;]+)",
    )
    private val storagePath = Regex(
        "(?i)((?:/storage/(?:emulated/\\d+|self)(?:/primary)?|/sdcard)(?:/[^\\s,;:'\"\\)\\]]+)*)/([^/\\s,;:'\"\\)\\]]+)",
    )
    private val appDataPath = Regex(
        "(?i)(/(?:data/(?:user/\\d+|data)/[^/\\s]+/(?:files|cache))(?:/[^\\s,;:'\"\\)\\]]+)*)/([^/\\s,;:'\"\\)\\]]+)",
    )

    /** Returns a copy safe to store and share. */
    fun sanitize(message: String): String {
        var clean = message
            .replace(headerCredential) { "${it.groupValues[1]}: ***" }
            .replace(bearer, "Bearer ***")
            .replace(querySecret) { "${it.groupValues[1]}${it.groupValues[2]}=***" }
            .replace(pairSecret) { "${it.groupValues[1]}=***" }
        clean = clean
            .replace(storagePath) { "<storage>/${it.groupValues[2]}" }
            .replace(appDataPath) { "<app>/${it.groupValues[2]}" }
        return if (clean.length > MaxMessageLength) {
            clean.take(MaxMessageLength) + "…"
        } else {
            clean
        }
    }
}

/** Formats one timestamp in local time with millisecond precision. */
internal fun formatLogTime(epochMillis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(epochMillis))

/** In-memory tail of recent log lines, capped so it never grows without bound. */
class LogRingBuffer(private val capacity: Int = 2000) {
    private val lines = ArrayDeque<String>(minOf(capacity, 64))

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    @Synchronized
    fun add(line: String) {
        if (lines.size >= capacity) lines.removeFirst()
        lines.addLast(line)
    }

    @Synchronized
    fun snapshot(): List<String> = lines.toList()

    @Synchronized
    fun clear() = lines.clear()

    @Synchronized
    fun size(): Int = lines.size
}

/**
 * Append-only log file with size-based rotation.
 * Keeps [maxFiles] files in total: `app.log` plus `app.log.1` ... `app.log.<maxFiles-1>`.
 */
class RollingLogFile(
    private val directory: File,
    private val maxBytes: Long = DefaultMaxBytes,
    private val maxFiles: Int = DefaultMaxFiles,
) {
    init {
        require(maxBytes > 0) { "maxBytes must be positive" }
        require(maxFiles >= 1) { "maxFiles must be positive" }
    }

    fun currentFile(): File = File(directory, FileName)

    @Synchronized
    fun append(line: String) {
        if (!directory.exists()) directory.mkdirs()
        // A single runaway message must not fill a whole file by itself.
        val bounded = if (line.length > MaxLineChars) line.take(MaxLineChars) else line
        val bytes = (bounded + "\n").toByteArray(Charsets.UTF_8)
        val current = currentFile()
        if (current.exists() && current.length() + bytes.size > maxBytes) rotate()
        current.appendBytes(bytes)
    }

    /** Reads oldest-to-newest, silently skipping files that are missing or unreadable. */
    @Synchronized
    fun readAll(): List<String> {
        val result = ArrayList<String>()
        for (index in maxFiles - 1 downTo 1) {
            readInto(File(directory, "$FileName.$index"), result)
        }
        readInto(currentFile(), result)
        return result
    }

    @Synchronized
    fun clear() {
        currentFile().delete()
        for (index in 1 until maxFiles) {
            File(directory, "$FileName.$index").delete()
        }
    }

    private fun readInto(file: File, target: MutableList<String>) {
        if (!file.isFile) return
        runCatching {
            file.forEachLine { target.add(it) }
        }
    }

    private fun rotate() {
        if (maxFiles == 1) {
            currentFile().delete()
            return
        }
        File(directory, "$FileName.${maxFiles - 1}").delete()
        for (index in maxFiles - 2 downTo 1) {
            val source = File(directory, "$FileName.$index")
            if (source.exists()) source.renameTo(File(directory, "$FileName.${index + 1}"))
        }
        val current = currentFile()
        if (current.exists()) current.renameTo(File(directory, "$FileName.1"))
    }

    companion object {
        const val FileName = "app.log"
        const val DefaultMaxBytes = 1024L * 1024L
        const val DefaultMaxFiles = 3
        private const val MaxLineChars = 8 * 1024
    }
}

/** Builds the header and body of an exported log file. */
object LogExport {
    const val Divider = "-----"

    fun header(
        appName: String,
        version: String,
        androidRelease: String,
        sdkInt: Int,
        device: String,
        exportedAt: Long,
    ): String = buildString {
        appendLine("App: $appName $version")
        appendLine("Android: $androidRelease (SDK $sdkInt)")
        appendLine("Device: $device")
        appendLine("Exported: ${formatLogTime(exportedAt)}")
        appendLine(Divider)
    }

    fun build(
        appName: String,
        version: String,
        androidRelease: String,
        sdkInt: Int,
        device: String,
        exportedAt: Long,
        logs: List<String>,
    ): String = buildString {
        append(header(appName, version, androidRelease, sdkInt, device, exportedAt))
        if (logs.isNotEmpty()) {
            appendLine(logs.joinToString("\n"))
        }
    }
}

/**
 * Application-wide runtime logger.
 *
 * Install once from [android.app.Application.onCreate]. Every line is sanitized, kept in a
 * bounded memory ring for the log page and appended to rotating files under `filesDir/logs`.
 */
object AppLogger {
    private const val Tag = "MuteSeeLog"
    private val buffer = LogRingBuffer()
    @Volatile private var files: RollingLogFile? = null
    @Volatile private var logDirectory: File? = null
    @Volatile private var appVersion: String = ""
    @Volatile private var installed: Boolean = false

    /** Prepares the log directory, restores recent lines and records the startup banner. */
    @Synchronized
    fun install(context: Context, version: String) {
        val appContext = context.applicationContext
        val directory = File(appContext.filesDir, DirectoryName)
        logDirectory = directory
        appVersion = version
        val rolling = RollingLogFile(directory)
        files = rolling
        buffer.clear()
        rolling.readAll().takeLast(BufferLimit).forEach { buffer.add(it) }
        installed = true
        val device = deviceLabel()
        i(
            Tag,
            "Started MuteSee $version on Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), $device",
        )
    }

    fun d(tag: String, message: String) = write(LogLevel.Debug, tag, message)

    fun i(tag: String, message: String) = write(LogLevel.Info, tag, message)

    fun w(tag: String, message: String) = write(LogLevel.Warn, tag, message)

    fun e(tag: String, message: String) = write(LogLevel.Error, tag, message)

    /** Writes an uncaught exception and its stack before the process hands it to the system. */
    fun crash(threadName: String, throwable: Throwable) {
        write(LogLevel.Error, "Crash", "Uncaught on $threadName: ${throwable.javaClass.name}: ${throwable.message.orEmpty()}")
        val stack = StringWriter()
        PrintWriter(stack).use { throwable.printStackTrace(it) }
        val timestamp = formatLogTime(System.currentTimeMillis())
        synchronized(this) {
            for (line in stack.toString().lineSequence()) {
                if (line.isBlank()) continue
                val entry = "$timestamp ${LogLevel.Error.label}/Crash: ${LogSanitizer.sanitize(line)}"
                buffer.add(entry)
                runCatching { files?.append(entry) }
            }
        }
    }

    /** Recent lines currently held in memory (oldest first). */
    fun snapshot(): List<String> = buffer.snapshot()

    /** All lines stored in the rolling files (oldest first). */
    fun readAll(): List<String> = files?.readAll() ?: snapshot()

    /** Removes the memory buffer and every rotated log file. */
    @Synchronized
    fun clear() {
        buffer.clear()
        files?.clear()
    }

    /**
     * Writes a log export with device and app details in its header.
     * Returns `null` when the files directory cannot be written.
     */
    fun exportFile(context: Context, now: Long = System.currentTimeMillis()): File? {
        val appContext = context.applicationContext
        val directory = logDirectory ?: File(appContext.filesDir, DirectoryName)
        if (!directory.exists() && !directory.mkdirs()) return null
        val logs = readAll().ifEmpty { snapshot() }
        val device = deviceLabel().removePrefix("device=")
        val text = LogExport.build(
            appName = appContext.getString(R.string.app_name),
            version = appVersion.ifBlank { "0.1.0" },
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            device = device,
            exportedAt = now,
            logs = logs,
        )
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))
        val file = File(directory, "MuteSee-log-$stamp.txt")
        return runCatching { file.writeText(text); file }.getOrNull()
    }

    /** Text copied by the log page's copy action. */
    fun clipboardText(): String = readAll().joinToString("\n")

    private fun write(level: LogLevel, tag: String, message: String) {
        val timestamp = formatLogTime(System.currentTimeMillis())
        val safeTag = tag.replace('\n', ' ').take(32)
        val line = "$timestamp ${level.label}/$safeTag: ${LogSanitizer.sanitize(message)}"
        synchronized(this) {
            buffer.add(line)
            runCatching { files?.append(line) }
        }
    }

    private fun deviceLabel(): String {
        val manufacturer = Build.MANUFACTURER.trim()
        val model = Build.MODEL.trim()
        val device = if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model".trim()
        return "device=$device"
    }

    private const val DirectoryName = "logs"
    private const val BufferLimit = 2000
}
