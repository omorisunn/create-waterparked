package net.omori_sunny.create_waterparked.content.attachment.cross_blade

import dev.ryanhcode.sable.Sable
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.level.GameRules
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object BladeBoat {
    fun burst(level: ServerLevel, boat: InflatableBoat1x2Entity): Boolean {
        val passengers = boat.passengers.toList()
        val position = boat.position()
        val velocity = boat.deltaMovement
        val hull = boat.createItemStack()
        val landings = ArrayList<Vec3>()
        val reserved = ArrayList<AABB>()
        // Reserve all standing boxes first. In mid-air a clear launch point above
        // the hull is valid; no need to search down to the ground or load chunks.
        for (rider in passengers) {
            if (rider !is LivingEntity || rider.level() !== level || !rider.isAlive) return false
            val standing = rider.getDimensions(Pose.STANDING)
            fun reserve(at: Vec3): Boolean {
                val box = standing.makeBoundingBox(at)
                if (!at.lengthSqr().isFinite() || box.minY < level.minBuildHeight || box.maxY > level.maxBuildHeight ||
                    !level.worldBorder.isWithinBounds(box) || reserved.any { it.intersects(box) } ||
                    !level.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ)) ||
                    Sable.HELPER.getContaining(level, BlockPos.containing(at)) != null || !level.noCollision(rider, box) ||
                    level.containsAnyLiquid(box.setMinY(at.y + .2))) return false
                reserved.add(box.inflate(.025))
                landings.add(at)
                return true
            }
            if (reserve(boat.getDismountLocationForPassenger(rider))) continue
            val top = Vec3(position.x, boat.boundingBox.maxY + .05, position.z)
            if (reserve(top)) continue
            if ((0 until 24).none { i ->
                val angle = PI * i / 4
                val radius = .9 + i / 8 * .7
                reserve(top.add(radius * cos(angle), .0, radius * sin(angle)))
            }) return false
        }
        fun intact() = boat.isAlive && !boat.isRemoved && level.getEntity(boat.uuid) === boat &&
            boat.position() == position && boat.passengers == passengers && passengers.all { it.vehicle === boat && it.isAlive }
        if (!intact()) return false
        val drop = if (level.gameRules.getBoolean(GameRules.RULE_DOENTITYDROPS)) {
            ItemEntity(level, position.x, boat.boundingBox.maxY, position.z, hull).also {
                it.persistentData.putBoolean("WaterparkedPacked", true)
                it.setDefaultPickUpDelay()
                if (!level.addFreshEntity(it)) return false
            }
        } else null
        if (!intact() || drop?.isRemoved == true) {
            drop?.discard()
            return false
        }
        val tangent = if (velocity.lengthSqr().isFinite()) velocity.normalize() else Vec3.ZERO
        val launch = Vec3(tangent.x * .15, .1, tangent.z * .15)
        for ((i, rider) in passengers.withIndex()) {
            if (rider.vehicle !== boat) continue
            rider.stopRiding()
            // NeoForge can veto dismount. Never discard a hull whose rider is
            // still attached; undo only our provisional packed drop.
            if (rider.vehicle === boat) {
                drop?.discard()
                return false
            }
            if (rider.isRemoved || rider.level() !== level || rider.isPassenger) continue
            val at = landings[i]
            if (rider is ServerPlayer) rider.connection.teleport(at.x, at.y, at.z, rider.yRot, rider.xRot)
            else rider.setPos(at)
            rider.deltaMovement = launch
            rider.hurtMarked = true
            rider.fallDistance = 0f
        }
        if (boat.isVehicle || boat.isRemoved || boat.level() !== level) {
            drop?.discard()
            return false
        }
        boat.slidePose = null
        boat.discard()
        return true
    }
}
