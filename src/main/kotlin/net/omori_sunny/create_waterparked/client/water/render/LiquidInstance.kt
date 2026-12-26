package net.omori_sunny.create_waterparked.client.water.render

import dev.engine_room.flywheel.api.instance.InstanceHandle
import dev.engine_room.flywheel.api.instance.InstanceType
import dev.engine_room.flywheel.api.layout.FloatRepr
import dev.engine_room.flywheel.api.layout.IntegerRepr
import dev.engine_room.flywheel.api.layout.LayoutBuilder
import dev.engine_room.flywheel.lib.instance.ColoredLitOverlayInstance
import dev.engine_room.flywheel.lib.instance.SimpleInstanceType
import dev.engine_room.flywheel.lib.util.ExtraMemoryOps
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.client.flywheel.SupportInstanceType
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeInstanceType
import org.joml.Vector3f
import org.joml.Vector4f
import org.lwjgl.system.MemoryUtil

/** The field shape is in the mesh; all remaining parameters fit into 64 bytes. */
class LiquidInstance(type: InstanceType<out LiquidInstance>, handle: InstanceHandle) : ColoredLitOverlayInstance(type,handle) {
    val translation = Vector3f()
    val sprite = Vector4f()
    val foam = Vector3f()
    var amplitude = 0f
    var clockRate = 0f
    var directAtlas = 0f
}

object LiquidInstanceType {
    val INSTANCE: InstanceType<LiquidInstance> = SimpleInstanceType.builder(::LiquidInstance)
        .layout(LayoutBuilder.create()
            .vector("color",FloatRepr.NORMALIZED_UNSIGNED_BYTE,4)
            .vector("overlay",IntegerRepr.SHORT,2)
            .vector("light",FloatRepr.UNSIGNED_SHORT,2)
            .vector("translation",FloatRepr.FLOAT,3)
            .vector("sprite",FloatRepr.FLOAT,4)
            .vector("foam",FloatRepr.FLOAT,3)
            .scalar("amplitude",FloatRepr.FLOAT)
            .scalar("clockRate",FloatRepr.FLOAT)
            .scalar("directAtlas",FloatRepr.FLOAT).build())
        .writer { ptr,x ->
            MemoryUtil.memPutByte(ptr,x.red); MemoryUtil.memPutByte(ptr+1,x.green)
            MemoryUtil.memPutByte(ptr+2,x.blue); MemoryUtil.memPutByte(ptr+3,x.alpha)
            ExtraMemoryOps.put2x16(ptr+4,x.overlay); ExtraMemoryOps.put2x16(ptr+8,x.light)
            ExtraMemoryOps.putVector3f(ptr+12,x.translation)
            MemoryUtil.memPutFloat(ptr+24,x.sprite.x); MemoryUtil.memPutFloat(ptr+28,x.sprite.y)
            MemoryUtil.memPutFloat(ptr+32,x.sprite.z); MemoryUtil.memPutFloat(ptr+36,x.sprite.w)
            ExtraMemoryOps.putVector3f(ptr+40,x.foam)
            MemoryUtil.memPutFloat(ptr+52,x.amplitude); MemoryUtil.memPutFloat(ptr+56,x.clockRate)
            MemoryUtil.memPutFloat(ptr+60,x.directAtlas)
        }
        .vertexShader(ResourceLocation.fromNamespaceAndPath("create_waterparked","instance/slide_liquid.vert"))
        .cullShader(ResourceLocation.fromNamespaceAndPath("create_waterparked","instance/cull/slide_liquid.glsl"))
        .build()

    /** Indirect sorts only within an instance type. COLOR-only water must blend over its
     * shell, not the scene behind it. Never reorder foreign groups or mutate the backend map. */
    @JvmStatic fun afterShell(groups: Map<*, *>, draws: Collection<*>): Collection<*> {
        val liquid = groups[INSTANCE] ?: return draws
        val wall = groups[WaterslideTubeInstanceType.INSTANCE]
        val support = groups[SupportInstanceType.INSTANCE]
        var from = -1
        var to = -1
        for ((index, group) in draws.withIndex()) {
            if (group === liquid) from = index
            if (group === wall || group === support) to = index
        }
        if (from < 0 || from >= to) return draws
        return ArrayList<Any?>(draws).apply { add(to, removeAt(from)) }
    }
}
