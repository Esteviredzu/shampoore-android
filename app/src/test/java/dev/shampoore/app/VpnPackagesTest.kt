package dev.shampoore.app

import dev.shampoore.app.vpn.disallowedPackages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SELF = "dev.shampoore.app"

class VpnPackagesTest {

    @Test
    fun theAppItselfIsAlwaysDisallowedFirst() {
        val disallowed = disallowedPackages(SELF, bypass = emptySet(), blocked = emptySet())

        assertEquals(listOf(SELF), disallowed)
    }

    @Test
    fun bypassPackagesAreAddedButBlockedOnesStayInTheTunnel() {
        val disallowed = disallowedPackages(
            SELF,
            bypass = setOf("com.example.bank", "com.example.shop"),
            blocked = setOf("com.example.shop", "com.example.ads")
        )

        assertEquals(listOf(SELF, "com.example.bank"), disallowed)
        assertFalse("blocked apps must stay in the tunnel", disallowed.contains("com.example.shop"))
        assertFalse(disallowed.contains("com.example.ads"))
    }

    @Test
    fun theAppIsNeverDroppedEvenWhenListedAsBlockedOrBypassed() {
        val disallowed = disallowedPackages(
            SELF,
            bypass = setOf(SELF),
            blocked = setOf(SELF)
        )

        assertEquals(listOf(SELF), disallowed)
        assertTrue("our own uid must stay outside tun0", disallowed.first() == SELF)
    }
}
