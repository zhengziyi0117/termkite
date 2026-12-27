package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiDashboardDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiDashboardStoreTest {
    private val applied = mutableListOf<Pair<Long, AiDashboardDto>>()
    private val failures = mutableListOf<Pair<Long, Throwable>>()

    private fun TestScope.store(
        isConnected: (Long) -> Boolean = { true },
        fetch: suspend (Long) -> Result<AiDashboardDto>,
    ) = AiDashboardStore(
        scope = backgroundScope,
        isConnected = isConnected,
        fetch = fetch,
        onApplied = { id, dashboard -> applied.add(id to dashboard) },
        onFailure = { id, error -> failures.add(id to error) },
        nowMs = { testScheduler.currentTime },
    )

    @Test
    fun leavingTheFirstPageKeepsSharedFetchAliveAndOtherSessionsIndependent() = runTest {
        val release = CompletableDeferred<Unit>()
        val calls = mutableListOf<Long>()
        val store = store { id ->
            calls.add(id)
            if (id == 1L) release.await()
            Result.success(AiDashboardDto(version = id.toString()))
        }
        val page = launch { store.refresh(1) }
        runCurrent()
        val waiter = async { store.refresh(1) }
        val other = async { store.refresh(2) }
        runCurrent()
        page.cancelAndJoin()
        assertTrue(other.isCompleted)
        assertEquals("2", other.await().getOrThrow().version)
        release.complete(Unit)
        runCurrent()
        assertTrue(waiter.isCompleted)
        assertEquals("1", waiter.await().getOrThrow().version)
        assertEquals(listOf(1L, 2L), calls)
        assertEquals(setOf(1L, 2L), store.dashboards.value.keys)
    }

    @Test
    fun cacheExpiresAt1200msAndForceBypassesIt() = runTest {
        var calls = 0
        val store = store { Result.success(AiDashboardDto(version = (++calls).toString())) }
        assertEquals("1", store.refresh(1).getOrThrow().version)
        advanceTimeBy(1199)
        assertEquals("1", store.refresh(1).getOrThrow().version)
        advanceTimeBy(1)
        assertEquals("2", store.refresh(1).getOrThrow().version)
        assertEquals("3", store.refresh(1, force = true).getOrThrow().version)
    }

    @Test
    fun failedForcedRefreshLeavesTheListVisibleButRequiresANewRead() = runTest {
        var calls = 0
        val store = store {
            if (++calls == 2) Result.failure(IllegalStateException("offline"))
            else Result.success(AiDashboardDto(version = calls.toString()))
        }
        val previous = store.refresh(1).getOrThrow()
        assertTrue(store.refresh(1, force = true).isFailure)
        assertEquals(previous, store.dashboards.value[1])
        assertEquals("3", store.refresh(1).getOrThrow().version)
    }

    @Test
    fun latePollCannotRestoreStaleDataAfterFailedForcedRefresh() = runTest {
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val store = store {
            val version = ++calls
            if (version == 1) release.await()
            if (version == 2) Result.failure(IllegalStateException("offline"))
            else Result.success(AiDashboardDto(version = version.toString()))
        }
        val poll = async { store.refresh(1) }
        runCurrent()
        assertTrue(store.refresh(1, force = true).isFailure)
        release.complete(Unit)
        assertTrue(poll.await().isFailure)
        assertTrue(applied.isEmpty())
        assertEquals(1, failures.size)
        assertEquals("3", store.refresh(1).getOrThrow().version)
    }

    @Test
    fun forcedRefreshWinsEvenWhenEarlierFetchReturnsLast() = runTest {
        val release = CompletableDeferred<Unit>()
        val latest = AiDashboardDto(version = "new")
        var calls = 0
        val store = store {
            if (++calls == 1) {
                withContext(NonCancellable) { release.await() }
                Result.success(AiDashboardDto(version = "old"))
            } else Result.success(latest)
        }
        val earlier = async { store.refresh(1) }
        runCurrent()
        val forced = async { store.refresh(1, force = true) }
        runCurrent()
        val finishedBeforeOld = forced.isCompleted
        release.complete(Unit)
        runCurrent()
        assertTrue(finishedBeforeOld)
        assertEquals(latest, forced.await().getOrThrow())
        assertEquals(latest, earlier.await().getOrThrow())
        assertEquals(mapOf(1L to latest), store.dashboards.value)
        assertEquals(listOf(1L to latest), applied)
    }

    @Test
    fun disconnectedSessionCannotPublishOrReturnLateData() = runTest {
        var connected = true
        var calls = 0
        val store = store(isConnected = { connected }) {
            calls++
            connected = false
            Result.success(AiDashboardDto(version = "late"))
        }
        assertTrue(store.refresh(1).isFailure)
        assertTrue(store.refresh(1, force = true).isFailure)
        assertEquals(1, calls)
        assertTrue(store.dashboards.value.isEmpty())
        assertTrue(applied.isEmpty())
        assertTrue(failures.isEmpty())
    }

    @Test
    fun thrownExceptionIsReportedAndDoesNotPoisonRetry() = runTest {
        val error = IllegalStateException("offline")
        var calls = 0
        val store = store {
            if (++calls == 1) throw error
            Result.success(AiDashboardDto())
        }
        assertSame(error, store.refresh(1).exceptionOrNull())
        assertEquals(listOf(1L to error), failures)
        assertTrue(store.dashboards.value.isEmpty())
        assertTrue(store.refresh(1).isSuccess)
        assertEquals(2, calls)
    }

    @Test
    fun removalMigrationAndClearInvalidateLateResponses() = runTest {
        val cached = AiDashboardDto(version = "cached")
        val removed = CompletableDeferred<Unit>()
        val cleared = CompletableDeferred<Unit>()
        var delayed = false
        val store = store { id ->
            if (!delayed) return@store Result.success(cached)
            withContext(NonCancellable) { (if (id == 3L) cleared else removed).await() }
            Result.success(AiDashboardDto(version = "late"))
        }
        store.refresh(1).getOrThrow()
        store.refresh(2).getOrThrow()
        delayed = true
        launch { store.refresh(1, force = true) }
        launch { store.refresh(2, force = true) }
        runCurrent()
        store.remove(1)
        store.remove(2, migrateTo = 3)
        removed.complete(Unit)
        runCurrent()
        assertEquals(mapOf(3L to cached), store.dashboards.value)

        launch { store.refresh(3, force = true) }
        runCurrent()
        store.clear()
        cleared.complete(Unit)
        runCurrent()
        assertTrue(store.dashboards.value.isEmpty())
        assertTrue(applied.none { it.second.version == "late" })
    }
}
