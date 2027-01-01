package net.omori_sunny.create_waterparked.content.attachment.accelerator

import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.client.attachment.AcceleratorSurface
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentRenderer.Pass
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/** Headless checks of the authored decal, sprite sampling and GPU slot ownership. */
internal object AcceleratorSurfaceTest {
    private fun pixels(id: ResourceLocation): IntArray {
        val resource = "/assets/${id.namespace}/${id.path}"
        val image = checkNotNull(javaClass.getResourceAsStream(resource)) { resource }.use { ImageIO.read(it) }
        return AcceleratorSurface.sample(image.width, image.height, image::getRGB)
    }

    private fun images() {
        val large = AcceleratorSurface.sample(32, 32) { x, y -> y * 32 + x }
        val small = AcceleratorSurface.sample(8, 8) { x, y -> y * 8 + x }
        check(large.size == 256 && large.first() == 33 && large.last() == 1023)
        check(small.first() == 0 && small[17] == 0 && small[18] == 1 && small.last() == 63)

        val idle = pixels(AcceleratorProvider.STOPPED)
        val arrow = pixels(AcceleratorSurface.overlayId(AcceleratorProvider.RUNNING))
        val brake = pixels(AcceleratorSurface.overlayId(AcceleratorProvider.BRAKING))
        val holes = IntArray(256)
        // The packaged fallback and baking over rubber must look identical.
        for ((id, ink) in listOf(AcceleratorProvider.RUNNING to arrow, AcceleratorProvider.BRAKING to brake)) {
            check(AcceleratorSurface.composite(idle, holes, ink).contentEquals(pixels(id)))
            check(AcceleratorSurface.composite(idle, idle, ink).contentEquals(pixels(id)))
        }
        for (material in listOf(IntArray(256) { -1 }, IntArray(256) { 0xff000000.toInt() },
            IntArray(256) { 0xffb9291a.toInt() }, IntArray(256) { 0x80852113.toInt() },
            pixels(ResourceLocation.fromNamespaceAndPath(
                "create_waterparked", "textures/block/pool/wave_border_tiles.png")))) {
            val still = AcceleratorSurface.composite(idle, material, null)
            val moving = AcceleratorSurface.composite(idle, material, arrow)
            val slowing = AcceleratorSurface.composite(idle, material, brake)
            for (i in 0..255) {
                if (i / 16 == 0 || i / 16 == 15) check(still[i] == idle[i])
                if (i / 16 in 2..13) check(still[i] == over(material[i],idle[i]))
                check(moving[i] == over(arrow[i],still[i]))
                check(slowing[i] == over(brake[i],still[i]))
                check((still[i] and moving[i] and slowing[i]) ushr 24 == 255)
            }
        }
    }

    private fun over(front: Int, back: Int): Int {
        val opacity = (front ushr 24) / 255.0
        var pixel = 0xff000000.toInt()
        for (shift in 0..16 step 8) {
            val a = front ushr shift and 255
            val b = back ushr shift and 255
            pixel = pixel or ((b + (a-b)*opacity).roundToInt() shl shift)
        }
        return pixel
    }

    private fun passes() {
        // A second, late write from even one opaque face would erase the
        // tint of the nearer colour-only glass. Editor previews stay late.
        for (belt in listOf(false,true)) for (editing in listOf(false,true)) {
            val onlyPass = Pass.entries.single { it.accepts(belt,editing) }
            check(onlyPass == if (belt && !editing) Pass.BEFORE_GLASS else Pass.AFTER_GLASS)
        }
    }

    private fun cache() {
        val stock = AcceleratorProvider.RUNNING
        val live = hashSetOf<ResourceLocation>()
        val names = hashSetOf<ResourceLocation>()
        var built = 0
        val slots = AcceleratorSurface.Slots(stock, 2) { check(live.remove(it)) { "Double release" } }
        fun use(material: Int, tick: Int, success: Boolean = true) =
            slots.acquire(ResourceLocation.withDefaultNamespace("block/test_$material"), tick) {
                built++
                names.add(it)
                if (success) check(live.add(it)) { "Overwrote live texture" }
                success
            }
        val a = use(1, 0)
        val b = use(2, 0)
        check(a != b && use(3, 0) == stock) // both may still be queued in this frame
        repeat(500) { check(use(1, 0) == a) }
        check(built == 2)
        check(use(3, 1) == b)
        check(use(4, 2, false) == stock)
        check(use(4, 3) == stock && built == 4) // failed material cached too
        slots.clear()
        check(live.isEmpty() && use(4, 4) == a) // reload retries and keeps bounded render-type ids
        repeat(4096) { use(it + 10, it + 5) }
        check(names.size == 2 && live.size == 2)
        slots.clear()
        slots.clear()
        check(live.isEmpty())
    }

    fun checkAll() {
        passes()
        images()
        cache()
    }
}
