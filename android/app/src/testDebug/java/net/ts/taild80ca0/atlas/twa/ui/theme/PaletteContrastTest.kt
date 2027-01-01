package net.ts.taild80ca0.atlas.twa.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG 2.2 contrast of the palette tokens that carry meaning, in the four theme × color combinations. */
class PaletteContrastTest {
    private fun channel(c: Float): Double = if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    private fun luminance(c: Color) = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    private fun ratio(a: Color, b: Color): Double {
        val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    private fun name(p: AlvaColors) = "${if (p.dark) "dark" else "light"} ${p.color.name.lowercase()}"

    @Test fun theEdgeOfAFieldReachesThreeToOneOnEverySurfaceItSitsOn() {
        for (p in AlvaPalettes.all) for ((surface, color) in listOf("canvas" to p.canvas, "surface" to p.surface, "surface-2" to p.surface2)) {
            val r = ratio(p.fieldLine, color)
            assertTrue("${name(p)}: field border on $surface is %.2f:1".format(r), r >= 3.0)
        }
    }

    @Test fun theDecorativeLineIsNotWhatDrawsAField() {
        // `line` is a hairline between rows and around cards (1.4:1); fields use `fieldLine`, which is clearly stronger.
        for (p in AlvaPalettes.all) assertTrue(name(p), ratio(p.fieldLine, p.surface) > ratio(p.line, p.surface) * 2)
    }

    @Test fun placeholdersAndSecondaryTextReachFourAndAHalfToOne() {
        for (p in AlvaPalettes.all) for ((surface, color) in listOf("canvas" to p.canvas, "surface" to p.surface)) {
            for ((token, ink) in listOf("ink-soft" to p.inkSoft, "ink-faint" to p.inkFaint)) {
                val r = ratio(ink, color)
                assertTrue("${name(p)}: $token on $surface is %.2f:1".format(r), r >= 4.5)
            }
        }
    }
}
