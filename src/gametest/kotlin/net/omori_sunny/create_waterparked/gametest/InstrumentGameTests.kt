package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.trains.track.BezierConnection
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.content.attachment.station.*
import net.omori_sunny.create_waterparked.content.attachment.station.Instrument.*
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.physics.*
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object InstrumentGameTests {
    internal class Lane(val test: GameTestHelper) {
        val level = test.level
        val access = MainSlideSpaceAccess(level)
        val rider = test.makeMockPlayer(GameType.SURVIVAL)
        val start = BlockPos(0, 1, 2)
        val a = test.absolutePos(start)
        val b = a.east(4)
        val key = SlideEdgeKey(ServerWaterSimulation.spaceKey(access), a, b)
        val field = SlideSurfaceField(key, 4.0, 7L, emptyList())
        val view = SlideFlowReadView { if (it == key) field else null }
        private val hosts = ArrayList<SlideAttachmentBlockEntity>()
        private val old = SlideAttachmentManager.arcAt

        init {
            for (pos in listOf(start, start.east(4))) {
                test.setBlock(pos.below(), Blocks.STONE)
                test.setBlock(pos, ModBlocks.WATERSLIDE_ANCHOR)
            }
            val x = Vec3(1.0, .0, .0)
            val y = Vec3(.0, 1.0, .0)
            val top = a.center.add(.0, 1.5, .0)
            val curve = BezierConnection(Couple.create(a, b), Couple.create(top, top.add(x.scale(4.0))),
                Couple.create(x, x.reverse()), Couple.create(y, y), true, false, WaterslideTrackMaterials.WATERSLIDE)
            fun anchors(p: BlockPos) = (level.getBlockEntity(p) as AnchorPeerCurveDataAccess).`waterparked$anchorPeerCurves`()
            anchors(a)[b] = curve
            anchors(b)[a] = curve.secondary()
            SlideAttachmentManager.arcAt = { edge, t -> if (edge == key) t * 4.0 else old?.invoke(edge, t) }
        }

        fun add(kind: Instrument, x: Int, t: Float = .5f, z: Int = -1): SlideAttachmentBlockEntity =
            add(ModSlideAttachments.instruments.getValue(kind),x,t,z)

        fun add(type: SlideAttachmentType, x: Int, t: Float = .5f, z: Int = -1): SlideAttachmentBlockEntity {
            val pos = start.offset(x, 1, z)
            test.setBlock(pos, type.block.get())
            val host = test.getBlockEntity(pos) as SlideAttachmentBlockEntity
            host.bind(SlideAttachmentEntry(type.id.toString(), a, b, type.site, t, 270f))
            hosts.add(host)
            return host
        }

        fun sample(s: Double, time: Double = .0) = SlideSample(time, a.center.add(s, 1.5, .0), a.center.add(s, 1.5, .0),
            Vec3(1.0, .0, .0), Vec3(.0, 1.0, .0), 1.5f, 16.0, flowEdge = key, arc = s, flowGeneration = 7L)

        fun commit(from: Double, to: Double, subject: Entity = rider, scale: Double = 1.0, gen: Long = 7L) {
            val path = SlideTrajectory(listOf(sample(from), sample(to, .1).copy(flowGeneration = gen)),
                SlideEndReason.EXITED, true)
            StationPass.commit(access, subject, path, .0, path.duration, scale, view)
        }

        fun close() {
            SlideAttachmentManager.arcAt = old
            for (host in hosts) {
                host.network = null
                host.speed = 0f
                SlideAttachmentManager.unregister(host)
            }
        }

        fun press(host: SlideAttachmentBlockEntity) {
            val pos = host.blockPos
            val hit = BlockHitResult(pos.center, Direction.WEST, pos, false)
            check(host.blockState.useWithoutItem(level, rider, hit).consumesAction()) { "Expected host.blockState.useWithoutItem(level, rider, hit).consumesAction()" }
        }
    }

    private val SlideAttachmentBlockEntity.station get() = attachment() as SlideInstrument
    private val SlideAttachmentBlockEntity.high get() = blockState.getValue(SlideAttachmentBlock.POWERED)
    private fun lane(test: GameTestHelper, exercise: Lane.() -> Unit) {
        val lane = Lane(test)
        try { lane.exercise() } finally { lane.close() }
        test.succeed()
    }

    @GameTest(template = "pool_test", batch = "instruments")
    @JvmStatic fun measuredPassage(test: GameTestHelper) = lane(test) {
        val speed = add(SPEED, 1)
        val divider = add(DIVIDER, 2)
        val bell = add(BELL, 3)
        check(StationPass.limit(access, sample(.0), sample(4.0), view) == 1.0) { "Expected StationPass.limit(access, sample(.0), sample(4.0), view) == 1.0" }
        check(!speed.high && divider.station.comparator == 0) { "Expected !speed.high && divider.station.comparator == 0" }
        commit(.5, 3.0, gen = 8)
        commit(.5, 1.9)
        check(!speed.high && divider.station.comparator == 0 && !bell.high) { "Expected !speed.high && divider.station.comparator == 0 && !bell.high" }
        commit(1.9, 2.0, scale = .5)
        commit(2.0, 2.0)
        commit(2.0, 4.0)
        check(!speed.high && speed.station.display == "8.0" && bell.high) { "Expected !speed.high && speed.station.display == '8.0' && bell.high" }
        check(!divider.high && divider.station.comparator == 1) { "Expected !divider.high && divider.station.comparator == 1" }
        check(speed.blockState.getAnalogOutputSignal(level, speed.blockPos) == 4) { "Expected speed.blockState.getAnalogOutputSignal(level, speed.blockPos) == 4" }
        check(speed.blockState.hasAnalogOutputSignal() && !bell.blockState.hasAnalogOutputSignal()) { "Expected speed.blockState.hasAnalogOutputSignal() && !bell.blockState.hasAnalogOutputSignal()" }
        val tag = divider.saveWithFullMetadata(level.registryAccess())
        divider.loadWithComponents(tag, level.registryAccess())
        check(divider.station.comparator == 1) { "Expected divider.station.comparator == 1" }
        commit(4.0, .0)
        check(speed.high && speed.station.display == "16.0" && divider.high && divider.station.comparator == 0) { "Expected speed.high && speed.station.display == '16.0' && divider.high && divider.station.comparator == 0" }
        check(level.getSignal(speed.blockPos, Direction.UP) == 15) { "Expected level.getSignal(speed.blockPos, Direction.UP) == 15" }
        press(divider)
        check(!divider.high && divider.entry!!.data.getInt(SlideInstrument.SETTING) == 3) { "Expected !divider.high && divider.entry!!.data.getInt(SlideInstrument.SETTING) == 3" }
        rider.isShiftKeyDown = true
        press(divider)
        check(divider.entry!!.data.getInt(SlideInstrument.SETTING) == 2) { "Expected divider.entry!!.data.getInt(SlideInstrument.SETTING) == 2" }
        // Goggle formatting calls the client font renderer. Test the values used by
        // the link, the comparator and the goggles without loading client classes.
        val data = speed.saveWithFullMetadata(level.registryAccess()).getCompound("Data")
        check(data.getInt(SlideInstrument.READING) == 160) { "The last measured speed was lost on save" }
    }

    @GameTest(template = "pool_test", batch = "instruments")
    @JvmStatic fun brakeAndFilter(test: GameTestHelper) = lane(test) {
        val brake = add(BRAKE, 1)
        val sensor = add(MANIFEST, 3)
        val timer = add(DISPATCH, 2)
        fun limit() = StationPass.limit(access, sample(1.0), sample(3.0), view)
        check(limit() == 1.0) { "Expected limit() == 1.0" }
        brake.network = 317L
        brake.speed = 64f
        check(limit() == .5) { "Expected limit() == .5" }
        brake.speed = -64f
        check(limit() == .5) { "Expected limit() == .5" }
        brake.station.serverTick(level, brake)
        check(brake.station.display == "50") { "Expected brake.station.display == '50'" }
        commit(.0, 4.0)
        check(!sensor.high && timer.high) { "Expected !sensor.high && timer.high" }
        val hull = checkNotNull(ModEntityTypes.INFLATABLE_BOAT_2X2.create(level))
        hull.setPos(a.center.add(1.0, 2.0, 1.0))
        press(sensor) // empty rafts
        commit(.0, 4.0, hull)
        check(sensor.high && sensor.station.comparator == 0) { "Expected sensor.high && sensor.station.comparator == 0" }
        press(sensor) // occupied rafts
        check(!sensor.high) { "Expected !sensor.high" }
        commit(.0, 4.0, hull)
        check(!sensor.high) { "Expected !sensor.high" }
        check(rider.startRiding(hull, true)) { "Expected rider.startRiding(hull, true)" }
        commit(4.0, .0, hull)
        check(sensor.high && sensor.station.comparator == 1) { "Expected sensor.high && sensor.station.comparator == 1" }
        rider.stopRiding()
        hull.discard()
        brake.network = null
        check(limit() == 1.0) { "Expected limit() == 1.0" }
        // With either endpoint gone a retained arc sample cannot retrigger the line.
        test.setBlock(start.east(4), Blocks.AIR)
        timer.tick()
        check(!timer.high) { "Expected !timer.high" }
        commit(4.0, .0)
        check(!timer.high) { "Expected !timer.high" }
    }
}
