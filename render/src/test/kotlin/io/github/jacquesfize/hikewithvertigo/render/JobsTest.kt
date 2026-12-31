package io.github.jacquesfize.hikewithvertigo.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest

/** Ported from web/src/three/jobs.test.ts. */
class JobsTest {
    @Test fun `lets only the newest job of a slot finish, with one loading period and no error`() = runTest {
        val loading = mutableListOf<Boolean>()
        val done = mutableListOf<Int>()
        var errors = 0
        val jobs = Jobs(this) { loading += it }
        for (n in 1..3) jobs.run("terrain", { errors++ }) { delay(1); done += n }
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(3), done)
        assertEquals(listOf(true, false), loading)
        assertEquals(0, errors)
    }

    @Test fun `reports a real failure once and always ends loading`() = runTest {
        val loading = mutableListOf<Boolean>()
        var errors = 0
        Jobs(this) { loading += it }.run("tiles", { errors++ }) { error("offline") }
        testScheduler.advanceUntilIdle()
        assertEquals(1, errors)
        assertEquals(listOf(true, false), loading)
    }

    @Test fun `running out of memory is a failure, not a crash`() = runTest {
        var errors = 0
        Jobs(this) {}.run("detail", { errors++ }) { throw OutOfMemoryError() }
        testScheduler.advanceUntilIdle()
        assertEquals(1, errors)
    }

    @Test fun `ends loading when everything is cancelled`() = runTest {
        val loading = mutableListOf<Boolean>()
        val jobs = Jobs(this) { loading += it }
        jobs.run("terrain") { delay(1000) }
        jobs.cancelAll()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(true, false), loading)
    }
}
