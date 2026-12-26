package net.omori_sunny.create_waterparked.flow

import dev.engine_room.flywheel.api.instance.InstanceHandle
import dev.engine_room.flywheel.lib.vertex.FullVertexView
import net.omori_sunny.create_waterparked.client.flywheel.SupportInstanceType
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeInstanceType
import net.omori_sunny.create_waterparked.client.water.render.LiquidAdvection as Adv
import net.omori_sunny.create_waterparked.client.water.render.LiquidInstanceType
import org.lwjgl.system.MemoryUtil
import kotlin.math.*

/** Requires the runtime Flywheel implementation and LWJGL natives; no GL context needed. */
object LiquidInstanceChecks {
    private fun drawOrder() {
        val water = LiquidInstanceType.INSTANCE
        val tube = WaterslideTubeInstanceType.INSTANCE
        val support = SupportInstanceType.INSTANCE
        val other = Any()
        val last = Any()
        val groups = listOf(water, tube, support, other, last).associateWith { Any() }
        var cases = 0
        fun test(keys: List<Any>) {
            val map = keys.associateWith { groups.getValue(it) }
            val submitted = map.values
            val actual = LiquidInstanceType.afterShell(map, submitted)
            val expected = keys.toMutableList()
            val i = keys.indexOf(water)
            val j = max(keys.indexOf(tube), keys.indexOf(support))
            if (i >= 0 && i < j) expected.add(j,expected.removeAt(i))
            else check(actual === submitted) { "no-op changed the collection" }
            check(actual.toList() == expected.map { groups.getValue(it) }) { "liquid must follow the slide shell and supports only" }
            check(map.keys.toList() == keys && map.values.toList() == keys.map { groups.getValue(it) })
            cases++
            for (k in groups.keys) if (k !in keys) test(keys+k)
        }
        test(emptyList())
        check(LiquidInstanceType.afterShell(groups, listOf(groups.getValue(tube))).size == 1)
        println("PASS slide liquid order: $cases permutations including absent groups; original map unchanged")
    }

    @JvmStatic fun main(args: Array<String>) {
        drawOrder()
        val raw = MemoryUtil.memCalloc(80)
        try {
            val v = FullVertexView()
            check(v.stride()==36L)
            v.ptr(MemoryUtil.memAddress(raw)+4); v.vertexCount(2)
            raw.putInt(0,123); raw.putInt(76,456)
            for (i in 0..255) {
                v.r(0,Adv.channel(i)); v.r(1,v.r(0))
                check((raw.get(16).toInt() and 255)==i && (raw.get(52).toInt() and 255)==i)
            }
            for (style in 0..5) for (face in 0..3) for (end in 0..1) {
                val code = style+8*face
                val word = Adv.surface(code,true,-.8,1.0,end)
                v.overlay(0,Adv.speedCode(204.8) or (word shl 16)); v.light(0,Adv.speedCode(0.0) or (Adv.dtCode(2.0.pow(-24)) shl 16))
                check(raw.getInt(28)==v.overlay(0) && raw.getInt(32)==v.light(0))
                check(v.overlay(0) and 65535 == 32767 && v.light(0)==65536)
                check(word and 31==code && word shr 5 and 31==3 && word shr 10 and 7==7 && word shr 13 and 1==end && word shr 14==1)
                for (time in listOf(-.001,0.0,80*32768.0/16777216,79.9999999,80.0,160.12345)) {
                    v.overlay(0,Adv.atlasOverlay(code,true,time))
                    val o = v.overlay(0); val q = (o and 32767) or ((o ushr 21 and 511) shl 15)
                    check(o ushr 16 and 31 == code && o ushr 30 == 1)
                    check(abs(Math.IEEEremainder(time-80.0*q/16777216,80.0)) < 2.39e-6)
                }
            }
            check(raw.getInt(0)==123 && raw.getInt(76)==456)
        } finally { MemoryUtil.memFree(raw) }
        val type = LiquidInstanceType.INSTANCE
        val layout = type.layout()
        check(layout.byteSize() == 64 && layout.byteAlignment() == 4)
        check(layout.elements().map { it.byteOffset() } == listOf(0,4,8,12,24,40,52,56,60))
        val x = type.create(object : InstanceHandle {
            override fun setChanged() {}
            override fun setDeleted() {}
            override fun setVisible(visible: Boolean) {}
            override fun isVisible() = true
        })
        x.translation.set(1f,2f,3f); x.sprite.set(4f,5f,6f,7f); x.foam.set(8f,9f,10f)
        x.amplitude = 11f; x.clockRate = 12f; x.directAtlas = 13f
        val buf = MemoryUtil.memAlloc(72)
        try {
            buf.putInt(0,0x12345); buf.putInt(68,0x67890)
            type.writer().write(MemoryUtil.memAddress(buf)+4,x)
            check(buf.getInt(0) == 0x12345 && buf.getInt(68) == 0x67890)
            for (i in 1..13) check(buf.getFloat(12+4*i) == i.toFloat())
        } finally { MemoryUtil.memFree(buf) }
        println("PASS liquid instance: 64-byte stride, 9 offsets, 13 floats, two sentinels")
    }
}
