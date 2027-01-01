package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.trains.track.BezierConnection
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.PhysicsSlideTrajectoryBuilder as Builder

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SlidePathCacheGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun slideTrajectoryCacheTracking(test: GameTestHelper) {
        val level = test.level
        val access = MainSlideSpaceAccess(level)
        val points = listOf(BlockPos(0, 1, 2), BlockPos(2, 1, 2), BlockPos(4, 1, 2), BlockPos(2, 1, 4))
        val (a, b, c, d) = points.map(test::absolutePos)
        val hosts = ArrayList<SlideAttachmentBlockEntity>()
        fun anchor(pos: BlockPos) = level.getBlockEntity(pos) as WaterslideAnchorBlockEntity
        fun center(pos: BlockPos) = Vec3.atCenterOf(pos).add(.0, 1.5, .0)
        fun place(pos: BlockPos) {
            test.setBlock(pos.below(), Blocks.STONE)
            test.setBlock(pos, ModBlocks.WATERSLIDE_ANCHOR)
        }
        fun connect(from: BlockPos, to: BlockPos): BezierConnection {
            val start = center(from)
            val end = center(to)
            val axis = end.subtract(start).normalize()
            val up = Vec3(0.0, 1.0, 0.0)
            val curve = BezierConnection(Couple.create(from, to), Couple.create(start, end),
                Couple.create(axis, axis.reverse()), Couple.create(up, up), true, false, WaterslideTrackMaterials.WATERSLIDE)
            fun install(pos: BlockPos, other: BlockPos, part: BezierConnection) {
                val data = AnchorPeerCurveDataAccess::class.java.cast(anchor(pos))
                data.`waterparked$anchorPeerCurves`()[other] = part
            }
            install(from, to, curve)
            install(to, from, curve.secondary())
            return curve
        }
        fun attach(from: BlockPos, to: BlockPos): SlideAttachmentBlockEntity {
            val type = ModSlideAttachments.SLIDE_ACCELERATOR
            val host = SlideAttachmentBlockEntity(a.above(1 + hosts.size), type.block.get().defaultBlockState())
            host.bind(SlideAttachmentEntry(type.id.toString(), from, to, type.site, .5f, 0f))
            host.setLevel(level)
            SlideAttachmentManager.register(host)
            hosts.add(host)
            return host
        }
        try {
            points.forEach(::place)
            val entry = connect(a, b)
            connect(b, c)
            val found = ArrayList<SlideAttachmentBlockEntity>()
            fun digest(toward: Boolean = true): Builder.TubeDigest {
                found.clear()
                return checkNotNull(Builder.tubeDigest(access, entry, toward, .2f, found))
            }
            val initial = digest()
            check(initial.endpoints == setOf(a.asLong(), b.asLong(), c.asLong()))
            check(digest().digest == initial.digest && digest(false).digest != initial.digest)

            // Register reverse-oriented hosts and an unrelated chord joining valid endpoints.
            val first = attach(b, a)
            val second = attach(c, b)
            val chord = attach(a, c)
            digest()
            check(found == listOf(first, second)) { "Unexpected hosts in forward path" }
            digest(false)
            check(found == listOf(second, first)) { "Unexpected hosts in reverse path" }
            fun ride() = checkNotNull(Builder.prepareBuild(access, entry, true, .2f,
                center(a).add(.4, .0, .0), Vec3(4.0, .0, .0), .5, .75, worldChecks = false)?.invoke())
            val plain = ride()
            chord.network = 5L
            chord.speed = 128f
            check(ride().samples == plain.samples) { "A chord outside the path accelerated the rider" }
            first.network = 6L
            first.speed = 128f
            val fast = ride()
            check(fast.samples.any { it.speed > plain.samples.maxOf { sample -> sample.speed } + 0.1 }) {
                "A reverse-oriented host on the entry edge did not accelerate the rider"
            }
            check(ride().samples == fast.samples) { "Repeated trajectory build changed" }

            // A wall edit can keep the same center line, frame count, and water generation.
            val before = digest().digest
            anchor(b).curveProfiles[c] = SlideProfile.circleFallback()
            val after = digest().digest
            check(before != after && digest().digest == after) { "Missed downstream profile edit" }
            anchor(b).curveProfiles.remove(c)
            check(digest().digest != after)

            connect(b, d)
            val branch = attach(b, d)
            val fork = digest()
            check(found.size == 2 && found.first() === first && found.last() !== chord)
            val choseC = c.asLong() in fork.endpoints
            check(choseC != (d.asLong() in fork.endpoints) && found.last() === if (choseC) second else branch)
            check(digest().digest == fork.digest)
        } finally {
            hosts.forEach(SlideAttachmentManager::unregister)
            points.forEach { test.setBlock(it, Blocks.AIR) }
        }
        test.succeed()
    }
}
