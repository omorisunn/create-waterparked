package net.omori_sunny.create_waterparked.content.attachment.station

import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlock
import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.content.attachment.station.Instrument.*
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Entity

/** Settings and the last reading travel with the host. A rider never lives in a block entity. */
internal class SlideInstrument(type: SlideAttachmentType, entry: SlideAttachmentEntry, val kind: Instrument) :
    SlideAttachment(type, entry), RideStation {

    private var highUntil = Long.MIN_VALUE
    private var previous = Long.MIN_VALUE
    private var lastSound = Long.MIN_VALUE
    private val setting get() = setting(kind, data)
    private val value get() = data.getInt(READING).coerceIn(0, kind.maxReading(setting))

    override val comparator get() = kind.signal(value)
    val display get() = when (kind) {
        SPEED -> "${value / 10}.${value % 10}"
        DISPATCH -> "${value / 20}.${(value % 20 * 5).toString().padStart(2, '0')}"
        else -> value.toString()
    }

    private fun settingText(): Component = when (kind) {
        MANIFEST, BELL -> Component.translatable("$PREFIX.${kind.id}.choice.$setting")
        else -> Component.translatable("$PREFIX.${kind.id}.setting", setting)
    }

    override fun adjust(level: ServerLevel, host: SlideAttachmentBlockEntity, player: Player) {
        val reset = player.isShiftKeyDown
        data.putInt(SETTING, if (reset) kind.default else kind.next(setting))
        previous = Long.MIN_VALUE
        highUntil = Long.MIN_VALUE
        if (kind == DIVIDER || reset) data.remove(READING)
        host.notifyBlockUpdated()
        updatePower(level, host)
        if (!host.isRemoved) DisplayLinkBlock.notifyGatherers(level, host.blockPos)
        if (kind == BELL && !reset) play(level, host)
    }

    /** Only the committed part of the trajectory gets here, never a door or brake look-ahead. */
    override fun pass(level: ServerLevel, host: SlideAttachmentBlockEntity, rider: Entity, speed: Double) {
        when (kind) {
            SPEED -> {
                val measured = StationRules.speed(speed)
                record(level, host, measured, measured >= setting * 10)
            }
            MANIFEST -> {
                if (rider !is InflatableBoat1x2Entity) return
                val capacity = if (rider is InflatableBoat2x2Entity) 4 else 2
                val count = rider.passengers.size.coerceAtMost(capacity)
                record(level, host, count, StationRules.matches(setting, count, capacity))
            }
            DIVIDER -> {
                val advance = (value + 1) % setting
                record(level, host, advance, advance == 0)
            }
            DISPATCH -> {
                val now = level.gameTime
                val gap = if (previous in 0..now) (now - previous).coerceAtMost(1200).toInt() else 0
                previous = now
                record(level, host, gap, true, setting * 20)
            }
            BELL -> {
                play(level, host)
                record(level, host, 0, true)
            }
            BRAKE -> Unit
        }
    }

    private fun play(level: ServerLevel, host: SlideAttachmentBlockEntity) {
        if (level.gameTime == lastSound) return
        lastSound = level.gameTime
        val sound = when (setting) {
            1 -> SoundEvents.DOLPHIN_PLAY
            2 -> SoundEvents.PLAYER_SPLASH
            3 -> SoundEvents.EXPERIENCE_ORB_PICKUP
            else -> SoundEvents.BELL_BLOCK
        }
        level.playSound(null, host.blockPos, sound, SoundSource.BLOCKS, .55f, 1f)
    }

    override fun scale(level: ServerLevel, host: SlideAttachmentBlockEntity, from: Double, to: Double) =
        StationRules.brakeScale(from, to, kind.halfWidth(setting),
            StationRules.reduction(SlideAttachmentKinetics.drivenSpeed(level, host)))

    private fun record(level: ServerLevel, host: SlideAttachmentBlockEntity, number: Int,
                       trigger: Boolean, ticks: Int = 4) {
        val changed = number != value
        if (changed) {
            data.putInt(READING, number)
            host.notifyBlockUpdated()
        }
        if (trigger) {
            highUntil = maxOf(highUntil, level.gameTime + ticks)
            updatePower(level, host)
        }
        if (changed && !host.isRemoved) DisplayLinkBlock.notifyGatherers(level, host.blockPos)
    }

    private fun updatePower(level: ServerLevel, host: SlideAttachmentBlockEntity) {
        val high = level.gameTime < highUntil
        val state = host.blockState
        if (!host.isRemoved && state.getValue(SlideAttachmentBlock.POWERED) != high)
            level.setBlockAndUpdate(host.blockPos, state.setValue(SlideAttachmentBlock.POWERED, high))
    }

    override fun serverTick(level: ServerLevel, sab: SlideAttachmentBlockEntity) {
        if (kind == BRAKE) {
            val rate = StationRules.reduction(SlideAttachmentKinetics.drivenSpeed(level, sab))
            if (value != rate) record(level, sab, rate, false)
        }
        updatePower(level, sab)
    }

    override fun disconnected(sab: SlideAttachmentBlockEntity) {
        highUntil = Long.MIN_VALUE
        previous = Long.MIN_VALUE
        if (kind == BRAKE && value != 0) record(sab.level as? ServerLevel ?: return, sab, 0, false)
    }

    override fun addToGoggleTooltip(sab: SlideAttachmentBlockEntity, tooltip: MutableList<Component>,
                                    isPlayerSneaking: Boolean) {
        if (kind == BRAKE) speedGoggles(sab, tooltip)
        LangBuilder(CreateWaterparked.ID).add(settingText()).style(ChatFormatting.AQUA).forGoggles(tooltip, 1)
        if (kind != BELL) {
            LangBuilder(CreateWaterparked.ID).translate("station.${kind.id}.reading", display)
                .style(ChatFormatting.GOLD).forGoggles(tooltip, 1)
        }
    }

    companion object {
        const val SETTING = "InstrumentSetting"
        const val READING = "InstrumentReading"
        private const val PREFIX = "create_waterparked.station"
        fun setting(kind: Instrument, data: CompoundTag) =
            if (data.contains(SETTING)) kind.checked(data.getInt(SETTING)) else kind.default
    }
}
