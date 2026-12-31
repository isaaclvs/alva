package net.ts.taild80ca0.atlas.twa.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.ts.taild80ca0.atlas.twa.ui.theme.*

/** The button alone, shared by the Lista's card and the shopping footer, which keeps only this. */
@Composable
internal fun FinishShoppingAction(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(vertical = AlvaSpacing.md),
) {
    val colors = AlvaTheme.colors
    Button(onClick, enabled = enabled, shape = AlvaShapes.Card, border = BorderStroke(1.dp, colors.accent),
        colors = ButtonDefaults.buttonColors(containerColor = colors.accentSoft, contentColor = colors.accentStrong),
        modifier = modifier.testTag("finish-shopping"), contentPadding = contentPadding) {
        // One line always: without it the shopping footer would squeeze the label in two instead of wrapping the row.
        Text("Compra feita", style = AlvaTheme.type.body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
    }
}

internal fun finishHelp(purchased: Int) =
    "Guarda $purchased ${if (purchased == 1) "item" else "itens"} no histórico para sugerir depois; pendentes continuam na lista."

@Composable
internal fun FinishShoppingButton(purchased: Int, enabled: Boolean, onClick: () -> Unit) {
    val colors = AlvaTheme.colors
    Column(Modifier.fillMaxWidth().padding(top = AlvaSpacing.sm, bottom = AlvaSpacing.lg)) {
        FinishShoppingAction(enabled, onClick, Modifier.fillMaxWidth())
        Text(finishHelp(purchased),
            style = AlvaTheme.type.caption, color = colors.inkFaint, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = AlvaSpacing.sm))
    }
}
