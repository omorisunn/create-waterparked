package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.mojang.authlib.GameProfile
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.RemotePlayer
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.registry.ModItems
import java.util.UUID

/** A local Ponder mannequin. Its skin ships with the mod and it only enters the scene's entity list. */
private class SwimGuide(client: ClientLevel, scene: Level, start: Vec3, private val ring: Boolean, private val standing: Boolean) :
    RemotePlayer(client, GameProfile(UUID.fromString("4cfb0323-e5c4-49c2-b93c-cdf51221fcf0"), "PoolGuide")) {
    init {
        setLevel(scene)
        moveTo(start.x, start.y, start.z, -90f, 0f)
        setNoGravity(true)
        isSilent = true
        if (ring) setItemSlot(EquipmentSlot.CHEST,ItemStack(ModItems.STRIPED_SWIM_RING)) else if (!standing) {
            isSwimming = true
            pose = Pose.SWIMMING
        }
        face(-90f)
    }

    fun face(yaw: Float) {
        yRot = yaw
        yRotO = yaw
        yBodyRot = yaw
        yBodyRotO = yaw
        yHeadRot = yaw
        yHeadRotO = yaw
    }

    override fun getSkin() = SKIN
    override fun getSwimAmount(partialTick: Float) = if (ring || standing) 0f else 1f
    override fun isInWater() = !standing
    override fun isVisuallySwimming() = !ring && !standing

    // The scene owns position and timing, including jumps to a keyframe. Never run player gameplay hooks.
    override fun tick() {
        setOldPosAndRot()
        if (!ring && !standing) walkAnimation.update(.65f, .4f)
    }

    companion object {
        private val SKIN = PlayerSkin(id("textures/entity/swim_guide.png"), null, null, null, PlayerSkin.Model.WIDE, false)
    }
}

internal fun Story.swimGuide(start: Vec3, ring: Boolean = false, standing: Boolean = false): Actor {
    val client = Minecraft.getInstance().level ?: return rider(start)
    return world.createEntity { scene -> SwimGuide(client, scene, start, ring, standing) }
}

internal fun Entity.faceCurrent(yaw: Float) {
    if (this is SwimGuide) face(yaw) else yRot = yaw
}

internal fun Story.turnSwimmer(actor: Actor) = world.modifyEntity(actor) { it.faceCurrent(90f) }
