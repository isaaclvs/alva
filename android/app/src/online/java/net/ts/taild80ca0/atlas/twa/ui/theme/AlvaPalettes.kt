package net.ts.taild80ca0.atlas.twa.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The four palettes of the PWA, copied from `app/assets/tailwind/application.css`
 * (`@theme`, `html[data-theme="light"]`, `html[data-color="pink"]`) and `pink_light.css`.
 * Pink dark only re-points some tokens; `warn` and `danger` keep the base dark values,
 * as in the CSS cascade. PwaThemeParityTest parses those files and compares.
 */
object AlvaPalettes {
    fun of(dark: Boolean, color: AlvaColor): AlvaColors = when {
        dark && color == AlvaColor.Teal -> TealDark
        !dark && color == AlvaColor.Teal -> TealLight
        dark -> PinkDark
        else -> PinkLight
    }

    val all: List<AlvaColors> get() = listOf(TealDark, TealLight, PinkDark, PinkLight)

    private fun rgb(hex: Int) = Color(0xFF000000.toInt() or hex)

    val TealDark: AlvaColors = AlvaColors(
        dark = true, color = AlvaColor.Teal,
        canvas = rgb(0x09090B), surface = rgb(0x18181B), surface2 = rgb(0x232327), line = rgb(0x2C2C31), fieldLine = rgb(0x707078),
        ink = rgb(0xF4F4F5), inkSoft = rgb(0xB4B4BC), inkFaint = rgb(0x8B8B94),
        accent = rgb(0x2DD4BF), accentStrong = rgb(0x5EEAD4), accentInk = rgb(0x09090B),
        accentSoft = rgb(0x2DD4BF).copy(alpha = 0.14f),
        warn = rgb(0xFBBF24), danger = rgb(0xF87171),
    )

    val TealLight: AlvaColors = AlvaColors(
        dark = false, color = AlvaColor.Teal,
        canvas = rgb(0xF4F4F5), surface = rgb(0xFFFFFF), surface2 = rgb(0xECECEF), line = rgb(0xE0E0E5), fieldLine = rgb(0x80808A),
        ink = rgb(0x18181B), inkSoft = rgb(0x52525B), inkFaint = rgb(0x656570),
        accent = rgb(0x0F766E), accentStrong = rgb(0x115E59), accentInk = rgb(0xFFFFFF),
        accentSoft = rgb(0x0F766E).copy(alpha = 0.10f),
        warn = rgb(0xB45309), danger = rgb(0xC81E1E),
    )

    val PinkDark: AlvaColors = AlvaColors(
        dark = true, color = AlvaColor.Pink,
        canvas = rgb(0x151014), surface = rgb(0x211B20), surface2 = rgb(0x30252D), line = rgb(0x3B2D36), fieldLine = rgb(0x86727D),
        ink = rgb(0xFAF4F7), inkSoft = rgb(0xB6A5AF), inkFaint = rgb(0xA28F99),
        accent = rgb(0xF59ABE), accentStrong = rgb(0xFFB6D1), accentInk = rgb(0x351323),
        accentSoft = rgb(0xF59ABE).copy(alpha = 0.14f),
        warn = rgb(0xFBBF24), danger = rgb(0xF87171),
    )

    val PinkLight: AlvaColors = AlvaColors(
        dark = false, color = AlvaColor.Pink,
        canvas = rgb(0xFCF8FA), surface = rgb(0xFFFFFF), surface2 = rgb(0xF6EDF2), line = rgb(0xEADDE4), fieldLine = rgb(0x918089),
        ink = rgb(0x30242C), inkSoft = rgb(0x66535E), inkFaint = rgb(0x786570),
        accent = rgb(0xB73570), accentStrong = rgb(0x922955), accentInk = rgb(0xFFFFFF),
        accentSoft = rgb(0xF8E8F0),
        warn = rgb(0x805000), danger = rgb(0xA32636),
    )
}
