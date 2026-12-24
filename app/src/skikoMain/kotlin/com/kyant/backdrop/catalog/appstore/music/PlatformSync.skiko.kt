package com.kyant.backdrop.catalog.appstore.music

// Skiko/JS/Wasm targets are single-threaded; the lock is a no-op there.
internal actual fun <T> platformSynchronized(lock: Any, block: () -> T): T = block()