package io.github.mag1c3r.ymuc.client.player

import io.github.mag1c3r.ymuc.client.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/** The beats of the tracks played lately, worked out once per track (on the main thread's side, decoded off it). */
object Beats {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val cache = object : LinkedHashMap<String, Pulse>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pulse>?) = size > 6
    }
    private val running = HashMap<String, Deferred<Pulse?>>()

    /** Call on the main thread. */
    suspend fun of(app: App, id: String): Pulse? {
        cache[id]?.let { return it }
        val job = running.getOrPut(id) { scope.async(Dispatchers.Default) { Analyzer.pulse(app, id) } }
        val p = job.await()
        running.remove(id)
        if (p != null) cache[id] = p
        return p
    }
}
