package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.*
import org.junit.Test

class JumpRouteTest {
    val jump = HostProfile(id="j",host="jump.example", username="u")
    val dest = HostProfile(id="d",host="internal.example",jumpHostId="j")
    val open = ActiveSession(sessionId=9,hostId="j",label="Jump",address=jump.addressLine,
        verifiedFingerprint="fixture-fingerprint",hostKeyScope="jump.example:22")
    @Test fun verifiedHopOwnsSeparateTrustScope() {
        val via=resolveJumpRoute(dest,listOf(jump,dest),listOf(open)).getOrThrow()
        assertEquals(9L,via.binding!!.sessionId)
        assertNotEquals("internal.example:22",via.trustScope)
        assertEquals("internal.example:22",resolveJumpRoute(dest.copy(jumpHostId=null),listOf(),listOf()).getOrThrow().trustScope)
    }
    @Test fun unavailableStaleAndCyclicRoutesCannotBecomeDirect() {
        for ((list,live) in listOf(listOf(jump,dest) to emptyList(),listOf(jump,dest) to listOf(open.copy(connected=false)),
            listOf(jump.copy(username="edited"),dest) to listOf(open),
            listOf(jump,dest) to listOf(open.copy(hostKeyScope="unrelated")), listOf(jump.copy(jumpHostId="d"),dest) to listOf(open))) {
            assertTrue(resolveJumpRoute(dest,list,live).isFailure)
        }
    }
}
