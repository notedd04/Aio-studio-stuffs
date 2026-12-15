package com.example

import java.util.concurrent.atomic.AtomicBoolean

object AppLifecycleTracker {
    private val backgrounded = AtomicBoolean(false)

    val isBackgrounded: Boolean
        get() = backgrounded.get()

    fun setBackgrounded(value: Boolean) {
        backgrounded.set(value)
    }
}
