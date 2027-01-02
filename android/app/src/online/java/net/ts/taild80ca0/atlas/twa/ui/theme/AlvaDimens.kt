package net.ts.taild80ca0.atlas.twa.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * The spacing scale, in steps of 4dp: the PWA's `--spacing` base (`p-1` … `p-12`). Screens name a
 * step, never a length: a value that looks like a transliterated `rem` (18.9, 25.6, 22.4…) is a bug,
 * so round it to the nearest step and use the token. [PwaThemeParityTest] keeps the steps and the CSS
 * base in sync.
 */
object AlvaSpacing {
    /** 1 step: 4dp (`p-1`). */
    val xs = 4.dp

    /** 2 steps: 8dp (`p-2`). */
    val sm = 8.dp

    /** 3 steps: 12dp (`p-3`). */
    val md = 12.dp

    /** 4 steps: 16dp (`p-4`). */
    val lg = 16.dp

    /** 5 steps: 20dp (`p-5`). */
    val xl = 20.dp

    /** 6 steps: 24dp (`p-6`). */
    val xxl = 24.dp

    /** 8 steps: 32dp (`p-8`). */
    val xxxl = 32.dp

    /** 12 steps: 48dp (`p-12`). */
    val huge = 48.dp
}

/**
 * The corner radii of `application.css` (`--radius-*`), as lengths: [AlvaShapes] turns them into
 * Compose shapes. `full` has no length (it is a circle), so it only exists as a shape.
 */
object AlvaRadius {
    /** The category chip and the small square buttons (`rounded-xs`). */
    val xs = 8.dp

    /** Fields, buttons and rows (`rounded-control`). */
    val control = 12.dp

    /** Cards, the add field and the toast (`rounded-card`). */
    val card = 16.dp

    /** The selected tab inside the floating capsule (`rounded-pill`). */
    val pill = 21.dp

    /** The floating navigation capsule itself (`rounded-capsule`). */
    val capsule = 26.dp

    /** Bottom sheets, such as the quick add panel (`rounded-sheet`). */
    val sheet = 28.dp
}

/** The rounded corners the PWA uses, as shapes; the names are the `--radius-*` tokens. */
object AlvaShapes {
    val Control = RoundedCornerShape(AlvaRadius.control)
    val Card = RoundedCornerShape(AlvaRadius.card)
    val Pill = RoundedCornerShape(AlvaRadius.pill)
    val Capsule = RoundedCornerShape(AlvaRadius.capsule)
    val Full = CircleShape
}

/** Sizes that are not spacing steps. */
object AlvaSize {
    /** Minimum touch target. The PWA asks for 44 CSS px (`--size-touch`); Android requires 48dp. */
    val TouchMin = 48.dp

    /** The widget preview of the configuration screen, one width per widget size. */
    val WidgetPreviewCompact = 190.dp
    val WidgetPreviewWide = 340.dp
}
