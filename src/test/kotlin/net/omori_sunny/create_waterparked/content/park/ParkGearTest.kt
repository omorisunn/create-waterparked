package net.omori_sunny.create_waterparked.content.park

import com.google.gson.JsonObject
import com.mojang.serialization.JsonOps
import io.netty.buffer.Unpooled
import net.minecraft.client.renderer.block.model.BlockModel
import net.minecraft.core.Direction
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.GsonHelper
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.Shapes
import net.omori_sunny.create_waterparked.client.park.SWIM_RING_SCALE
import net.omori_sunny.create_waterparked.client.park.swimRingCenter
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import net.omori_sunny.create_waterparked.game.checkRayBounds
import net.omori_sunny.create_waterparked.game.signalChunksLoaded
import org.joml.Vector3f
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.atan2

object ParkGearTest {
    @JvmStatic fun main(args: Array<String>) {
        rayBounds()
        signalBounds()
        depth()
        rescue()
        stopwatch()
        models()
        println("PASS: loaded ray and signal bounds, gauge depth and dial, stopwatch timing and codecs, rescue priority, air limits and gear models")
    }

    private fun signalBounds() {
        for (x in -33..33) for (z in -33..33) {
            val expected = buildSet {
                for (dx in -2..2) for (dz in -2..2) add((x + dx).floorDiv(16) to (z + dz).floorDiv(16))
            }
            val touched = mutableListOf<Pair<Int, Int>>()
            check(signalChunksLoaded(x, z) { cx, cz -> touched.add(cx to cz) })
            check(touched.size == expected.size && touched.toSet() == expected)
            for (missing in expected)
                check(!signalChunksLoaded(x, z) { cx, cz -> (cx to cz) != missing })
        }
    }

    private fun rayBounds() {
        val points = listOf(
            Vec3(-16.0, 70.0, 16.0), Vec3(-16.5, 64.0, 15.8), Vec3(.0, -32.0, .0),
            Vec3(15.8, .0, -16.0), Vec3(32.0, 55.4, -31.5), Vec3(8.5, 72.0, 31.0)
        )
        for (from in points) for (to in points) {
            check(checkRayBounds(from, to) { x0, y0, z0, x1, y1, z1 ->
                check(x0 <= x1 && y0 <= y1 && z0 <= z1)
                // Match the actual vanilla block traversal, including exact chunk edges.
                BlockGetter.traverseBlocks<Boolean?, Unit>(from, to, Unit, { _, p ->
                    check(p.x in x0..x1 && p.y in y0..y1 && p.z in z0..z1)
                    null
                }, { true }) == true
            })
        }
        check(!checkRayBounds(Vec3(16.0, 70.0, .5), Vec3(16.5, 70.0, .5)) { x0, _, _, _, _, _ -> x0 >= 16 })
        check(!checkRayBounds(Vec3.ZERO, Vec3(Double.NaN, .0, .0)) { _, _, _, _, _, _ -> true })
    }

    private fun depth() {
        check(PoolDepth.measure(80) { false } == PoolDepth.Dry)
        // No probing past an obstruction, even when there's more water underneath.
        check(PoolDepth.measure(-20) { it in -22..-19 || it in -32..-24 } == PoolDepth.Reading(4, -22))
        for (bottom in listOf(-64, -5, 0, 92, 216)) {
            for (blocks in 1..(PoolDepth.LIMIT * 2)) {
                val water = bottom until bottom + blocks
                val expected = if (blocks > PoolDepth.LIMIT) PoolDepth.OverLimit else PoolDepth.Reading(blocks, bottom)
                for (start in water) {
                    var probes = 0
                    check(PoolDepth.measure(start) { y -> probes++; y in water } == expected)
                    check(probes <= PoolDepth.LIMIT + 2)
                }
            }
        }
    }

    private data class Swimmer(val air: Double, val distance: Double, val visible: Boolean = true)

