package com.engcamera.gallery

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun extensionOf(name: String): String =
    name.lastIndexOf('.').takeIf { it > 0 }?.let { name.substring(it) }.orEmpty()

internal data class RenameSequence(val start: Long, val step: Long, val size: Int, val digits: Int) {
    fun number(index: Int) = start + step * index
    // -1 不补零，0 自动，正数是整批编号的最小宽度。
    val width = if (digits < 0) 0 else maxOf(digits, number(size - 1).toString().length)
    fun text(index: Int) = number(index).toString().padStart(width, '0')
}

internal class RenamePattern(
    private val input: String, private val batch: Boolean,
    private val sequence: RenameSequence = RenameSequence(1, 1, 1, 3),
) {
    private val format = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
    val template = input.trim().let {
        if (batch && variable.find(it) == null) it + "{num}" else it
    }

    fun next(original: String, time: Long, index: Int): String? {
        val ext = extensionOf(original)
        val raw = template
        val stem = if (batch) {
            variable.replace(raw) {
                when (it.value) {
                    "{num}" -> sequence.text(index)
                    "{name}" -> original.removeSuffix(ext)
                    "{date}" -> format.format(Date(time)).substringBefore('_')
                    else -> format.format(Date(time))
                }
            }
        } else if (raw.endsWith(ext, ignoreCase = true)) raw.dropLast(ext.length) else raw
        if (stem.isBlank() || stem.startsWith('.') || stem.endsWith('.') ||
            stem.any { it < ' ' || it in "\\/:*?\"<>|" }) return null
        val name = stem + ext
        return name.takeIf { it.toByteArray().size <= 255 }
    }

    companion object {
        val variable = Regex("""\{(num|time|date|name)\}""")
    }
}

internal class RenameTargets {
    private val owners = mutableMapOf<Pair<String, String>, Long>()

    fun reserve(folder: String, name: String, id: Long): Boolean =
        owners.put(folder.lowercase() to name.lowercase(), id) == null

    fun conflicts(folder: String, name: String, id: Long): Boolean =
        owners[folder.lowercase() to name.lowercase()]?.let { it != id } ?: false
}
