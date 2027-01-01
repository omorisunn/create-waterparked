package net.omori_sunny.create_waterparked.client

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.Pose3d
import dev.ryanhcode.sable.companion.math.Pose3dc
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.minecraft.client.Minecraft
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.network.ReplayCarrier
import org.joml.Vector3d
import kotlin.math.abs

/** Sable buffers incoming snapshots for live network play. Its variable delay
 * moves the rail sideways under a recorded eye. Supply a private rendering
 * pose for that one carrier, only for the duration of the spectator frame.
 * Never move a simulation body or mutate Sable's interpolation cache. */
internal object ReplayCarrierPose {
    private class Binding(val sub: ClientSubLevel, val pose: Pose3dc)
    @Volatile private var binding: Binding? = null

    private fun ClientSubLevel.pivot(): Vector3d {
        val pos = plot.centerBlock
        return Vector3d(pos.x + .5, pos.y + .5, pos.z + .5)
    }

    fun capture(partial: Float): ReplayCarrier? {
        val space = SlideClientSession.currentSpace() as? SlideSpace.SubLevel ?: return null
        val level = Minecraft.getInstance().level ?: return null
        val sub = SubLevelContainer.getContainer(level)?.getSubLevel(space.id) as? ClientSubLevel ?: return null
        val pose = sub.renderPose(partial)
        val p = pose.transformPosition(sub.pivot(), Vector3d())
        return ReplayCarrier(space.id, Vec3(p.x, p.y, p.z), pose.orientation()).takeIf { it.valid() }
    }

    fun clear() { binding = null }

    fun bind(sample: ReplayCarrier, partial: Float) {
        clear()
        val level = Minecraft.getInstance().level ?: return
        val sub = SubLevelContainer.getContainer(level)?.getSubLevel(sample.id) as? ClientSubLevel ?: return
        if (sub.isRemoved) return
        val result = align(sub.renderPose(partial), sub.pivot(), sample) ?: return
        binding = Binding(sub, result)
    }

    internal fun align(base: Pose3dc, pivot: Vector3d, sample: ReplayCarrier): Pose3dc? {
        if (!sample.valid()) return null
        val p = sample.center
        val current = base.transformPosition(pivot, Vector3d())
        val q = sample.rotation()
        // Reject a different incarnation of the plot, or a stale sample after a seek.
        if (current.distanceSquared(p.x, p.y, p.z) > 64.0 || abs(base.orientation().dot(q)) < .96) return null
        val copy = Pose3d(base)
        copy.orientation().set(q)
        val rotated = copy.transformPosition(pivot, Vector3d())
        copy.position().add(p.x - rotated.x, p.y - rotated.y, p.z - rotated.z)
        return copy
    }

    @JvmStatic fun resolve(sub: ClientSubLevel, original: Pose3dc): Pose3dc {
        val active = binding ?: return original
        return if (active.sub === sub) active.pose else original
    }
}
