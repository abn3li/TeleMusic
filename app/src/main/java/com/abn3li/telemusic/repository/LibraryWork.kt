package com.abn3li.telemusic.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

/** What stops work that was adding to the library when it's reset. */
class LibraryResetException : CancellationException("The library was reset")

/**
 * Long work that adds songs or playlists to the library: a sync, an import, a download, a
 * restore. A reset stops all of it first and lets none start until it's done, so nothing puts
 * songs back into the library it's emptying.
 */
object LibraryWork {
    private val lock = Any()
    private val jobs = HashSet<Job>()
    private var closed = false

    /** Counts the calling coroutine as such work until it ends; throws while a reset runs. */
    suspend fun enter() {
        val job = coroutineContext[Job] ?: return
        synchronized(lock) {
            if (closed) throw LibraryResetException()
            jobs += job
        }
        job.invokeOnCompletion { synchronized(lock) { jobs -= job } }
    }

    /** Runs [block] as such work, on its own: a reset stops it, not everything its caller does. */
    suspend fun <T> run(block: suspend () -> T): T = coroutineScope {
        enter()
        block()
    }

    /** Stops what's running and keeps new work out until [open]. Work inside a call that can't be
     * interrupted ends as soon as that call returns, before it writes anything, so the wait is short. */
    suspend fun close() {
        val running = synchronized(lock) { closed = true; jobs.toList() }
        running.forEach { it.cancel(LibraryResetException()) }
        withTimeoutOrNull(STOP_WAIT_MS) { running.joinAll() }
    }

    fun open() = synchronized(lock) { closed = false }

    private const val STOP_WAIT_MS = 10_000L
}
