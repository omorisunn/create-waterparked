package net.omori_sunny.create_waterparked.content

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation
import net.minecraft.nbt.CompoundTag
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorAttachment
import net.omori_sunny.create_waterparked.content.attachment.detector.DetectorAttachment
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorAttachment
import net.omori_sunny.create_waterparked.content.attachment.grab_bar.GrabBarAttachment
import net.omori_sunny.create_waterparked.content.attachment.logistics.PortAttachment
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerWorldShaftBlockEntity
import net.omori_sunny.create_waterparked.content.sketch.SlideDraftingTableBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.AnchorAmountSync
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideRivetBlockEntity

object FunctionalGogglesTest {
    private fun counters() {
        val data = CompoundTag()
        check(DetectorAttachment.riders(data) == 0 && GrabBarAttachment.grabs(data) == 0)
        data.putInt(GrabBarAttachment.TAG_GRABS, 70001)
        data.putInt(DetectorAttachment.TAG_COUNT, Int.MAX_VALUE)
        check(GrabBarAttachment.grabs(data) == 70001 && DetectorAttachment.riders(data) == Int.MAX_VALUE)
    }

    private fun acceleratorRate() {
        val data = CompoundTag()
        fun update(rate: Float) = AcceleratorAttachment.updateRate(data, rate)
        check(!update(0f))
        // 0.5 m/s at 16 RPM. Changing from 1 to 2 RPM crosses the displayed tenth.
        check(update(.03125f))
        check(update(.0625f)) { "0.0 -> 0.1 m/s was lost to the sync threshold" }
        check(!update(.065f))
        check(update(-.0625f))
        check(update(-.03125f))
        check(update(.03125f))
        check(update(4f))
        check(update(0f) && data.getFloat(AcceleratorAttachment.TAG_RATE) == 0f)
        check(!update(0f)) { "Disconnected accelerators must not send every tick" }
    }

    private fun tankChanges() {
        val updates = AnchorAmountSync()
        repeat(8) { check(!updates.tick()) }
        // Steady drain must not postpone the send forever. Stop before the next deadline.
        val sent = buildList {
            for (tick in 1..18) {
                if (tick <= 9) updates.changed()
                if (updates.tick()) add(tick)
            }
        }
        check(sent == listOf(4, 8, 12))
        updates.changed()
        check(!updates.tick())
        updates.reset() // An empty tank or a different fluid already sent a full snapshot.
        repeat(8) { check(!updates.tick()) }
        // A player may start tracking between opposite changes. Send the final amount even then.
        updates.changed()
        updates.changed()
        check(List(4) { updates.tick() } == listOf(false, false, false, true))
    }

    @JvmStatic fun main(args: Array<String>) {
        tankChanges()
        counters()
        acceleratorRate()
        val missing = buildList {
            for (type in listOf(SlideDraftingTableBlockEntity::class.java, WaterslideRivetBlockEntity::class.java)) {
                if (!IHaveGoggleInformation::class.java.isAssignableFrom(type)) add(type.simpleName)
            }
            val attachment = SlideAttachmentBlockEntity::class.java.goggleCalls()
            if (attachment.count { it.owner.endsWith("/KineticBlockEntity") && it.name == "addToGoggleTooltip" } != 1)
                add("one parent stress section")
            if (DetectorAttachment::class.java.goggleCalls().none { it.name == "riders" }) add("cumulative detector count")
            if (GrabBarAttachment::class.java.goggleCalls().none { it.name == "grabs" }) add("cumulative grab count")
            if (PortAttachment::class.java.goggleCalls().none { it.name == "forGoggles" }) add("port layout")
            if (MechanicalDoorAttachment::class.java.goggleCalls().none { it.name == "makeProgressBar" }) add("door gauge")
            if (AcceleratorAttachment::class.java.goggleCalls().any { it.name == "pulseSpeed" }) add("use synced boost, not server config")
            if (SlideAttachmentBlockEntity::class.java.goggleCalls("tick").none { it.name == "disconnected" } ||
                AcceleratorAttachment::class.java.goggleCalls("disconnected").none { it.name.startsWith("updateRate") })
                add("clear stale boost when an endpoint unloads")
            if (RollerConveyorBlockEntity::class.java.goggleCalls().none { it.name == "kineticSpeed" }) add("raw shaft speed")
            if (RollerWorldShaftBlockEntity::class.java.goggleCalls().none { it.name == "getSpeed" }) add("actual hinge RPM")
            if (WaterslideAnchorBlockEntity::class.java.goggleCalls("onWaterChanged").none { it.owner.endsWith("/AnchorAmountSync") })
                add("same-fluid tank updates")
        }
        check(missing.isEmpty()) { "Missing: ${missing.joinToString()}" }
        println("PASS: functional block goggles and live tank updates")
    }
}
