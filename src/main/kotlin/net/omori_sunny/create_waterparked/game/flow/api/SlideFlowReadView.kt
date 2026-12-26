package net.omori_sunny.create_waterparked.game.flow.api

import net.minecraft.world.phys.Vec3
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/** A registration owns precisely one installation. Closing an old handle cannot clear a replacement. */
internal class ServiceSlot<T : Any> {
    private class Binding<T>(val service: T)
    private val binding = AtomicReference<Binding<T>?>()
    val current get() = binding.get()?.service

    fun register(service: T): AutoCloseable {
        val installed = Binding(service)
        binding.set(installed)
        return AutoCloseable { binding.compareAndSet(installed, null) }
    }
}

/** Mean surface in local coordinates, without cosmetic waves. Normal points into the cavity. */
data class SurfaceSample(
    val surface: Vec3, val bottom: Vec3, val normal: Vec3, val leftEdge: Vec3, val rightEdge: Vec3,
    val tangent: Vec3, val signedV: Double, val fluid: SlideFluidSpec, val runId: Long
) {
    init {
        require(surface.finite() && bottom.finite() && normal.finite() && leftEdge.finite() && rightEdge.finite())
        require(tangent.finite() && signedV.isFinite())
    }
}

fun interface SlideFlowReadView {
    fun field(edge: SlideEdgeKey): SlideSurfaceField?
    fun sample(edge: SlideEdgeKey, s: Double): WetSpan? = field(edge)?.sample(s)

    /** Resolve ONLY this revision, or return null if geometry is missing, dry or clipped. */
    fun surface(field: SlideSurfaceField, s: Double, lateral01: Double): SurfaceSample? = null
}

/** E installs the authoritative provider, F the replicated provider. Consumers never select by physical dist. */
sealed class FlowViews : SlideFlowReadView {
    private val world = ServiceSlot<SlideFlowReadView>()

    fun register(view: SlideFlowReadView): AutoCloseable {
        require(view !is FlowViews)
        return world.register(view)
    }

    protected open fun scene(key: FlowSpaceKey.Ponder): SlideFlowReadView? = null
    private fun view(space: FlowSpaceKey) = when (space) {
        is FlowSpaceKey.Ponder -> scene(space)
        is FlowSpaceKey.World -> world.current
    }

    final override fun field(edge: SlideEdgeKey) = view(edge.space)?.field(edge)?.takeIf { it.edge == edge }

    final override fun surface(field: SlideSurfaceField, s: Double, lateral01: Double): SurfaceSample? {
        if (lateral01 !in 0.0..1.0) return null
        val span = field.sample(s) ?: return null
        val provider = view(field.edge.space) ?: return null
        if (provider.field(field.edge) !== field) return null
        return provider.surface(field, s, lateral01)?.takeIf { it.runId == span.runId && it.fluid.key == span.fluidKey }
    }
}

object ServerFlowViews : FlowViews()

object ClientFlowViews : FlowViews() {
    private val scenes = ConcurrentHashMap<FlowSpaceKey.Ponder, SlideFlowReadView>()
    override fun scene(key: FlowSpaceKey.Ponder) = scenes[key]

    /** A replay owns its own handle. No fallback to the connected world and no global clear. */
    fun registerScene(key: FlowSpaceKey.Ponder, view: SlideFlowReadView): AutoCloseable {
        require(view !is FlowViews)
        val binding = object : SlideFlowReadView by view {}
        check(scenes.putIfAbsent(key, binding) == null) { "Scene already registered: $key" }
        return AutoCloseable { scenes.remove(key, binding) }
    }
}
