package com.example.zxtapeplayer

import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

class ZxRequest(private val timeoutSeconds: Long = 120) : AutoCloseable {
    companion object {
        private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "ZX deadline").apply { isDaemon = true } }
        private val disconnects = Executors.newCachedThreadPool { r -> Thread(r, "ZX disconnect").apply { isDaemon = true } }
    }
    @Volatile private var reason: String? = null
    private var connection: HttpsURLConnection? = null
    private val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
    private val task = timer.schedule({ abort("Request timed out") }, timeoutSeconds, TimeUnit.SECONDS)
    @Synchronized fun attach(value: HttpsURLConnection) { check(); connection = value }
    @Synchronized fun detach() { connection = null }
    fun check() {
        reason?.let { throw IOException(it) }
        if (System.nanoTime() - deadline >= 0) throw IOException("Request timed out")
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
    }
    @Synchronized private fun abort(message: String) {
        if (reason == null) reason = message
        connection?.let { active -> disconnects.execute { runCatching { active.disconnect() } } }
    }
    fun cancel() { abort("Request cancelled"); task.cancel(false) }
    override fun close() { task.cancel(false) }
}
