package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class HostListOrderTest {
    private val original = listOf(
        HostProfile(id = "a", name = "Alpha", lastConnectedAt = 10),
        HostProfile(id = "b", name = "Bravo", lastConnectedAt = 20),
        HostProfile(id = "c", name = "Charlie", lastConnectedAt = 20),
    )
    private fun List<HostProfile>.ids() = map { it.id }

    @Test fun defaultIsRecentStableOnTiesAndResetRestoresIt() {
        assertEquals(listOf("b", "c", "a"), HostListOrder.sorted(original, null).ids())
        val draft = HostListOrder.move(HostListOrder.sorted(original, null).ids(), "a", -1)
        assertEquals(listOf("b", "a", "c"), HostListOrder.sorted(original, draft).ids())
        assertEquals(listOf("b", "c", "a"), HostListOrder.sorted(original, null).ids())
    }

    @Test fun movingUsesStableIdAndIsBounded() {
        val ids = listOf("a", "b", "c")
        assertEquals(listOf("a", "c", "b"), HostListOrder.move(ids, "b", 1))
        assertEquals(listOf("a", "c", "b"), HostListOrder.move(ids, "c", -1))
        for ((id, delta) in listOf("a" to -1, "c" to 1, "missing" to 1, "b" to 0, "b" to 2)) {
            assertSame(ids, HostListOrder.move(ids, id, delta))
        }
        assertEquals(listOf("a", "b", "c"), ids)
    }

    @Test fun changedInventoryUsesLatestModelAndAppendsNewOrClonedHostsOnce() {
        val updated = original.first().copy(name = "Renamed", host = "new.example", password = "changed")
        val clone = updated.copy(id = "clone")
        // Host saves prepend new IDs; a deleted b and a stale duplicate a may still be in an older draft.
        val inventory = listOf(clone, HostProfile(id = "other"), updated, original.last())
        val sorted = HostListOrder.sorted(inventory, listOf("c", "b", "a", "a"))
        assertEquals(listOf("c", "a", "other", "clone"), sorted.ids())
        assertSame(updated, sorted[1])
    }

    @Test fun visibilityAndOnlineMembershipDoNotChangeRank() {
        val order = listOf("c", "a", "b")
        val sorted = HostListOrder.sorted(original, order)
        assertEquals(listOf("c", "a"), sorted.filter { it.id != "b" }.ids())
        for (online in listOf(setOf("a", "c"), setOf("a", "b"))) {
            val groups = sorted.partition { it.id in online }
            assertEquals(order.filter { it in online }, groups.first.ids())
            assertEquals(order.filterNot { it in online }, groups.second.ids())
        }
        assertEquals(order, HostListOrder.sorted(original.map { it.copy(lastConnectedAt = 100) }, order).ids())
    }
}
