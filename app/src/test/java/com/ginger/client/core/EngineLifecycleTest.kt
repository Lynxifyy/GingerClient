package com.ginger.client.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * The engine used to destroy its native handle after a two second join even when
 * the tick thread was still inside `nativeTick`. These tests drive the real
 * [Engine] against a fake native side that fails loudly if any call arrives for a
 * handle that was already destroyed.
 */
class EngineLifecycleTest {

    private class FakeNative : NativeEngine {
        override val available = true
        private val next = AtomicLong(1)
        private val alive = Collections.synchronizedSet(mutableSetOf<Long>())
        val creates = AtomicInteger()
        val destroys = AtomicInteger()
        val ticks = AtomicInteger()
        val violations = Collections.synchronizedList(mutableListOf<String>())
        @Volatile var tickGate: java.util.concurrent.CountDownLatch? = null

        private fun check(op: String, handle: Long) {
            if (!alive.contains(handle)) violations += "$op on dead handle $handle"
        }

        override fun create(): Long = next.getAndIncrement().also {
            alive += it
            creates.incrementAndGet()
        }

        override fun destroy(handle: Long) {
            check("destroy", handle)
            alive -= handle
            destroys.incrementAndGet()
        }

        override fun tick(handle: Long, dt: Double) {
            // A real native tick ignores Thread.interrupt, so the gate does too.
            val gate = tickGate
            if (gate != null) {
                while (true) {
                    try {
                        gate.await()
                        break
                    } catch (_: InterruptedException) {
                    }
                }
            }
            check("tick", handle)
            ticks.incrementAndGet()
        }

        override fun reportFrame(handle: Long, frameMs: Double, thermal: Int) = check("reportFrame", handle)
        override fun runScript(handle: Long, name: String, source: String) = check("runScript", handle)
        override fun loadModule(handle: Long, manifest: String, source: String) = check("loadModule", handle)
        override fun setModule(handle: Long, id: String, enabled: Boolean) = check("setModule", handle)
        override fun unloadModule(handle: Long, id: String) = check("unloadModule", handle)
        override fun reload(handle: Long) = check("reload", handle)
        override fun setTargetFps(handle: Long, fps: Int) = check("setTargetFps", handle)
        override fun setSetting(handle: Long, key: String, value: Double) = check("setSetting", handle)
        override fun inject(handle: Long, path: String) = check("inject", handle)
        override fun stats(handle: Long): NativeBridge.Stats {
            check("stats", handle)
            return NativeBridge.Stats()
        }
        override fun frames(handle: Long): FloatArray {
            check("frames", handle)
            return FloatArray(0)
        }
        override fun log(handle: Long): String {
            check("log", handle)
            return ""
        }
        override fun modules(handle: Long): String {
            check("modules", handle)
            return "[]"
        }
        override fun buildInfo(): String = "fake"
    }

    private fun awaitTicks(fake: FakeNative, atLeast: Int = 1) {
        val deadline = System.currentTimeMillis() + 2_000
        while (fake.ticks.get() < atLeast && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertTrue("tick thread never ran", fake.ticks.get() >= atLeast)
    }

    @Test
    fun startIsIdempotentAndStopDestroysOnce() {
        val fake = FakeNative()
        val engine = Engine(fake)
        engine.start()
        engine.start()
        awaitTicks(fake)
        assertEquals(1, fake.creates.get())

        engine.stop()
        engine.stop()
        assertEquals(1, fake.destroys.get())
        assertTrue("handle outlived stop", fake.violations.isEmpty())

        val ticksAfterStop = fake.ticks.get()
        Thread.sleep(60)
        assertEquals("tick ran after stop", ticksAfterStop, fake.ticks.get())
    }

    @Test
    fun aStuckTickKeepsItsHandleUntilItReturns() {
        val fake = FakeNative()
        val gate = java.util.concurrent.CountDownLatch(1)
        fake.tickGate = gate
        val engine = Engine(fake)
        engine.start()
        val deadline = System.currentTimeMillis() + 2_000
        while (fake.ticks.get() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(5)

        engine.stop()
        assertEquals("handle freed while a tick was inside native", 0, fake.destroys.get())
        assertTrue(fake.violations.isEmpty())

        gate.countDown()
        val freed = System.currentTimeMillis() + 2_000
        while (fake.destroys.get() == 0 && System.currentTimeMillis() < freed) Thread.sleep(5)
        assertEquals("handle never freed after the tick returned", 1, fake.destroys.get())
        assertEquals(emptyList<String>(), fake.violations)
    }

    @Test
    fun aStuckTickAlsoBlocksRestartUntilItReturns() {
        val fake = FakeNative()
        val gate = java.util.concurrent.CountDownLatch(1)
        fake.tickGate = gate
        val engine = Engine(fake)
        engine.start()
        val deadline = System.currentTimeMillis() + 2_000
        while (fake.ticks.get() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(5)

        engine.stop()
        engine.start()
        assertEquals("a second handle was created while the first was still in native", 1, fake.creates.get())

        gate.countDown()
        val freed = System.currentTimeMillis() + 2_000
        while (fake.destroys.get() == 0 && System.currentTimeMillis() < freed) Thread.sleep(5)
        assertEquals(1, fake.destroys.get())

        engine.start()
        awaitTicks(fake, fake.ticks.get() + 1)
        assertEquals(2, fake.creates.get())
        engine.stop()
        assertEquals(2, fake.destroys.get())
        assertTrue(fake.violations.isEmpty())
    }

    @Test
    fun commandsAreNoOpsWithoutAHandle() {
        val fake = FakeNative()
        val engine = Engine(fake)
        engine.setModule("shadow_kill", true)
        engine.runScript("a", "return 1")
        engine.setTargetFps(120)
        assertEquals("[]", engine.modulesJson())
        assertTrue(fake.violations.isEmpty())
    }

    @Test
    fun startStopCyclesNeverTouchAFreedHandle() {
        val fake = FakeNative()
        val engine = Engine(fake)
        repeat(6) {
            engine.start()
            awaitTicks(fake, fake.ticks.get() + 1)
            engine.stop()
        }
        assertEquals(6, fake.creates.get())
        assertEquals(6, fake.destroys.get())
        assertEquals(emptyList<String>(), fake.violations)
    }

    @Test
    fun commandsRacingWithStopNeverTouchAFreedHandle() {
        val fake = FakeNative()
        val engine = Engine(fake)
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val hammer = Thread {
            while (running.get()) {
                engine.setModule("fps_booster", true)
                engine.setSetting("quality_tier", 3.0)
                engine.modulesJson()
            }
        }
        hammer.start()
        repeat(25) {
            engine.start()
            awaitTicks(fake, fake.ticks.get() + 1)
            engine.stop()
        }
        running.set(false)
        hammer.join(2_000)
        assertEquals(25, fake.creates.get())
        assertEquals(25, fake.destroys.get())
        assertEquals(emptyList<String>(), fake.violations)
    }
}
