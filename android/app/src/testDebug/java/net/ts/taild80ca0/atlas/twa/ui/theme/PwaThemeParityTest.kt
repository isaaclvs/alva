package net.ts.taild80ca0.atlas.twa.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import java.io.File
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Compose palettes must be the PWA's: this test reads the real CSS (and the Ruby helper with the
 * `theme-color`) from the repository and resolves them the way the browser's cascade does, for each of
 * the four theme × color combinations. Changing a token in the CSS without copying it here fails.
 */
class PwaThemeParityTest {
    private val combos = listOf(
        Triple("dark teal", true, AlvaColor.Teal), Triple("light teal", false, AlvaColor.Teal),
        Triple("dark pink", true, AlvaColor.Pink), Triple("light pink", false, AlvaColor.Pink),
    )

    private fun repoFile(path: String): File =
        listOf("../../$path", "../$path", path).map(::File).firstOrNull { it.isFile }
            ?: error("$path not found from ${File(".").absoluteFile}; run the tests from the repository checkout")

    private val application by lazy { repoFile("app/assets/tailwind/application.css").readText() }
    private val pinkLight by lazy { repoFile("app/assets/tailwind/pink_light.css").readText() }

    /** Declarations of the first rule whose selector is exactly [selector]. */
    private fun block(css: String, selector: String): Map<String, String> {
        val start = css.indexOf("$selector {")
        check(start >= 0) { "rule not found: $selector" }
        val body = css.substring(start + selector.length + 2).substringBefore("}")
        return Regex("""(--color-[\w-]+):\s*([^;]+);""").findAll(body).associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    /** Every custom property of the first `@theme` block, whatever its family. */
    private fun themeTokens(): Map<String, String> {
        val start = application.indexOf("@theme {")
        check(start >= 0) { "@theme not found" }
        val body = application.substring(start + "@theme {".length).substringBefore("\n}")
        return Regex("""(--[\w-]+):\s*([^;]+);""").findAll(body).associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    /** The cascade of application.css and pink_light.css for one combination. */
    private fun cssTokens(dark: Boolean, color: AlvaColor): Map<String, String> {
        val tokens = block(application, "@theme").toMutableMap()
        if (!dark) tokens += block(application, """html[data-theme="light"]""")
        if (color == AlvaColor.Pink) {
            tokens += if (dark) block(application, """html[data-color="pink"]:not([data-theme="light"])""")
            else block(pinkLight, """html[data-color="pink"][data-theme="light"]""")
        }
        return tokens
    }

    private fun parseColor(css: String): Color {
        Regex("""#([0-9a-fA-F]{6})""").matchEntire(css)?.let { return Color(0xFF000000.toInt() or it.groupValues[1].toInt(16)) }
        val rgb = Regex("""rgb\((\d+) (\d+) (\d+) / ([\d.]+)\)""").matchEntire(css) ?: error("unsupported color: $css")
        val (r, g, b) = rgb.groupValues.drop(1).take(3).map { it.toInt() }
        return Color(r, g, b, (rgb.groupValues[4].toFloat() * 255).roundToInt())
    }

    private fun assertSame(label: String, expected: Color, actual: Color) =
        assertEquals("$label: expected #%08X but was #%08X".format(expected.toArgb(), actual.toArgb()), expected.toArgb(), actual.toArgb())

    @Test fun everySemanticTokenMatchesTheCascadeInAllFourCombinations() {
        for ((name, dark, color) in combos) {
            val css = cssTokens(dark, color)
            val palette = AlvaPalettes.of(dark, color)
            val expected = mapOf(
                "canvas" to palette.canvas, "surface" to palette.surface, "surface-2" to palette.surface2, "line" to palette.line, "field-line" to palette.fieldLine,
                "ink" to palette.ink, "ink-soft" to palette.inkSoft, "ink-faint" to palette.inkFaint,
                "accent" to palette.accent, "accent-strong" to palette.accentStrong, "accent-ink" to palette.accentInk,
                "accent-soft" to palette.accentSoft, "warn" to palette.warn, "danger" to palette.danger,
            )
            for ((token, actual) in expected) assertSame("$name --color-$token", parseColor(css.getValue("--color-$token")), actual)
            assertEquals(name, dark, palette.dark)
            assertEquals(name, color, palette.color)
        }
    }

    @Test fun everyColorTokenOfTheCssIsCoveredByTheTheme() {
        val covered = setOf("canvas", "surface", "surface-2", "line", "field-line", "ink", "ink-soft", "ink-faint",
            "accent", "accent-strong", "accent-ink", "accent-soft", "warn", "danger")
        assertEquals(covered, block(application, "@theme").keys.map { it.removePrefix("--color-") }.toSet())
    }

    // ---- The dimension scales: one source of numbers for the PWA, Compose and the XML layer. ----

    private val tokens by lazy { themeTokens() }

    /** A CSS length in px/rem as a Compose dp (1rem = 16px, the browser's default and the app's base). */
    private fun cssDp(label: String, value: String): Float {
        val match = Regex("""([\d.]+)(px|rem)""").matchEntire(value.trim()) ?: error("unsupported length for $label: $value")
        return match.groupValues[1].toFloat() * if (match.groupValues[2] == "rem") 16f else 1f
    }

    private fun assertDp(label: String, css: String, actual: Dp) =
        assertEquals("$label: the CSS says ${cssDp(label, css)}dp but Compose has ${actual.value}dp",
            cssDp(label, css), actual.value, 0.01f)

    /** `alva_dimens.xml`: the tokens the XML drawables and layouts use, so those never hard-code a length. */
    private val xmlDimens by lazy {
        val text = repoFile("android/app/src/main/res/values/alva_dimens.xml").readText()
        Regex("""<dimen name="([\w]+)">([\d.]+)dp</dimen>""").findAll(text).associate { it.groupValues[1] to it.groupValues[2].toFloat() }
    }

    private fun assertXmlDimen(name: String, expected: Float) =
        assertEquals("R.dimen.$name", expected, xmlDimens[name] ?: error("R.dimen.$name is missing from alva_dimens.xml"), 0.01f)

    @Test fun theRadiusScaleIsTheSameOnEverySide() {
        val radii = listOf(
            "xs" to AlvaRadius.xs, "control" to AlvaRadius.control, "card" to AlvaRadius.card,
            "pill" to AlvaRadius.pill, "capsule" to AlvaRadius.capsule, "sheet" to AlvaRadius.sheet,
        )
        for ((name, dp) in radii) {
            assertDp("--radius-$name", tokens.getValue("--radius-$name"), dp)
            assertXmlDimen("alva_radius_$name", dp.value)
        }
        assertEquals(setOf(8f, 12f, 16f, 21f, 26f, 28f), radii.map { it.second.value }.toSet())
        // The shapes are built from the radii: a shape is `RoundedCornerShape` of its token, not a literal.
        for ((shape, dp) in listOf(
            AlvaShapes.Control to AlvaRadius.control, AlvaShapes.Card to AlvaRadius.card,
            AlvaShapes.Pill to AlvaRadius.pill, AlvaShapes.Capsule to AlvaRadius.capsule,
        )) assertEquals("shape of $dp", androidx.compose.foundation.shape.RoundedCornerShape(dp), shape)
        assertEquals(androidx.compose.foundation.shape.CircleShape, AlvaShapes.Full)
    }

    @Test fun theSpacingScaleIsTheSameOnEverySide() {
        val steps = listOf(
            "xs" to AlvaSpacing.xs, "sm" to AlvaSpacing.sm, "md" to AlvaSpacing.md, "lg" to AlvaSpacing.lg,
            "xl" to AlvaSpacing.xl, "xxl" to AlvaSpacing.xxl, "xxxl" to AlvaSpacing.xxxl, "huge" to AlvaSpacing.huge,
        )
        // 4, 8, 12, 16, 20, 24, 32, 48: every step is a multiple of the 4px base the CSS names.
        assertEquals(listOf(4f, 8f, 12f, 16f, 20f, 24f, 32f, 48f), steps.map { it.second.value })
        val base = tokens.getValue("--spacing")
        assertEquals("the base of the scale", 4f, cssDp("--spacing", base), 0.01f)
        for ((name, dp) in steps) assertXmlDimen("alva_space_$name", dp.value)
    }

    @Test fun theTouchTargetIsThePlatformsOwnFloor() {
        // The minimum touch target is the platform's own floor, never below it: 44 CSS px, 48dp.
        assertEquals(44f, cssDp("--size-touch", tokens.getValue("--size-touch")), 0.01f)
        assertXmlDimen("alva_size_touch", AlvaSize.TouchMin.value)
        assertTrue("the Android touch target is at least the PWA's", AlvaSize.TouchMin.value >= 44f)
        assertTrue("48dp is Material's minimum", AlvaSize.TouchMin.value >= 48f)
    }

    @Test fun theTitleTextTokenMatchesTheComposeTypography() {
        val t = AlvaTypographyTokens
        assertDp("--text-title", tokens.getValue("--text-title"), Dp(t.pageTitle.fontSize.value))
        assertEquals("--text-title tracking", tracking(tokens.getValue("--text-title--letter-spacing")), t.pageTitle.letterSpacing.value, 0.0005f)
        assertEquals("--text-title line height", 1.2f, tokens.getValue("--text-title--line-height").toFloat(), 0.001f)
    }

    /** A CSS tracking such as `-0.045em` as the em fraction Compose's `em` uses. */
    private fun tracking(css: String): Float =
        css.trim().removeSuffix("em").toFloatOrNull() ?: error("unsupported tracking: $css")


    @Test fun systemBarsUseThePwaThemeColorOfEachCombination() {
        val helper = repoFile("app/helpers/application_helper.rb").readText()
        val themeColors = Regex(""""(teal|pink)" => \{ "dark" => "(#\w+)", "light" => "(#\w+)" \}""").findAll(helper)
            .associate { it.groupValues[1] to (it.groupValues[2] to it.groupValues[3]) }
        assertEquals(setOf("teal", "pink"), themeColors.keys)
        for ((name, dark, color) in combos) {
            val (darkHex, lightHex) = themeColors.getValue(color.name.lowercase())
            assertSame("$name theme-color", parseColor(if (dark) darkHex else lightHex), AlvaPalettes.of(dark, color).systemBar)
        }
    }

    @Test fun theFourPalettesAreDistinctAndDefaultToDarkTeal() {
        assertEquals(4, AlvaPalettes.all.map { it.canvas.toArgb() }.toSet().size)
        assertEquals(AlvaPalettes.TealDark, AlvaPalettes.of(dark = true, color = AlvaColor.Teal))
        assertNotEquals(AlvaPalettes.PinkDark.accent, AlvaPalettes.TealDark.accent)
    }

    @Test fun materialSchemeIsDrivenByTheTokens() {
        for (palette in AlvaPalettes.all) {
            val scheme = palette.toMaterial()
            assertSame("primary", palette.accent, scheme.primary)
            assertSame("onPrimary", palette.accentInk, scheme.onPrimary)
            assertSame("background", palette.canvas, scheme.background)
            assertSame("surface", palette.surface, scheme.surface)
            assertSame("onSurface", palette.ink, scheme.onSurface)
            assertSame("outlineVariant", palette.line, scheme.outlineVariant)
            assertSame("error", palette.danger, scheme.error)
        }
    }
}
