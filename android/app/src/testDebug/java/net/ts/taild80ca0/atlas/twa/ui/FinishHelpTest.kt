package net.ts.taild80ca0.atlas.twa.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FinishHelpTest {
    @Test fun theHelpSaysWhereTheBoughtItemsGo() {
        assertEquals("Guarda 1 item no histórico para sugerir depois; pendentes continuam na lista.", finishHelp(1))
        assertEquals("Guarda 2 itens no histórico para sugerir depois; pendentes continuam na lista.", finishHelp(2))
    }
}
