package net.ts.taild80ca0.atlas.twa.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BuyAgainCadenceTest {
    @Test fun readsTheMedianDaysTheServerComputed() {
        assertEquals("costuma acabar a cada ~12 dias", buyAgainCadence(12))
        assertEquals("costuma acabar a cada ~2 dias", buyAgainCadence(2))
    }

    @Test fun oneDayIsEveryDay() {
        assertEquals("costuma acabar todo dia", buyAgainCadence(1))
    }

    @Test fun eachNotNowNamesTheSuggestionItIsAbout() {
        // The same two words repeat under every due chip, so a screen reader needs the item (the PWA's aria-label).
        assertEquals("Agora não: Arroz", buyAgainDismissLabel("Arroz"))
        assertEquals("Agora não: Leite em pó", buyAgainDismissLabel("Leite em pó"))
    }
}
