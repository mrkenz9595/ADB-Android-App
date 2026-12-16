package com.example.ui.components

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object FormatUtils {
    fun formatFileSize(bytes: Long): String {
        if (bytes < 0L) return "Không rõ"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatTimestamp(millis: Long): String {
        if (millis <= 0L) return ""
        val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        return fmt.format(Date(millis))
    }

    fun monogramFor(appName: String, packageName: String): String {
        val clean = appName.trim()
        if (clean.isNotEmpty()) {
            val words = clean.split(' ', '-', '_').filter { it.isNotBlank() }
            return when {
                words.size >= 2 -> "${words[0].first().uppercaseChar()}${words[1].first().uppercaseChar()}"
                clean.length >= 2 -> clean.take(2).uppercase()
                else -> clean.uppercase()
            }
        }
        return packageName.substringAfterLast('.').take(2).uppercase().ifBlank { "AP" }
    }

    fun colorBucketFor(key: String): Int = abs(key.hashCode()) % 6
}