    private fun rescue() {
        check(RescueAid.airAfterRescue(60, 300) == 210)
        check(RescueAid.airAfterRescue(-18, 300) == 150)
        check(RescueAid.airAfterRescue(250, 300) == 300)
        check(RescueAid.airAfterRescue(10, 100) == 100)
        check(RescueAid.airAfterRescue(325, 300) == 325)

        val owner = Swimmer(1.0, .25)
        val near = Swimmer(.2, .5)
        val far = Swimmer(.2, RescueAid.RADIUS)
        val urgent = Swimmer(.1, 2.75)
        val behindWall = Swimmer(.0, .8, false)
        val outside = Swimmer(.0, RescueAid.RADIUS + .001)
        fun choose(vararg swimmers: Swimmer) = RescueAid.choose(swimmers.asList(), { it.air }, { it.distance * it.distance }, { it.visible })
        check(choose() == null)
        check(choose(behindWall, outside) == null)
        check(choose(owner) === owner)
        check(choose(owner, far, outside, behindWall) === far)
        check(choose(far, near) === near)
        check(choose(near, far) === near)
        check(choose(near, behindWall, far, urgent, owner) === urgent)
    }

    private fun stopwatch() {
        val first = StopwatchTime.EMPTY.start(0)
        check(first.running && first.elapsed(37) == 37L && first.start(15) === first)
        val fast = first.stop(37)
        val slow = fast.start(60).stop(100)
        val record = slow.start(150).stop(167)
        check(fast == StopwatchTime(last = 37, best = 37))
        check(slow == StopwatchTime(last = 40, best = 37))
        check(record == StopwatchTime(last = 17, best = 17))
        check(record.start(200).stop(199) == record)
        check(record.start(200).stop(200) == record)
        check(StopwatchTime.format(1) == "0:00.05")
        check(StopwatchTime.format(1199) == "0:59.95")
        check(StopwatchTime.format(1200) == "1:00.00")
        check(StopwatchTime.format(74_007) == "61:40.35")

        for (time in listOf(StopwatchTime.EMPTY, first, fast, slow, record.start(4_500_000_000))) {
            val encoded = StopwatchTime.CODEC.encodeStart(JsonOps.INSTANCE, time).orThrow
            check(StopwatchTime.CODEC.parse(JsonOps.INSTANCE, encoded).orThrow == time)
            val buffer = FriendlyByteBuf(Unpooled.buffer())
            try {
                StopwatchTime.STREAM_CODEC.encode(buffer, time)
                check(StopwatchTime.STREAM_CODEC.decode(buffer) == time && !buffer.isReadable)
            } finally {
                buffer.release()
            }
        }
    }

    private fun rescueRingMesh() {
        MachineResourceChecks.image("block/rescue_ring")
        val pieces = MachineResourceChecks.fittedItem("rescue_ring")
        val seams = mapOf("canvas" to "band", "grab line" to "binding")
        check(pieces.groupingBy { it["name"].asString }.eachCount() ==
            (seams.keys + seams.values).associateWith { 4 })
        checkJoinedEnds(pieces, 0, seams)
    }

    private fun whistleMesh() {
        MachineResourceChecks.image("block/lifeguard_whistle")
        val pieces = MachineResourceChecks.fittedItem("lifeguard_whistle")
        check(pieces.count { it.has("rotation") } == 2)
        checkJoinedEnds(pieces, 1, mapOf("woven loop" to "lanyard"))
    }

    private fun ringHeight() {
        for (i in 0..16) {
            val progress = i / 16f
            val expected = 14f - 4f * progress
            check(swimRingCenter(Pose.STANDING, false, 0f, progress) == expected)
            check(swimRingCenter(Pose.SWIMMING, false, 0f, progress) == expected)
            check(swimRingCenter(Pose.CROUCHING, false, .5f * progress, 0f) == expected)
            check(swimRingCenter(Pose.STANDING, true, 0f, progress) == 10f)
        }
        check(swimRingCenter(Pose.CROUCHING, false, .5f, .4f) == 10f)
        check(swimRingCenter(Pose.FALL_FLYING, false, 0f, 0f) == 10f)
        check(swimRingCenter(Pose.SITTING, false, 0f, 0f) == 10f)
    }

