package app.joshlabs.phonexfer

import app.joshlabs.phonexfer.net.Endpoint
import app.joshlabs.phonexfer.net.pickEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickEndpointTest {
    @Test
    fun picksTheOneThatAnswersOurToken() {
        val ours = Endpoint("192.168.1.9", 17412)
        val candidates = listOf(Endpoint("192.168.1.5", 17412), ours)
        val picked = pickEndpoint(candidates) { it == ours }
        assertEquals(ours, picked)
    }

    @Test
    fun nullWhenNobodyAnswers() {
        val candidates = listOf(Endpoint("192.168.1.5", 17412))
        assertNull(pickEndpoint(candidates) { false })
    }

    @Test
    fun probesEachAddressOnlyOnce() {
        val duplicated = listOf(
            Endpoint("192.168.1.5", 17412),
            Endpoint("192.168.1.5", 17412),
        )
        var probes = 0
        pickEndpoint(duplicated) { probes++; false }
        assertEquals(1, probes)
    }
}
