package net.ts.taild80ca0.atlas.twa.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.ts.taild80ca0.atlas.twa.R

/**
 * Nunito Sans in the three weights the PWA loads (400, 600, 700). The PWA never loads a
 * 500, so the browser falls back to 400 for `font-medium`; [FontWeight.Medium] does the same here.
 */
val NunitoSans = FontFamily(
    Font(R.font.nunito_sans_regular, FontWeight.Normal),
    Font(R.font.nunito_sans_regular, FontWeight.Medium),
    Font(R.font.nunito_sans_semibold, FontWeight.SemiBold),
    Font(R.font.nunito_sans_bold, FontWeight.Bold),
)

/**
 * The text styles the PWA's views use. Sizes and line heights are Tailwind's (xs 12/16, sm 14/20,
 * base 16/24, 2xl 24/32), with the page titles of `application.css`: 1.75rem with -0.045em tracking.
 * Sizes are sp, so the system font scale still applies.
 */
@Immutable
class AlvaTextStyles(
    /** The page titles: 1.75rem, semibold, tracking -0.045em, line height 1.2. */
    val pageTitle: TextStyle,
    /** `text-2xl font-semibold tracking-tight`: titles of secondary screens (e.g. house access). */
    val heading: TextStyle,
    /** Default text, `text-base`. */
    val body: TextStyle,
    /** Subtitles and descriptions, `text-sm`. */
    val bodySmall: TextStyle,
    /** Hints and feedback, `text-xs`. */
    val caption: TextStyle,
    /** Buttons such as "Entrar": `text-sm font-semibold`. */
    val button: TextStyle,
)

private fun style(size: Float, line: Float, weight: FontWeight = FontWeight.Normal, tracking: TextUnit = 0.sp) =
    TextStyle(fontFamily = NunitoSans, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking)

val AlvaTypographyTokens = AlvaTextStyles(
    pageTitle = style(28f, 33.6f, FontWeight.SemiBold, (-0.045).em),
    heading = style(24f, 32f, FontWeight.SemiBold, (-0.025).em),
    body = style(16f, 24f),
    bodySmall = style(14f, 20f),
    caption = style(12f, 16f),
    button = style(14f, 20f, FontWeight.SemiBold),
)

/** Material's slots, so stock components (buttons, fields, menus) already speak Nunito Sans at PWA sizes. */
fun alvaMaterialTypography(t: AlvaTextStyles = AlvaTypographyTokens): Typography = Typography(
    displayLarge = t.pageTitle, displayMedium = t.pageTitle, displaySmall = t.pageTitle,
    headlineLarge = t.pageTitle, headlineMedium = t.pageTitle, headlineSmall = t.heading,
    titleLarge = t.heading, titleMedium = t.button, titleSmall = t.button,
    bodyLarge = t.body, bodyMedium = t.bodySmall, bodySmall = t.caption,
    labelLarge = t.button, labelMedium = t.caption, labelSmall = t.caption,
)
