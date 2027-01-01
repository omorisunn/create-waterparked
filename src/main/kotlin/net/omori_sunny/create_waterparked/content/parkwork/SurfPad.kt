package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

/** Only the visitor who stepped on the plate can ride its first paid wave.
 * The water cycle survives a reload. This short-lived ticket never does. */
internal data class SurfPress(val rider: UUID, val face: Direction, val time: Long)

internal object SurfPad {
    private fun eligible(entity: Entity): Boolean =
        entity is LivingEntity && entity !is ArmorStand && entity.isAlive && entity.onGround() &&
            !entity.isSpectator && !entity.isSleeping && !entity.isPassenger && !entity.isVehicle &&
            !entity.isShiftKeyDown && !entity.isFallFlying && (entity !is Player || !entity.abilities.flying)

    fun step(level: ServerLevel, root: BlockPos, entity: Entity) {
        if (!eligible(entity) || !level.isLoaded(root)) return
        val work = level.machine(root) ?: return
        if (work.spec.kind != WorkKind.SURF_PAD) return
        val face = work.facing
        val n = work.spec.size.span
        val dx = entity.x-root.x-.5
        val dz = entity.z-root.z-.5
        val along = dx*face.stepX+dz*face.stepZ
        val across = dz*face.stepX-dx*face.stepZ
        if (abs(entity.y-root.y-1) > .04 || abs(across) > 6.75*n/16 || along !in -7.0*n/16..2.1*n/16) return
        if (work.cycle.stepOnPad()) {
            work.cycle.surfPress = SurfPress(entity.uuid,face,level.gameTime)
            work.changed()
        }
    }

    fun step(level: ServerLevel, host: MicroWaterparkBlockEntity, entity: Entity) {
        if (!eligible(entity) || host.readOnly || host.isRemoved) return
        // This hook also runs on ordinary micro builds. Avoid a coordinate
        // allocation for every entity walking across a pipe or channel.
        val p = host.blockPos
        val feet = (entity.y-p.y)*3
        val x = floor((entity.x-p.x)*3).toInt()
        val y = floor(feet-.001).toInt()
        val z = floor((entity.z-p.z)*3).toInt()
        if (x !in 0..2 || y !in 0..2 || z !in 0..2 || abs(feet-y-1) > .06) return
        val c = host.grid[x+3*z+9*y] ?: return
        if (!c.stepOnPad()) return
        c.surfPress = SurfPress(entity.uuid,c.face.direction,level.gameTime)
        host.setChanged()
        MicroWaterWorld.wake(level,host.blockPos)
    }

    fun launch(level: ServerLevel, press: SurfPress?, foot: Vec3, face: Direction, span: Int, reach: Double) {
        if (press == null || press.face != face || level.gameTime-press.time !in 0L..4L) return
        val rider = level.getEntity(press.rider) as? LivingEntity ?: return
        if (!eligible(rider) || abs(rider.y-foot.y) > .16) return
        val radius = if (span == 0) .6 else .42*span+.35
        if (abs(rider.x-foot.x) > radius || abs(rider.z-foot.z) > radius) return
        val dx = face.stepX.toDouble()
        val dz = face.stepZ.toDouble()
        val motion = rider.deltaMovement
        val speed = if (span == 0) .28 else .44+.07*span
        val along = motion.x*dx+motion.z*dz
        if (along < -.1 || motion.y > .2 || motion.horizontalDistanceSqr() >= speed*speed) return
        val clearance = speed*1.9
        if (reach < clearance) return
        val box = rider.boundingBox.expandTowards(dx*clearance,.35,dz*clearance)
        val lo = BlockPos.containing(box.minX,box.minY,box.minZ)
        val hi = BlockPos.containing(box.maxX,box.maxY,box.maxZ)
        if (!level.worldBorder.isWithinBounds(lo) || !level.worldBorder.isWithinBounds(hi) ||
            !level.hasChunksAt(lo,hi) || !level.noCollision(rider,box)) return
        // Keep lateral steering and cap horizontal speed, including on adjacent pads.
        val side = motion.z*dx-motion.x*dz
        val add = sqrt(maxOf(0.0,speed*speed-side*side))-along
        val lift = if (span == 0) .1 else .14+.02*span
        rider.setDeltaMovement(motion.x+dx*add,maxOf(motion.y,lift),motion.z+dz*add)
        rider.hasImpulse = true
        if (rider is Player) rider.hurtMarked = true
    }
}