    private fun swimRingMesh(model: BlockModel) {
        MachineResourceChecks.image("block/striped_swim_ring")
        val pieces = MachineResourceChecks.fittedItem("striped_swim_ring")
        check(pieces.groupingBy { it["name"].asString }.eachCount() ==
            mapOf("band" to 6, "inflation valve" to 1, "canvas" to 4))
        checkJoinedEnds(pieces, 0, mapOf("canvas" to "band"), "inflation valve")
        val corners = pieces.associateWith { MachineResourceChecks.corners(it) }
        val all = corners.values.flatten()
        check((0..2).map { axis -> all.minOf { it[axis] } to all.maxOf { it[axis] } } ==
            listOf(.0 to 16.0, 6.0 to 10.0, .0 to 16.0))
        for ((part, vertices) in corners) {
            val dyed = part["name"].asString == "band"
            for ((_, entry) in part.getAsJsonObject("faces").entrySet()) {
                val face = entry.asJsonObject
                check(face["texture"].asString == "#0")
                check(if (dyed) face["tintindex"].asInt == 0 else !face.has("tintindex"))
            }
            // Separate the ring from the 8 x 4 torso and its quarter-pixel jacket.
            // The four directions cover straight bands and 45-degree canvas panels.
            check(listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1).any { (x, z) ->
                val radius = (4.25 * abs(x) + 2.25 * abs(z)) / SWIM_RING_SCALE
                val extent = vertices.map { (it[0] - 8) * x + (it[2] - 8) * z }
                extent.min() > radius || extent.max() < -radius
            })
        }
        checkFloatPoses(model)
    }

    /** The complete box around each open end must be buried inside the adjoining band. */
    private fun checkJoinedEnds(pieces: List<JsonObject>, axis: Int, seams: Map<String, String>, inset: String? = null) {
        val covers = seams.values.distinct().associateWith { name ->
            // The valve interrupts one coloured panel. Check the union, including that inset.
            pieces.filter { part ->
                val key = part["name"].asString
                !part.has("rotation") && (key == name || key == inset)
            }.fold(Shapes.empty()) { shape, part ->
                val lo = part["from"].asJsonArray.map { it.asDouble / 16 }
                val hi = part["to"].asJsonArray.map { it.asDouble / 16 }
                Shapes.or(shape, Shapes.box(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]))
            }
        }
        for (piece in pieces) {
            val sleeve = seams[piece["name"].asString] ?: continue
            check(piece.has("rotation"))
            val corners = MachineResourceChecks.corners(piece)
            for (end in 0..1) {
                val face = corners.filterIndexed { mask, _ -> ((mask shr axis) and 1) == end }
                fun low(i: Int) = face.minOf { it[i] } / 16
                fun high(i: Int) = face.maxOf { it[i] } / 16
                val join = Shapes.box(low(0), low(1), low(2), high(0), high(1), high(2))
                check(!join.isEmpty && !Shapes.joinIsNotEmpty(join, covers.getValue(sleeve), BooleanOp.ONLY_FIRST)) {
                    "Open seam at $sleeve"
                }
            }
        }
    }

    private fun models() {
        val assets = "/assets/create_waterparked"
        val models = mutableMapOf<ResourceLocation, BlockModel>()
        fun load(id: ResourceLocation) = models.getOrPut(id) {
            val stream = checkNotNull(javaClass.getResourceAsStream("$assets/models/${id.path}.json")) { id }
            val json = stream.bufferedReader().use { it.readText() }
            val definition = GsonHelper.parse(json)
            // The gauge, watch and their overrides inherit the same model geometry.
            if (!definition.has("parent")) {
                val elements = checkNotNull(definition.getAsJsonArray("elements")) { id }
                check(elements.size() > 0)
                val textures = definition.getAsJsonObject("textures")
                for (element in elements) {
                    val faces = element.asJsonObject.getAsJsonObject("faces")
                    check(faces.size() > 0)
                    for ((side, face) in faces.entrySet()) {
                        val texture = face.asJsonObject.get("texture").asString
                        check(Direction.byName(side) != null && textures.has(texture.removePrefix("#"))) { "$id: $side $texture" }
                    }
                }
            }
            BlockModel.fromString(json)
        }
        fun gear(name: String) = load(ResourceLocation.fromNamespaceAndPath("create_waterparked", "item/$name")).apply {
            resolveParents(::load)
            check(isResolved)
            val particle = getMaterial("particle").texture()
            check(particle.path == "block/$name")
            checkNotNull(javaClass.getResource("$assets/textures/${particle.path}.png"))
        }
        gear("rescue_ring")
        rescueRingMesh()
        swimRingMesh(gear("striped_swim_ring"))
        ringHeight()
        checkBalloonFlight()
        checkBallModel("beach_ball", diameter = 16, quads = 128, dyed = 28)
        checkBallModel("water_balloon", diameter = 12, quads = 132, dyed = 0)
        checkUtilityPoses(gear("lifeguard_whistle"))
        whistleMesh()
        checkBlasterModels(gear("brass_water_blaster"), ::load)
        val watch = gear("brass_stopwatch")
        val active = watch.overrides.single()
        val running = active.predicates.toList().single()
        check(running.property.toString() == "create_waterparked:running" && running.value == 1f)
        val face = load(active.model).getMaterial("0").texture()
        check(face.path == "block/brass_stopwatch_running")
        checkNotNull(javaClass.getResource("$assets/textures/${face.path}.png"))

        val gauge = gear("brass_depth_gauge")
        val levels = gauge.overrides.map { mapping ->
            val predicate = mapping.predicates.toList().single()
            check(predicate.property == ResourceLocation.withDefaultNamespace("custom_model_data"))
            predicate.value.toInt() to load(mapping.model)
        }
        check(levels.map { it.first } == listOf(1, 2, 3, 4, 6, 9, 13, 17, 33, PoolDepth.LIMIT + 1, PoolDepth.LIMIT + 2))
        check(levels.last().second.getMaterial("needle") == gauge.getMaterial("needle"))
        var previous = -Math.PI
        for (variant in listOf(gauge) + levels.dropLast(1).map { it.second }) {
            val texture = variant.getMaterial("needle").texture()
            val needle = checkNotNull(javaClass.getResourceAsStream("$assets/textures/${texture.path}.png")).use { ImageIO.read(it) }
            check(needle.width == 16 && needle.height == 16)
            // The needle's visible centre must rotate clockwise through every displayed range.
            var dx = .0
            var dy = .0
            for (y in 0..15) for (x in 0..15) if (needle.getRGB(x, y) ushr 24 != 0) {
                dx += x - 7.5
                dy += y - 7.5
            }
            val angle = atan2(dx, -dy)
            check(angle > previous && (dx != .0 || dy != .0)) { texture }
            previous = angle
        }
    }
}

