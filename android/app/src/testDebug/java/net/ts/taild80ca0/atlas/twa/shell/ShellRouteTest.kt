package net.ts.taild80ca0.atlas.twa.shell

import net.ts.taild80ca0.atlas.twa.access.ServerEndpoint
import org.junit.Assert.assertEquals
import org.junit.Test

class ShellRouteTest {
    private val house = ServerEndpoint.parse("https://casa.example")

    private fun assertRoute(expected: ShellRoute, vararg locations: String) =
        locations.forEach { assertEquals(it, expected, ShellRoute.of(it, house)) }

    @Test fun thePagesOfTheHouseOpenInTheWebView() = assertRoute(ShellRoute.PAGE,
        "https://casa.example", "https://casa.example/", "https://casa.example/compras?mes=2026-12",
        "https://CASA.example/", "https://casa.example/entrar/outra")

    @Test fun theLoginPageSaysWhetherTheSessionWasEndedOnPurpose() {
        assertRoute(ShellRoute.LOGIN, "https://casa.example/entrar", "https://casa.example/entrar?signed_out=10")
        assertRoute(ShellRoute.SIGNED_OUT, "https://casa.example/entrar?signed_out=1")
    }

    @Test fun thePdfIsDownloadedByTheApp() = assertRoute(ShellRoute.LIST_PDF, "https://casa.example/lista.pdf")

    @Test fun anotherAddressNeverCountsAsTheHouse() = assertRoute(ShellRoute.OUTSIDE,
        "https://outra.example/entrar", "http://casa.example/lista.pdf", "https://casa.example:8443/entrar",
        "https://casa.example@outra.example/entrar", "https://casa.example.outra.example/", "mailto:a@b.example",
        "about:blank", "não é um endereço", "")
}
