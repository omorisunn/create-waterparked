package net.omori_sunny.create_waterparked.content.attachment.accelerator

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider.Quad
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentRenderTransform
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentSite
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Exercise mounted editor data, the belt UVs and the serialized server reply together. */
object AcceleratorDirectionEditTest {
    private val face = Quad(
        0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 1.0, 1.0, 0.0, 0.0,
        0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f, 0.0, 1.0, 0.0
    )
    private val a = AcceleratorBelt.Row(0.0, 8) { .5 / sin(PI / 8) }
    private val b = AcceleratorBelt.Row(1.0, 8) { .5 / sin(PI / 8) }

    private fun mounted(rate: Float): SlideAttachmentEntry {
        val data = CompoundTag().apply {
            putFloat(AcceleratorAttachment.TAG_DIR, 35f)
            putFloat(AcceleratorAttachment.TAG_RATE, rate)
            putFloat(AcceleratorAttachment.TAG_DIST_L, 1.2f)
            putFloat(AcceleratorAttachment.TAG_DIST_R, .8f)
        }
        return SlideAttachmentEntry("create_waterparked:accelerator", BlockPos.ZERO, BlockPos(8, -2, 5),
            SlideAttachmentSite.INTERIOR, .4f, 270f, data)
    }

    private fun visible(edit: AcceleratorDirectionEdit, data: CompoundTag, tick: Long, expected: Double) {
        val direction = edit.direction(data, tick)
        check(abs((direction - expected + 180).mod(360.0) - 180) < 1e-4) { "$direction != $expected" }
        val view = edit.preview(data, tick) ?: data
        val rate = view.getFloat(AcceleratorAttachment.TAG_RATE)
        val belt = AcceleratorBelt(AcceleratorAttachment.directionRadians(view), rate)
        if (rate == 0f) return check(!belt.running)
        val quad = belt.map(face, a, b, 270.0, 315.0)
        val radians = Math.toRadians(expected)
        check(abs(quad.u1 - quad.u0 - cos(radians)) < 1e-5)
        check(abs(quad.u3 - quad.u0 - sin(radians)) < 1e-5)
    }

    private fun roundTrip(rate: Float, drag: Double) {
        val mount = mounted(rate)
        val data = mount.data
        val before = data.copy()
        val edit = AcceleratorDirectionEdit()
        visible(edit, data, 0, if (rate < 0) 215.0 else 35.0)
        edit.drag(drag)
        visible(edit, data, 1, drag)
        val sent = checkNotNull(edit.commit(data, 2))
        edit.clearDrag()
        visible(edit, data, 3, drag)
        check(data == before) { "Preview changed the live attachment" }
        val tag = CompoundTag()
        mount.write(tag)
        tag.getCompound("Data").putFloat(AcceleratorAttachment.TAG_DIR, ((sent % 360f) + 360f) % 360f)
        val reply = checkNotNull(SlideAttachmentEntry.read(tag)).data
        check(edit.preview(reply, 4) == null)
        visible(edit, reply, 4, drag)
        visible(AcceleratorDirectionEdit(), reply, 100, drag)
        if (rate != 0f) {
            reply.putFloat(AcceleratorAttachment.TAG_RATE, -rate)
            visible(edit, reply, 5, drag + 180)
        }
    }

    private fun verticalTurn() {
        // The cubic approaches vertical at x = 1. Single-point frames
        // abruptly swap sides at t ~= 2/3 but a carried lateral stays -Z.
        val geo = SlideCurveGeometry
        val left = Vec3(0.0, 0.0, -1.0)
        val start = Vec3.ZERO
        val h0 = Vec3(.8, 4.0, .0)
        val h1 = Vec3(1.0, 8.0, .0)
        val end = Vec3(1.0, 12.0, .0)
        fun tangent(t: Float) = geo.cubicTangent(start, h0, h1, end, t)
        val samples = List(25) { i ->
            val t = i / 24f
            val axis = tangent(t)
            SlideCurveGeometry.Frame(t, start.lerp(end, t.toDouble()), axis, left, axis.cross(left), 1f)
        }
        val reference = SlideAttachmentGeometry.BandSides(samples)
        val rotated = SlideAttachmentRenderTransform({ it.add(7.0, 5.0, 9.0) }, { Vec3(it.z, it.y, -it.x) })
        for (i in 0..96) {
            val t = i / 96f
            val raw = geo.stableFrame(tangent(t)).first
            val flip = reference.flipped(t, raw, null)
            check(flip == reference.flipped(t, rotated.direction(raw), rotated))
            check((if (flip) raw.reverse() else raw).dot(left) > .99999)
        }
    }

    fun checkAll() {
        verticalTurn()
        for (drag in listOf(-540.0, -45.0, 0.0, 31.625, 90.0, 180.0, 270.0, 359.99)) {
            for (rate in listOf(-15.75f, -8f, 0f, .125f, 15.75f)) roundTrip(rate, drag)
        }
        val edit = AcceleratorDirectionEdit()
        val data = mounted(4f).data
        edit.drag(45.0)
        data.putFloat(AcceleratorAttachment.TAG_RATE, -4f)
        visible(edit, data, 11, 45.0)
        check(edit.commit(data, 11) == 225f)
        edit.clearDrag()
        visible(edit, data, 32, 215.0) // refused by the server
        edit.drag(90.0)
        edit.clearDrag()
        check(edit.preview(data, 33) == null)
    }

    @JvmStatic fun main(args: Array<String>) = checkAll()
}
