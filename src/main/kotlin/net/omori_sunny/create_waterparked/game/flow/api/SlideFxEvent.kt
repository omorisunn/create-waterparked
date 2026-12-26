package net.omori_sunny.create_waterparked.game.flow.api

import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3

/** Deduplicate per (space, sourceId, kind, sequence). Positions and velocities are world-space. */
data class SlideFxSource(
    val space: FlowSpaceKey, val sourceId: Long, val sequence: Long, val serverTick: Long,
    val origin: Vec3, val velocity: Vec3, val fluid: SlideFluidSpec, val strength: Double,
    val normal: Vec3? = null, val tangent: Vec3? = null
) {
    init {
        require(origin.finite() && velocity.finite() && strength.isFinite() && strength >= 0.0)
        require(normal?.finite() != false && tangent?.finite() != false)
    }
}

enum class SplashKind { ENTRY, BEND, WAKE, INJECT, EXTRACT, EJECT, JET, POOL_IMPACT, TRANSFER }

sealed interface SlideFxEvent {
    val source: SlideFxSource
    data class Splash(override val source: SlideFxSource, val kind: SplashKind) : SlideFxEvent
    data class Sound(override val source: SlideFxSource, val sound: ResourceLocation, val pitch: Float = 1f) : SlideFxEvent {
        init { require(pitch.isFinite() && pitch > 0f) }
    }
}

fun interface SlideFxSink { fun offer(event: SlideFxEvent) }

/** No queue or replay here. Ponder uses a private sink driven by the scene clock, never either world bus. */
sealed class SlideFxEvents : SlideFxSink {
    private val slot = ServiceSlot<SlideFxSink>()
    fun register(sink: SlideFxSink): AutoCloseable {
        require(sink !is SlideFxEvents)
        return slot.register(sink)
    }
    final override fun offer(event: SlideFxEvent) {
        if (event.source.space is FlowSpaceKey.World) slot.current?.offer(event)
    }
}

object ServerFxEvents : SlideFxEvents()
object ClientFxEvents : SlideFxEvents()
