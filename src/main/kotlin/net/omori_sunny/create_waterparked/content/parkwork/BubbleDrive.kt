package net.omori_sunny.create_waterparked.content.parkwork

import com.simibubi.create.content.kinetics.base.IRotate
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.content.kinetics.simpleRelays.ICogWheel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.abs

/** A one-way take-off, like the shaft input of a Micro Brass Pump. The centre
 * remains a water tank, never a link joining two independent Create networks.
 * In particular a stopped or overstressed drive must not retain its last RPM. */
internal object BubbleDrive {
    fun side(span: Int) = 1+span/2

    fun input(level: Level, pos: BlockPos, state: BlockState, side: Direction): Float {
        if (!side.axis.isHorizontal) return 0f
        val shaft = state.block as? IRotate ?: return 0f
        // A shaft approaches axially. A small cog beside the housing meshes
        // across its teeth, reversing rotation, even with an encased axle.
        val mesh = ICogWheel.isSmallCog(state) && shaft.getRotationAxis(state) != side.axis
        if (!mesh && !shaft.hasShaftTowards(level,pos,state,side.opposite)) return 0f
        val motor = level.getBlockEntity(pos) as? KineticBlockEntity ?: return 0f
        if (motor.isRemoved) return 0f
        return BubbleRise.drive(motor.speed,mesh)
    }

    fun read(level: Level, origin: BlockPos, span: Int): Float {
        var strongest = 0f
        val distance = side(span)
        // Match the host probe's tie order when two sides run at equal RPM.
        for (face in Direction.entries) {
            if (!face.axis.isHorizontal) continue
            val p = origin.relative(face,distance)
            if (!level.isLoaded(p)) continue
            val rpm = input(level,p,level.getBlockState(p),face)
            if (abs(rpm) > abs(strongest)) strongest = rpm
        }
        return strongest
    }
}