/** Whistle and blaster share a centered grip with independent first- and third-person offsets. */
internal fun checkUtilityPoses(model: BlockModel) {
    for (context in listOf(ItemDisplayContext.FIRST_PERSON_LEFT_HAND, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
            ItemDisplayContext.THIRD_PERSON_LEFT_HAND, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)) {
        val view = model.transforms.getTransform(context)
        val first = context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
        check(view.rotation == Vector3f() && view.scale == Vector3f(if (first) .72f else .75f))
        check(view.translation == Vector3f(.0f, if (first) 1f / 16 else 2f / 16, 1f / 16))
    }
    val gui = model.transforms.getTransform(ItemDisplayContext.GUI)
    check(gui.rotation == Vector3f(25f, 135f, 0f) && gui.translation == Vector3f() && gui.scale == Vector3f(.74f))
}

internal fun checkFloatPoses(model: BlockModel) {
    for (c in ItemDisplayContext.entries) {
        val view = model.transforms.getTransform(c)
        when (c) {
            ItemDisplayContext.NONE -> check(view.rotation == Vector3f() && view.translation == Vector3f() && view.scale == Vector3f(1f))
            ItemDisplayContext.FIRST_PERSON_LEFT_HAND, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND ->
                check(view.rotation == Vector3f(12f, 25f, 0f) && view.translation == Vector3f(0f, 1f / 16, 0f) && view.scale == Vector3f(.52f))
            ItemDisplayContext.THIRD_PERSON_LEFT_HAND, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND ->
                check(view.rotation == Vector3f(25f, 0f, 0f) && view.translation == Vector3f(0f, 2f / 16, 0f) && view.scale == Vector3f(.6f))
            else -> Unit
        }
    }
    val gui = model.transforms.getTransform(ItemDisplayContext.GUI)
    check(gui.rotation == Vector3f(32f, 225f, 0f) && gui.scale == Vector3f(.7f))
}
