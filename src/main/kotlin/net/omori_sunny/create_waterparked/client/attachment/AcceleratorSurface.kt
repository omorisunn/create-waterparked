package net.omori_sunny.create_waterparked.client.attachment

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.logging.LogUtils
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorProvider

/** One opaque, repeatable face per tread. The block sprite is sampled only
 * when baking a material, never once per vertex or once per frame. */
internal object AcceleratorSurface {
    private const val SIZE = 16
    private val log = LogUtils.getLogger()
    private val states = HashMap<ResourceLocation, State>()

    private class State(val base: IntArray?, val overlay: IntArray?, val slots: Slots)

    internal fun overlayId(stock: ResourceLocation): ResourceLocation =
        stock.withPath(stock.path.removeSuffix(".png") + "_overlay.png")

    fun texture(sprite: TextureAtlasSprite, stock: ResourceLocation): ResourceLocation {
        val name = sprite.contents().name()
        if (name == MissingTextureAtlasSprite.getLocation()) return stock
        if (stock != AcceleratorProvider.RUNNING && stock != AcceleratorProvider.BRAKING &&
            stock != AcceleratorProvider.STOPPED) return stock
        val mc = Minecraft.getInstance()
        val marked = stock != AcceleratorProvider.STOPPED
        val state = states.getOrPut(stock) {
            State(readPattern(mc, AcceleratorProvider.STOPPED),
                if (marked) readPattern(mc, overlayId(stock)) else null,
                Slots(stock, 64, mc.textureManager::release))
        }
        val base = state.base ?: return stock
        if (marked && state.overlay == null) return stock
        return state.slots.acquire(name, mc.gui.guiTicks) { id ->
            try {
                val contents = sprite.contents()
                val material = sample(contents.width(), contents.height()) { x, y -> sprite.getPixelRGBA(0, x, y) }
                val pixels = composite(base, material, state.overlay)
                val texture = DynamicTexture(SIZE, SIZE, false)
                try {
                    val image = checkNotNull(texture.pixels)
                    for (i in pixels.indices) image.setPixelRGBA(i % SIZE, i / SIZE, pixels[i])
                    texture.upload()
                    mc.textureManager.register(id, texture)
                } catch (failure: Throwable) {
                    texture.close()
                    throw failure
                }
                true
            } catch (failure: Exception) {
                log.warn("Cannot bake accelerator lining {} on {}", stock, name, failure)
                false
            }
        }
    }

    fun clear() {
        for (state in states.values) state.slots.clear()
        states.clear()
    }

    private fun readPattern(mc: Minecraft, stock: ResourceLocation): IntArray? = try {
        mc.resourceManager.open(stock).use { stream ->
            NativeImage.read(stream).use { sample(it.width, it.height, it::getPixelRGBA) }
        }
    } catch (failure: Exception) {
        log.warn("Cannot read accelerator markings {}", stock, failure)
        null
    }

    /** Reuse a bounded set of names too, as Minecraft memoizes render types
     * by texture id. Portal views may still have queued vertices this tick. */
    internal class Slots(private val stock: ResourceLocation, private val limit: Int,
                         private val release: (ResourceLocation) -> Unit) {
        private class Entry(val id: ResourceLocation, val installed: Boolean, var tick: Int)
        private val bySprite = LinkedHashMap<ResourceLocation, Entry>(limit, .75f, true)

        fun acquire(name: ResourceLocation, tick: Int, bake: (ResourceLocation) -> Boolean): ResourceLocation {
            bySprite[name]?.let {
                it.tick = tick
                return if (it.installed) it.id else stock
            }
            val id = if (bySprite.size < limit) {
                ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,
                    "dynamic/${stock.path.substringAfterLast('/').removeSuffix(".png")}/${bySprite.size}")
            } else {
                val oldest = bySprite.entries.first()
                val slot = oldest.value
                if (slot.tick == tick) return stock
                bySprite.remove(oldest.key)
                if (slot.installed) release(slot.id)
                slot.id
            }
            val installed = bake(id)
            bySprite[name] = Entry(id, installed, tick)
            return if (installed) id else stock
        }

        fun clear() {
            for (slot in bySprite.values) if (slot.installed) release(slot.id)
            bySprite.clear()
        }
    }

    internal fun sample(width: Int, height: Int, pixel: (Int, Int) -> Int): IntArray {
        require(width > 0 && height > 0)
        return IntArray(SIZE * SIZE) { i ->
            pixel((2 * (i % SIZE) + 1) * width / (2 * SIZE), (2 * (i / SIZE) + 1) * height / (2 * SIZE))
        }
    }

    /** Apply the sprite over the rubber, retaining the edge rivets. Composite
     * the translucent ink exactly once, on the same solid depth-writing face.
     * This also keeps the icon below glass and water in secondary views. */
    internal fun composite(base: IntArray, material: IntArray, overlay: IntArray?): IntArray {
        return IntArray(SIZE * SIZE) { i ->
            val x = i % SIZE
            val row = minOf(i / SIZE, SIZE - 1 - i / SIZE)
            val plate = base[i] or 0xff000000.toInt()
            if (row == 0 || row == 1 && x % 8 == 4) return@IntArray plate
            val skin = material[i]
            val opacity = skin ushr 24
            val tread = blend(skin, plate, if (row == 1) opacity / 2 else opacity)
            val ink = overlay?.get(i) ?: return@IntArray tread
            blend(ink, tread, ink ushr 24)
        }
    }

    private fun blend(skin: Int, base: Int, alpha: Int): Int {
        if (alpha == 255) return skin
        if (alpha == 0) return base
        fun channel(shift: Int): Int {
            val a = skin ushr shift and 255
            val b = base ushr shift and 255
            return ((a * alpha + b * (255 - alpha) + 127) / 255) shl shift
        }
        return 0xff000000.toInt() or channel(0) or channel(8) or channel(16)
    }
}
