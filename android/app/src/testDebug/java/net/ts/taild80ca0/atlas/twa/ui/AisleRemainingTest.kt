package net.ts.taild80ca0.atlas.twa.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AisleRemainingTest {
    @Test fun saysWhatIsLeftInThePwaWords() {
        assertEquals("tudo pego", remaining(0))
        assertEquals("1 restante", remaining(1))
        assertEquals("2 restantes", remaining(2))
    }
}
