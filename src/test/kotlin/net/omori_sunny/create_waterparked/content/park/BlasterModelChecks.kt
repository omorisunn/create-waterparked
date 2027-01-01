package net.omori_sunny.create_waterparked.content.park

import net.minecraft.client.renderer.block.model.BlockModel
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/** Use vanilla model resolution, including inherited textures and hand transforms. */
internal fun checkBlasterModels(base: BlockModel, load: (ResourceLocation) -> BlockModel) {
    val levels = listOf(.0f to base) + base.overrides.map { entry ->
        val predicate = entry.predicates.toList().single()
        check(predicate.property.toString() == "create_waterparked:water_level")
        val sheet = MachineResourceChecks.json("${MachineResourceChecks.ASSET}/models/${entry.model.path}.json")
        check(sheet["parent"].asString == "create_waterparked:item/blaster/base" && !sheet.has("elements"))
        predicate.value to load(entry.model)
    }
    val capacity = WaterBlasterItem.CAPACITY
    val thresholds = listOf(0, 1, WaterBlasterItem.SHOT, 251, 501, 751, capacity)
    check(levels.map { it.first } == thresholds.map { it / capacity.toFloat() })
    check(levels.all { it.second.isResolved })
    val parts = MachineResourceChecks.fittedItem("blaster/base", setOf("0"))
    fun checkBox(name: String, lo: List<Double>, hi: List<Double>) {
        val part = parts.single { it["name"].asString == name }
        check(part["from"].asJsonArray.map { it.asDouble } == lo && part["to"].asJsonArray.map { it.asDouble } == hi)
    }
    checkBox("flared nozzle", listOf(5.5, 5.5, .5), listOf(10.5, 10.5, 1.5))
    checkBox("trigger", listOf(7.5, 4.0, 8.0), listOf(8.5, 5.0, 9.0))
    val art = mutableMapOf<ResourceLocation, BufferedImage>()
    fun sheet(model: BlockModel, key: String): BufferedImage {
        val name = model.getMaterial(key).texture()
        return art.getOrPut(name) {
            val path = "/assets/${name.namespace}/textures/${name.path}.png"
            val image = checkNotNull(MachineResourceChecks.javaClass.getResourceAsStream(path)) { path }.use { ImageIO.read(it) }
            check(image.width == (if (key == "0") 32 else 16) && image.height == image.width) { path }
            image
        }
    }
    for ((_, model) in levels) {
        check(model.getMaterial("0") == base.getMaterial("0"))
        check(model.getMaterial("housing") == base.getMaterial("housing"))
        checkUtilityPoses(model)
        // The original nozzle and trigger share a partially empty atlas. No rendered face may
        // accidentally sample a transparent pixel, even looking back through the tank.
        for (part in parts) for ((_, entry) in part.getAsJsonObject("faces").entrySet()) {
            val face = entry.asJsonObject
            val texture = sheet(model, face["texture"].asString.removePrefix("#"))
            val uv = face["uv"].asJsonArray.map { n ->
                val pixel = n.asDouble * texture.width / 16
                check(pixel.toInt().toDouble() == pixel)
                pixel.toInt()
            }
            for (x in uv[0] until uv[2]) for (y in uv[1] until uv[3])
                check(texture.getRGB(x, y) ushr 24 == 255) { "Transparent texel on ${part["name"]}" }
        }
    }

    val glasses = levels.map { sheet(it.second, "glass") }
    check(glasses.distinct().size == levels.size)
    for (amount in 0..capacity) {
        val index = levels.indexOfLast { amount / capacity.toFloat() >= it.first }
        val window = glasses[index]
        fun blue(x: Int, y: Int): Boolean {
            val rgb = window.getRGB(x, y)
            return (rgb and 255) - ((rgb ushr 16) and 255) > 40
        }
        val lines = (amount * 4 + capacity - 1) / capacity
        for (y in 0..3) {
            val filled = y >= 4 - lines
            check(blue(5, y) == filled && blue(11, y) == filled) { "Window mismatch at $amount mB" }
        }
        val lamp = window.getRGB(10, 1) and 0xffffff
        check((lamp == 0xff5342) == (amount < WaterBlasterItem.SHOT))
        check((lamp == 0x6cf9c5) == (amount == capacity))
    }
}
