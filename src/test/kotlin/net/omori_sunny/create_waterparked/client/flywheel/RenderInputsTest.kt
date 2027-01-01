package net.omori_sunny.create_waterparked.client.flywheel

import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideProfile
import kotlin.random.Random

object RenderInputsTest {
    @JvmStatic fun main(args: Array<String>) {
        val snapshot = RenderInputs()
        val sectors = WaterslideSectorConfig()
        repeat(80) { sectors.sectors.add(WaterslideSector(it, SectorMaterial.OPEN)) }
        val points = floatArrayOf(0f, 1f, 1f, 0f, 0f, -1f, -1f, 0f)
        val shape = checkNotNull(SlideProfile.of(points, FloatArray(8), FloatArray(8), ByteArray(4), 1.5f))
        fun revision(cfg: WaterslideSectorConfig? = sectors, profile: SlideProfile? = shape) = snapshot.record {
            add(4L)
            add(1.5f)
            token(BlockPos.ZERO)
            sectors(cfg)
            profile(profile)
        }
        var rev = revision()
        check(revision(sectors.copyOf()) == rev)
        repeat(500) { check(revision() == rev) }
        fun verifyChange() {
            val next = revision()
            check(next != rev && revision() == next)
            rev = next
        }
        sectors.sectors[17] = sectors.sectors[17].copy(widthDegrees = 13f)
        verifyChange()
        sectors.startAngle = -0f
        verifyChange()
        shape.anchors[5] = -.9f
        verifyChange()
        shape.inHandles!![2] = .12f
        verifyChange()
        shape.modes!![2] = SlideProfile.MODE_FREE
        verifyChange()
        check(revision(null, null) != rev)
        verifyChange()
        sectors.sectors.clear()
        verifyChange()
        val small = snapshot.record { token("screen"); add(1) }
        val large = snapshot.record { token("screen"); add(1); add(0); token(null) }
        check(small != large && snapshot.record { token("screen"); add(1) } != large)
        val before = revision()
        check(runCatching { snapshot.record { add(0); error("incomplete render pass") } }.isFailure)
        check(revision() != before)
        val first = snapshot.record { token("Aa") }
        check("Aa".hashCode() == "BB".hashCode() && snapshot.record { token("BB") } != first)
        handleEdits()
        modelKeys()
        region()
        println("PASS: exact tube input revisions, profile edits, failed captures and bounded connected rebuilds")
    }

    private fun handleEdits() {
        val inputs = RenderInputs()
        val owner = Any()
        var queries = 0
        fun capture(curve: Any, stamp: Long, first: Double, second: Double) = inputs.record {
            handleLengths(curve, stamp) { queries++; Couple.create(first, second) }
        }
        val initial = capture(owner, 10, 8.0, 10.0)
        repeat(3000) { check(capture(owner, 10, 8.0, 10.0) == initial) }
        check(queries == 1)
        check(capture(owner, 11, 8.0, 10.0) == initial && queries == 2)
        val modified = capture(owner, 12, 8.0, 10.01)
        check(modified != initial && queries == 3)
        val replaced = capture(Any(), 12, 8.0, 10.0)
        check(replaced != modified && queries == 4)
        check(inputs.record {} != replaced)
    }

    private fun modelKeys() {
        val config = WaterslideSectorConfig()
        config.sectors.add(WaterslideSector(1, SectorMaterial.OPEN))
        val profile = floatArrayOf(1f, 1.125f)
        fun key() = TubeModelKey(config, 1f, profile, 1f, true, .25f, 2)
        val original = key()
        val cache = hashMapOf(original to "original")
        profile[0] += 1f / 1024
        check(cache[key()] == "original")
        profile[0] += 1f / 1024
        check(key() !in cache)
        profile[0] = 1f
        val saved = config.copyOf()
        config.sectors.clear()
        check(key() !in cache && saved.sectors.size == 1)
        config.sectors.addAll(saved.sectors)
        check(cache[key()] == "original")
        check(original.copy(connected = false) !in cache && original.copy(border = 3) !in cache)
        check(original.copy(scale = 2f) !in cache && original.copy(radius = .5f) !in cache)
        check(original.copy(thickness = .125f) !in cache && original.copy(startAngle = 1f) !in cache)
        val a = TubeProfileKey(floatArrayOf(1f, 1f + 31f / 512f))
        val b = TubeProfileKey(floatArrayOf(1f + 1f / 512f, 1f))
        check(a.hashCode() == b.hashCode() && a != b)

        fun segment(a: FloatArray?, b: FloatArray?) =
            WaterslideTubeMesh.TubeSegmentFrame(Vec3.ZERO, Vec3(.0,.0,1.0),
                Vec3(.0,.0,1.0),Vec3(.0,.0,1.0),Vec3(1.0,.0,.0),Vec3(1.0,.0,.0),1f,2f,a,b)
        val start = FloatArray(SlideProfile.SAMPLES) { .8f+it*.002f }
        val end = FloatArray(SlideProfile.SAMPLES) { 1.2f-it*.002f }
        val frames = listOf(segment(start,end),segment(end,start),segment(start.copyOf(),end.copyOf()),
            segment(null,start),segment(start,null),segment(start,start),segment(null,null))
        val groups = tubeShapeGroups(frames)
        check(groups.values.map { it.toIntArray().toList() } ==
            listOf(listOf(0,2),listOf(1),listOf(3,4,5),listOf(6)))
        for ((wall,indices) in groups) for (index in indices) {
            val frame = frames[index]
            for (k in 0..4) for (angle in -5..360 step 3) {
                val t = k/4f
                val expected = SlideProfile.blendedMultiplierAt(frame.prevProfile,frame.currProfile,t,angle.toFloat())
                check((wall?.multiplier(angle.toFloat(),t) ?: 1f) == expected)
            }
        }
        val profileKey = checkNotNull(TubeWallProfile.of(start,end))
        val cached = original.copy(wall=profileKey)
        check(original.copy(wall=TubeWallProfile.of(end,start)) != cached)
        start[0] += .0001f
        check(original.copy(wall=TubeWallProfile.of(start,end)) != cached)
        check(profileKey.multiplier(0f,0f) == .8f)

        val random = Random(32435)
        repeat(90) {
            val shapes = List(8) { FloatArray(32) { random.nextFloat() * 2f } }
            val frames = List(random.nextInt(260)) {
                if (random.nextBoolean()) null else shapes.random(random).copyOf()
            }
            val expected = frames.indices.groupBy { i ->
                frames[i]?.let { SlideProfile.contentSignature(it) }
            }.values.toList()
            val actual = tubeShapeGroups(frames.map { segment(it,it) }).values.map { it.toIntArray().toList() }
            check(actual == expected)
        }
    }

    private fun region() {
        val chain = List(200) { BlockPos(it * 24 - 1200, it / 16, 0) }
        val links = chain.zipWithNext()
        val removed = BlockPos(10, 7, -35)
        val random = Random(919)
        repeat(40) {
            val edited = if (it % 2 == 0) setOf(chain[90]) else setOf(chain[90], chain[112])
            val affected = TubeEditRegion(edited)
            for ((a, b) in links.shuffled(random)) {
                if (random.nextBoolean()) affected.observe(a, b) else affected.observe(b, a)
            }
            affected.observe(removed, chain[90])
            check(affected.includes(removed))
            val endpoints = links.filter { affected.includes(it.first) || affected.includes(it.second) }
            val expected = links.filterIndexed { i, _ -> i in 88..91 || edited.size == 2 && i in 110..113 }
            check(endpoints == expected)
            check(!affected.includes(BlockPos(0, 0, 1)))
        }
    }
}
