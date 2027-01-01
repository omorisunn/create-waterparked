package net.omori_sunny.create_waterparked.client.micro

import dev.engine_room.flywheel.lib.model.baked.PartialModel
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.model.BakedModel
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture
import org.joml.Quaternionf
import java.util.concurrent.ConcurrentHashMap

object MicroPartialModels {
    private val models = (WaterFixture.entries.map { it.model } + listOf("pipe_core","pipe_arm","pipe_flange","glass_pipe","pump_body","pump_rotor",
        "valve_body","valve_handle","port","flume_core","flume_arm","flume_wall","spillway","bucket_frame",
        "bucket_drum","showerhead","nozzle","nozzle_rim","wheel_frame","wheel_rotor","drain","creative_pump_body","creative_pump_rotor",
        "spillway_left_wall","spillway_left_join","spillway_left_flume","spillway_left_pipe",
        "spillway_right_wall","spillway_right_join","spillway_right_flume","spillway_right_pipe",
        "spillway_back_wall","spillway_back_flume","spillway_back_pipe","spillway_up_pipe","spillway_down_pipe")).associateWith {
        PartialModel.of(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/micro/$it"))
    }
    private val missing = ConcurrentHashMap.newKeySet<String>()
    fun init() = Unit
    operator fun get(name: String): BakedModel {
        val fallback = Minecraft.getInstance().modelManager.missingModel
        val model = models.getValue(name).get() ?: fallback
        if (model === fallback && missing.add(name)) CreateWaterparked.LOGGER.warn("Missing micro model: {}",name)
        return model
    }
    fun rotation(f: MicroFace): Quaternionf {
        val half = (Math.PI/2).toFloat()
        return when (f) {
            MicroFace.N -> Quaternionf()
            MicroFace.E -> Quaternionf().rotationY(-half)
            MicroFace.S -> Quaternionf().rotationY(2*half)
            MicroFace.W -> Quaternionf().rotationY(half)
            MicroFace.U -> Quaternionf().rotationX(half)
            MicroFace.D -> Quaternionf().rotationX(-half)
        }
    }
}
