package com.engcamera.gallery

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun extensionOf(name: String): String =
    name.lastIndexOf('.').takeIf { it > 0 }?.let { name.substring(it) }.orEmpty()

internal class RenamePattern(private val input: String, private val batch: Boolean) {
    private val format = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
    val template = input.trim().let {
        if (batch && "{num}" !in it && "{time}" !in it) it + "{num}" else it
    }

    fun next(original: String, time: Long, index: Int): String? {
        val ext = extensionOf(original)
        val raw = template
        val stem = if (batch) {
            raw.replace("{num}", (index + 1).toString().padStart(3, '0'))
                .replace("{time}", format.format(Date(time)))
        } else if (raw.endsWith(ext, ignoreCase = true)) raw.dropLast(ext.length) else raw
        if (stem.isBlank() || stem.startsWith('.') || stem.endsWith('.') ||
            stem.any { it < ' ' || it in "\\/:*?\"<>|" }) return null
        val name = stem + ext
        return name.takeIf { it.toByteArray().size <= 255 }
    }
}

internal class RenameTargets {
    private val owners = mutableMapOf<Pair<String, String>, Long>()

    fun reserve(folder: String, name: String, id: Long): Boolean =
        owners.put(folder.lowercase() to name.lowercase(), id) == null

    fun conflicts(folder: String, name: String, id: Long): Boolean =
        owners[folder.lowercase() to name.lowercase()]?.let { it != id } ?: false
}
