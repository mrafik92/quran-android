package io.github.mrafik92.quran

/*
 * The file format of Java's `java.util.Properties`, which earlier builds wrote each edition's record in: ISO 8859-1
 * text, one `key=value` to a line, with backslash escapes and `\uXXXX` for other characters.
 */

/** [values] in the order given, escaped as `Properties.store` escapes them. */
fun encodeProperties(values: Map<String, String>): ByteArray = buildString {
    values.forEach { (key, value) ->
        escapeProperty(key, escapeSpaces = true)
        append('=')
        escapeProperty(value, escapeSpaces = false)
        append('\n')
    }
}.encodeToByteArray()

private fun StringBuilder.escapeProperty(text: String, escapeSpaces: Boolean) {
    text.forEachIndexed { index, char ->
        when (char) {
            ' ' -> append(if (index == 0 || escapeSpaces) "\\ " else " ")
            '\t' -> append("\\t")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\u000c' -> append("\\f")
            '\\', '=', ':', '#', '!' -> append('\\').append(char)
            else -> if (char.code < 0x20 || char.code > 0x7e) {
                append("\\u").append(char.code.toString(16).uppercase().padStart(4, '0'))
            } else {
                append(char)
            }
        }
    }
}

/** The keys and values in [bytes], read as `Properties.load` reads a stream. A later key replaces an earlier one. */
fun decodeProperties(bytes: ByteArray): Map<String, String> {
    val text = CharArray(bytes.size) { (bytes[it].toInt() and 0xff).toChar() }.concatToString()
    val values = linkedMapOf<String, String>()
    for (line in logicalLines(text)) {
        var index = 0
        val key = StringBuilder()
        while (index < line.length) {
            val char = line[index]
            if (char == '\\' && index + 1 < line.length) {
                key.append(char).append(line[index + 1])
                index += 2
                continue
            }
            if (char == '=' || char == ':' || char.isPropertySpace()) break
            key.append(char)
            index++
        }
        while (index < line.length && line[index].isPropertySpace()) index++
        if (index < line.length && (line[index] == '=' || line[index] == ':')) index++
        while (index < line.length && line[index].isPropertySpace()) index++
        values[unescapeProperty(key.toString())] = unescapeProperty(line.substring(index))
    }
    return values
}

private fun Char.isPropertySpace() = this == ' ' || this == '\t' || this == '\u000c'

/** The file's lines with comments and blank lines left out, continuation lines joined, and leading space removed. */
private fun logicalLines(text: String): List<String> {
    val lines = mutableListOf<String>()
    val physical = text.split("\r\n", "\n", "\r")
    var pending: StringBuilder? = null
    for (raw in physical) {
        val trimmed = raw.dropWhile { it.isPropertySpace() }
        if (pending == null && (trimmed.isEmpty() || trimmed[0] == '#' || trimmed[0] == '!')) continue
        val trailingSlashes = trimmed.takeLastWhile { it == '\\' }.length
        val continues = trailingSlashes % 2 == 1
        val content = if (continues) trimmed.dropLast(1) else trimmed
        val line = (pending ?: StringBuilder()).append(content)
        if (continues) {
            pending = line
        } else {
            lines += line.toString()
            pending = null
        }
    }
    pending?.let { lines += it.toString() }
    return lines
}

private fun unescapeProperty(text: String): String = buildString {
    var index = 0
    while (index < text.length) {
        val char = text[index++]
        if (char != '\\' || index >= text.length) {
            if (char != '\\') append(char)
            continue
        }
        when (val escaped = text[index++]) {
            't' -> append('\t')
            'n' -> append('\n')
            'r' -> append('\r')
            'f' -> append('\u000c')
            'u' -> {
                val hex = text.substring(index, minOf(index + 4, text.length))
                require(hex.length == 4) { "Malformed \\uxxxx encoding." }
                append(hex.toInt(16).toChar())
                index += 4
            }
            else -> append(escaped)
        }
    }
}
