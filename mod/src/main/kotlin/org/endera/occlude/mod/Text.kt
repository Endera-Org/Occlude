package org.endera.occlude.mod

import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor

private val tag = Regex("<(/?)([a-z_]+|#[0-9a-fA-F]{6})>")

/**
 * The part of MiniMessage our messages use: named and hex colors, decorations and their
 * closing tags. Anything else stays literal text, so a config written for Paper still reads fine.
 */
fun miniMessage(input: String): Component {
    val root = Component.empty()
    val styles = ArrayDeque<Pair<String, Style>>()
    var style = Style.EMPTY
    var last = 0
    fun text(until: Int) {
        if (until > last) root.append(Component.literal(input.substring(last, until)).withStyle(style))
    }
    for (match in tag.findAll(input)) {
        val closing = match.groupValues[1].isNotEmpty()
        val name = match.groupValues[2].lowercase()
        val applied = if (closing) null else apply(style, name) ?: continue
        if (closing && styles.none { it.first == name }) continue
        text(match.range.first)
        last = match.range.last + 1
        if (applied != null) {
            styles.addLast(name to style)
            style = applied
        } else {
            while (styles.isNotEmpty()) {
                val (opened, before) = styles.removeLast()
                style = before
                if (opened == name) break
            }
        }
    }
    text(input.length)
    return root
}

private fun apply(style: Style, name: String): Style? = when (name) {
    "bold", "b" -> style.withBold(true)
    "italic", "i", "em" -> style.withItalic(true)
    "underlined", "u" -> style.withUnderlined(true)
    "strikethrough", "st" -> style.withStrikethrough(true)
    "obfuscated", "obf" -> style.withObfuscated(true)
    else -> (if (name.startsWith('#')) name.substring(1).toInt(16) else colors[name])?.let { style.withColor(TextColor.fromRgb(it)) }
}

// MiniMessage's named colors, the classic chat palette.
private val colors = mapOf(
    "black" to 0x000000, "dark_blue" to 0x0000AA, "dark_green" to 0x00AA00, "dark_aqua" to 0x00AAAA,
    "dark_red" to 0xAA0000, "dark_purple" to 0xAA00AA, "gold" to 0xFFAA00, "gray" to 0xAAAAAA,
    "dark_gray" to 0x555555, "blue" to 0x5555FF, "green" to 0x55FF55, "aqua" to 0x55FFFF,
    "red" to 0xFF5555, "light_purple" to 0xFF55FF, "yellow" to 0xFFFF55, "white" to 0xFFFFFF,
)
