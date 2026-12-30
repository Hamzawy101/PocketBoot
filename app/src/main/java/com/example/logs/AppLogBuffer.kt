package com.example.logs

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Thread-safe in-memory ring buffer capturing USB, Root/Magisk, Flash, and Gadget events
 * so users can export complete diagnostics logs to a `.txt` file.
 */
object AppLogBuffer {
    private const val MAX_LINES = 800
    private val lock = Any()
    private val entries = ArrayDeque<String>(MAX_LINES)
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun log(tag: String, message: String) {
        val ts = synchronized(lock) { timeFmt.format(Date()) }
        val clean = message.replace('\r', ' ').trimEnd()
        val line = "$ts [$tag] $clean"
        synchronized(lock) {
            if (entries.size >= MAX_LINES) {
                entries.removeFirst()
            }
            entries.addLast(line)
        }
    }

    fun dump(): List<String> = synchronized(lock) { entries.toList() }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }
}
