package net.ts.taild80ca0.atlas.twa.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HabitualPanelLabelTest {
    @Test fun theButtonSaysHowManyAreMarked() {
        assertEquals("Adicionar selecionados", addSelectedLabel(0))
        assertEquals("Adicionar 1 selecionado", addSelectedLabel(1))
        assertEquals("Adicionar 3 selecionados", addSelectedLabel(3))
    }
}
