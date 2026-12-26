package net.omori_sunny.create_waterparked.client

import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.AbstractSoundInstance
import net.minecraft.client.resources.sounds.SoundInstance
import net.minecraft.client.resources.sounds.TickableSoundInstance
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.omori_sunny.create_waterparked.content.registry.ModSounds
import net.omori_sunny.create_waterparked.game.flow.api.*
import kotlin.math.*

/** World-space 8-block cells. Inputs have already been transformed by the client flow view. */
@OnlyIn(Dist.CLIENT)
object WaterSlideSoundManager {
    private class Cell {
        var key = 0L; var distance = Double.POSITIVE_INFINITY
        var x = .0; var y = .0; var z = .0; var volume = 0f
        var lava = false
    }
    private val nearest = Array(4) { Cell() }
    private val loops = arrayOfNulls<Loop>(4)
    private val cooldown = LongArray(128)
    private val stamp = LongArray(128) { Long.MIN_VALUE }
    private var cursor = 0
    private var ear = Vec3.ZERO
    private var enabled = false
    private var ready = false
    private fun key(x: Double, y: Double, z: Double) = BlockPos.asLong(floor(x / 8).toInt(), floor(y / 8).toInt(), floor(z / 8).toInt())

    fun begin(mc: Minecraft) {
        ear = mc.gameRenderer.mainCamera.position
        enabled = mc.options.getSoundSourceVolume(SoundSource.BLOCKS) > 0f && mc.options.getSoundSourceVolume(SoundSource.MASTER) > 0f
        ready = true
        for (c in nearest) { c.distance = Double.POSITIVE_INFINITY; c.volume = 0f }
    }

    fun flow(x: Double, y: Double, z: Double, speed: Double, lava: Boolean) {
        if (!enabled || speed <= .01 || !speed.isFinite()) return
        val d = ear.distanceToSqr(x, y, z)
        if (!d.isFinite() || d >= 256) return
        val id = key(x,y,z)
        var c = nearest[0]
        for (candidate in nearest) {
            if (candidate.volume > 0f && candidate.key == id) { c = candidate; break }
            if (candidate.distance > c.distance) c = candidate
        }
        if (c.key != id) {
            if (d >= c.distance) return
            c.volume = 0f; c.distance = Double.POSITIVE_INFINITY
        }
        c.key = id
        c.volume = max(c.volume, (.64 * min(1.0, speed / 16) * (1 - sqrt(d) / 16)).toFloat())
        if (d < c.distance) { c.x = x; c.y = y; c.z = z; c.distance = d; c.lava = lava }
    }

    /** Called exactly once after flow collection. Retiring voices still occupy one of the four slots. */
    fun tick() {
        if (!ready) return
        ready = false
        val manager = Minecraft.getInstance().soundManager
        for (i in loops.indices) {
            val loop = loops[i] ?: continue
            val cell = nearest.firstOrNull { it.volume > 0 && it.key == loop.key && it.lava == loop.lava }
            if (!enabled || !manager.isActive(loop) || !loop.follow(cell)) {
                manager.stop(loop); loops[i] = null
            } else if (cell != null) cell.volume = 0f
        }
        for (c in nearest) {
            if (c.volume <= 0f) continue
            val i = loops.indexOfFirst { it == null }
            if (i < 0) break
            val loop = Loop(c)
            loops[i] = loop; manager.play(loop)
        }
    }

    fun event(event: SlideFxEvent) {
        val src = event.source; val p = src.origin
        if (event is SlideFxEvent.Sound) {
            val sound = BuiltInRegistries.SOUND_EVENT.get(event.sound) ?: return
            play(p.x, p.y, p.z, sound, src.strength, event.pitch)
        } else if (event is SlideFxEvent.Splash) {
            val sound = when (event.kind) {
                SplashKind.EXTRACT -> SoundEvents.ITEM_PICKUP
                SplashKind.ENTRY, SplashKind.INJECT, SplashKind.EJECT -> SoundEvents.PLAYER_SPLASH
                SplashKind.POOL_IMPACT -> SoundEvents.PLAYER_SPLASH_HIGH_SPEED
                else -> return
            }
            play(p.x, p.y, p.z, if (src.fluid.category == FluidCategory.LAVA) SoundEvents.LAVA_POP else sound, src.strength)
        }
    }

    fun play(x: Double, y: Double, z: Double, sound: SoundEvent, power: Double, pitch: Float = 1f) {
        if (!enabled || power <= 0 || !power.isFinite() || ear.distanceToSqr(x,y,z) > 256) return
        val level = Minecraft.getInstance().level ?: return
        val id = key(x,y,z) xor (sound.location.hashCode().toLong() * 1000003L)
        val now = level.gameTime
        for (i in stamp.indices) if (cooldown[i] == id && now - stamp[i] in 0L..4L) return
        cooldown[cursor] = id; stamp[cursor] = now; cursor = (cursor + 1) % stamp.size
        level.playLocalSound(x, y, z, sound, SoundSource.BLOCKS, power.toFloat().coerceIn(.12f,.88f), pitch.coerceIn(.5f,2f), false)
    }

    fun stopAll() {
        val manager = Minecraft.getInstance().soundManager
        for (i in loops.indices) { loops[i]?.let { manager.stop(it) }; loops[i] = null }
        ready = false; enabled = false; stamp.fill(Long.MIN_VALUE); ear = Vec3.ZERO
    }

    private class Loop(c: Cell) : AbstractSoundInstance(
        if (c.lava) SoundEvents.LAVA_AMBIENT else ModSounds.WATER_FLOW.value(),
        SoundSource.BLOCKS, SoundInstance.createUnseededRandom()
    ), TickableSoundInstance {
        val key = c.key; val lava = c.lava
        init {
            relative = false; looping = true; attenuation = SoundInstance.Attenuation.NONE
            x = c.x; y = c.y; z = c.z; volume = c.volume * .2f
        }
        fun follow(c: Cell?): Boolean {
            if (c == null) { volume *= .58f; return volume > .008f }
            volume += (c.volume - volume) * .24f
            x += (c.x - x) * .3; y += (c.y - y) * .3; z += (c.z - z) * .3
            return true
        }
        override fun tick() = Unit
        override fun isStopped() = false
    }
}
