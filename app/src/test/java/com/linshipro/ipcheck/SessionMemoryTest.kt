package com.linshipro.ipcheck

import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionMemoryTest {
    @Test fun valuesReuseMatchingInputsAndSeparateNamedSlots() = runTest {
        val bucket = SessionBucket(StandardTestDispatcher(testScheduler))
        try {
            val original = bucket.value("profile", listOf("192.0.2.1")) { Any() }
            assertSame(original, bucket.value("profile", listOf("192.0.2.1")) { Any() })
            assertNotSame(original, bucket.value("sources", listOf("192.0.2.1")) { Any() })
            assertNotSame(original, bucket.value("profile", listOf("192.0.2.2")) { Any() })
        } finally { bucket.close() }
    }

    @Test fun leavingAndReturningDoesNotRepeatAnAutomaticCheck() = runTest {
        val bucket = SessionBucket(StandardTestDispatcher(testScheduler))
        try {
            val response = CompletableDeferred<Unit>()
            var started = 0
            var finished = 0
            val fetch = bucket.task("fetch", emptyList()) {
                started++
                response.await()
                finished++
            }
            val firstPage = launch { fetch.await() }
            runCurrent()
            firstPage.cancelAndJoin()
            assertTrue(fetch.isActive)
            assertSame(fetch, bucket.task("fetch", emptyList()) { started++ })
            response.complete(Unit)
            fetch.await()
            assertSame(fetch, bucket.task("fetch", emptyList()) { started++ })
            assertEquals(1, started)
            assertEquals(1, finished)
        } finally { bucket.close() }
    }

    @Test fun refreshCancelsOldChecksAndReplacesTheirResults() = runTest {
        val parent = SessionBucket(StandardTestDispatcher(testScheduler))
        try {
            val previous = parent.child("home", listOf(0))
            previous.value("results", emptyList()) { mutableListOf("old") }
            var cancelled = false
            val fetch = previous.task("fetch", emptyList()) {
                try { awaitCancellation() } finally { cancelled = true }
            }
            runCurrent()
            val refreshed = parent.child("home", listOf(1))
            runCurrent()
            assertTrue(fetch.isCancelled)
            assertTrue(cancelled)
            assertNotSame(previous, refreshed)
            assertSame(refreshed, parent.child("home", listOf(1)))
            assertTrue(refreshed.value("results", emptyList()) { mutableListOf<String>() }.isEmpty())
            var runs = 0
            refreshed.task("fetch", emptyList()) { runs++ }.await()
            assertEquals(1, runs)
        } finally { parent.close() }
    }

    @Test fun changingTaskInputsCancelsOnlyThatTask() = runTest {
        val bucket = SessionBucket(StandardTestDispatcher(testScheduler))
        try {
            val previous = bucket.task("fetch", listOf(0)) { awaitCancellation() }
            val sibling = bucket.task("other", emptyList()) { awaitCancellation() }
            runCurrent()
            val refreshed = bucket.task("fetch", listOf(1)) { }
            refreshed.await()
            assertTrue(previous.isCancelled)
            assertTrue(sibling.isActive)
            assertSame(refreshed, bucket.task("fetch", listOf(1)) { error("Repeated check") })
        } finally { bucket.close() }
    }

    @Test fun aStoppedCheckStaysStoppedUntilRetested() = runTest {
        val bucket = SessionBucket(StandardTestDispatcher(testScheduler))
        try {
            val check = bucket.task("measure", emptyList()) { awaitCancellation() }
            runCurrent()
            bucket.cancelTask("measure")
            runCurrent()
            assertTrue(check.isCancelled)
            assertSame(check, bucket.task("measure", emptyList()) { error("Restarted on return") })
            val retest = bucket.task("measure", listOf(1)) { }
            retest.await()
            assertFalse(retest.isCancelled)
        } finally { bucket.close() }
    }

    @Test fun closingAPageCancelsNestedChecks() = runTest {
        val page = SessionBucket(StandardTestDispatcher(testScheduler))
        val fetch = page.task("fetch", emptyList()) { awaitCancellation() }
        val sample = page.child("sites", emptyList()).task("sample", emptyList()) { awaitCancellation() }
        runCurrent()
        page.close()
        runCurrent()
        assertTrue(fetch.isCancelled)
        assertTrue(sample.isCancelled)
    }

    @Test fun aFailedCheckDoesNotCancelOtherChecks() = runTest {
        val bucket = SessionBucket(StandardTestDispatcher(testScheduler))
        try {
            val failed = bucket.task("failed", emptyList()) { error("Offline") }
            val sibling = bucket.task("other", emptyList()) { delay(10) }
            runCurrent()
            assertTrue(failed.isCompleted)
            assertTrue(failed.isCancelled) // Deferred reports exceptional completion as cancelled.
            assertTrue(sibling.isActive)
            sibling.await()
            assertFalse(sibling.isCancelled)
        } finally { bucket.close() }
    }

    @Test fun pageLimitKeepsTheOverviewAndMostRecentDetails() {
        val store = ViewModelStore()
        val memory = SessionMemory()
        store.put("session", memory)
        try {
            val overview = memory.page(HOME_ROUTE)
            val oldest = memory.page("IP/192.0.2.1")
            var routes = retainedPageRoutes(emptyList(), "IP/192.0.2.1")
            for (i in 2..40) {
                val route = "IP/192.0.2.$i"
                memory.page(route)
                routes = retainedPageRoutes(routes, route)
            }
            assertEquals(SESSION_PAGE_LIMIT, routes.size)
            assertTrue(HOME_ROUTE in routes)
            assertEquals("IP/192.0.2.40", routes.last())
            assertSame(overview, memory.page(HOME_ROUTE))
            assertNotSame(oldest, memory.page("IP/192.0.2.1"))
            assertSame(overview, memory.page(HOME_ROUTE))
        } finally { store.clear() }
    }
}
