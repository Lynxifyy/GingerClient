package com.ginger.client.core

/** What the module host sees from inside its own process, as JSON. */
object HostStatus {
    fun json(): String =
        if (!NativeBridge.available) {
            """{"error":"native layer not built"}"""
        } else {
            runCatching { NativeBridge.nativeHostStatus() }
                .getOrElse { """{"error":"${it.message}"}""" }
        }
}
