package com.savefordidine.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.savefordidine.app.ui.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** The phone shows the same colours as the website, and they stay readable (WCAG 2.2 AA). */
class ThemeTest {
    private fun contrast(a: Color, b: Color): Double {
        val (light, dark) = max(a.luminance(), b.luminance()) to min(a.luminance(), b.luminance())
        return (light + 0.05) / (dark + 0.05)
    }

    private fun hex(color: Color) = "#%06x".format(
        ((color.red * 255 + 0.5).toInt() shl 16) or ((color.green * 255 + 0.5).toInt() shl 8) or (color.blue * 255 + 0.5).toInt(),
    )

    @Test
    fun sameColoursAsTheWebsite() {
        val css = File("../../web/src/index.css").readText()
        for (look in Look.entries) {
            val selector = if (look == Look.TURQUOISE) ":root," else "[data-theme=\"${look.id}\"] {"
            val block = css.substringAfter(selector).substringBefore("}")
            val values = Regex("""--c-([a-z-]+): (#[0-9a-f]{6});""").findAll(block).associate { it.groupValues[1] to it.groupValues[2] }
            val phone = mapOf(
                "page" to look.page, "ink" to look.ink, "muted" to look.muted, "line" to look.line, "bar" to look.bar,
                "bar-ink" to look.barInk, "brand" to look.brand, "select" to look.select, "select-ink" to look.selectInk,
                "danger" to look.danger,
            )
            // A theme that does not repeat a value takes the one of Turquoise
            for ((name, color) in phone) {
                val web = values[name] ?: Regex("""--c-$name: (#[0-9a-f]{6});""").find(css)!!.groupValues[1]
                assertEquals("${look.id} $name", web, hex(color))
            }
        }
    }

    @Test
    fun readable() {
        for (look in Look.entries) {
            val text = listOf(
                "ink on page" to contrast(look.ink, look.page), "ink on white" to contrast(look.ink, Color.White),
                "muted on page" to contrast(look.muted, look.page), "muted on white" to contrast(look.muted, Color.White),
                "bar" to contrast(look.barInk, look.bar), "selection" to contrast(look.selectInk, look.select),
                "brand button" to contrast(look.brandInk, look.brand), "danger" to contrast(look.danger, Color.White),
                "danger on page" to contrast(look.danger, look.page), "message" to contrast(look.page, look.ink),
                "brand on white" to contrast(look.brand, Color.White),
            )
            for ((what, ratio) in text) assertTrue("${look.id} $what: $ratio", ratio >= 4.5)
        }
    }
}
