package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Quaterniondc
import java.util.UUID

/** The world position of the plot centre, not the (movable) centre of mass.
 * Optional, and stored only with a first-person replay sample on a sublevel. */
internal data class ReplayCarrier(
    val id: UUID, val center: Vec3, val x: Float, val y: Float, val z: Float, val w: Float
) {
    constructor(id: UUID, center: Vec3, q: Quaterniondc) : this(
        id, center, q.x().toFloat(), q.y().toFloat(), q.z().toFloat(), q.w().toFloat()
    )

    fun valid() = center.lengthSqr() < 2.0e15 && x*x + y*y + z*z + w*w in .998f..1.002f
    fun rotation() = Quaterniond(x.toDouble(), y.toDouble(), z.toDouble(), w.toDouble()).normalize()

    fun between(next: ReplayCarrier?, u: Double): ReplayCarrier? {
        if (next == null || next.id != id || center.distanceToSqr(next.center) > 64.0) return null
        return ReplayCarrier(id, center.lerp(next.center, u), rotation().slerp(next.rotation(), u))
    }

    fun write(buf: RegistryFriendlyByteBuf) {
        buf.writeByte(VERSION)
        buf.writeUUID(id)
        buf.writeVec3(center)
        buf.writeFloat(x).writeFloat(y).writeFloat(z).writeFloat(w)
    }

    companion object {
        private const val VERSION = 1
        const val BYTES = 1 + 16 + 24 + 16

        fun read(buf: RegistryFriendlyByteBuf): ReplayCarrier {
            require(buf.readableBytes() == BYTES && buf.readByte().toInt() == VERSION)
            return ReplayCarrier(buf.readUUID(), buf.readVec3(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readFloat())
        }
    }
}
