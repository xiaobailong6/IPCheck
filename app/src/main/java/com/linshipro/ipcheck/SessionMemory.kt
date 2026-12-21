package com.linshipro.ipcheck

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.*

internal const val SESSION_PAGE_LIMIT = 20
internal const val HOME_ROUTE = "HOME/"

/** Keep the overview available even after browsing many distinct IP/detail routes. */
internal fun retainedPageRoutes(previous: List<String>, route: String): List<String> =
    listOf(HOME_ROUTE) + (previous.filterNot { it == HOME_ROUTE || it == route } +
        listOf(route).filterNot { it == HOME_ROUTE }).takeLast(SESSION_PAGE_LIMIT - 1)

/** Main-thread session storage. Never serializes network results or coroutine jobs to a Bundle. */
class SessionMemory : ViewModel() {
    private val pages = LinkedHashMap<String, SessionBucket>(24, .75f, true)
    val device = SessionBucket()

    fun page(route: String): SessionBucket = pages.getOrPut(route) { SessionBucket() }.also {
        while (pages.size > SESSION_PAGE_LIMIT) {
            val oldest = pages.keys.first { it != HOME_ROUTE }
            pages.remove(oldest)?.close()
        }
    }

    override fun onCleared() { pages.values.forEach { it.close() }; pages.clear(); device.close() }
}

/** Named slots prevent collisions between endpoints, loops and different result types. */
class SessionBucket(private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate) {
    private data class Slot(val inputs: List<Any?>, val value: Any)
    private val values = mutableMapOf<String, Slot>()
    private val children = mutableMapOf<String, Slot>()
    private val tasks = mutableMapOf<String, Slot>()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> value(name: String, inputs: List<Any?>, create: () -> T): T {
        val old = values[name]
        if (old != null && old.inputs == inputs) return old.value as T
        return create().also { values[name] = Slot(inputs, it) }
    }

    fun child(name: String, inputs: List<Any?>): SessionBucket {
        val old = children[name]
        if (old != null && old.inputs == inputs) return old.value as SessionBucket
        (old?.value as? SessionBucket)?.close()
        return SessionBucket(dispatcher).also { children[name] = Slot(inputs, it) }
    }

    @Suppress("UNCHECKED_CAST")
    fun task(name: String, inputs: List<Any?>, start: CoroutineStart = CoroutineStart.DEFAULT,
        block: suspend CoroutineScope.() -> Unit): Deferred<Unit> {
        val old = tasks[name]
        if (old != null && old.inputs == inputs) return old.value as Deferred<Unit>
        (old?.value as? Deferred<*>)?.cancel()
        return scope.async(start = start, block = block).also { tasks[name] = Slot(inputs, it) }
    }

    fun close() {
        scope.cancel()
        children.values.forEach { (it.value as SessionBucket).close() }
        children.clear(); tasks.clear(); values.clear()
    }

    fun cancelTask(name: String) { (tasks[name]?.value as? Deferred<*>)?.cancel() }
}

val Session = staticCompositionLocalOf<SessionBucket> { error("Missing page session") }
val DeviceSession = staticCompositionLocalOf<SessionBucket> { error("Missing device session") }

@Composable fun <T : Any> rememberSession(name: String, vararg inputs: Any?, create: () -> T): T {
    val bucket = Session.current
    return remember(bucket, name, *inputs) { bucket.value(name, inputs.toList(), create) }
}

@Composable fun SessionGroup(name: String, vararg inputs: Any?, content: @Composable () -> Unit) {
    val parent = Session.current
    val child = remember(parent, name, *inputs) { parent.child(name, inputs.toList()) }
    CompositionLocalProvider(Session provides child) { content() }
}

/** Leaving a page cancels only the awaiter; a previously started automatic check finishes once. */
@Composable fun SessionEffect(name: String, vararg inputs: Any?, block: suspend CoroutineScope.() -> Unit) {
    val bucket = Session.current
    LaunchedEffect(bucket, name, *inputs) { bucket.task(name, inputs.toList(), block = block).await() }
}
