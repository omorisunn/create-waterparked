package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.trains.track.BezierConnection
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideSurfaceField
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Water

/** Exercise the same BE callbacks and world views used by the server Post scan. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SlideLifecycleGameTests {
    internal class Fixture(val test: GameTestHelper, val left: BlockPos = BlockPos(0, 2, 2),
                           val right: BlockPos = BlockPos(4, 1, 2)) {
        val level = test.level
        val a = test.absolutePos(left)
        val b = test.absolutePos(right)
        val main = SlideSpace.Main
        val access = MainSlideSpaceAccess(level)
        val space = Water.spaceKey(access)
        val key = SlideEdgeKey(space, a, b)
        fun anchor(pos: BlockPos) = level.getBlockEntity(pos) as WaterslideAnchorBlockEntity
        fun build() {
            for (pos in listOf(left, right)) {
                test.setBlock(pos.below(), Blocks.STONE)
                test.setBlock(pos, ModBlocks.WATERSLIDE_ANCHOR)
            }
            val start = Vec3.atCenterOf(a).add(.0, 1.5, .0)
            val end = Vec3.atCenterOf(b).add(.0, 1.5, .0)
            val up = Vec3(0.0, 1.0, 0.0)
            val axis = Vec3(1.0, 0.0, 0.0)
            val curve = BezierConnection(Couple.create(a, b), Couple.create(start, end),
                Couple.create(axis, axis.reverse()), Couple.create(up, up), true, false, WaterslideTrackMaterials.WATERSLIDE)
            fun put(pos: BlockPos, peer: BlockPos, connection: BezierConnection) {
                val data = AnchorPeerCurveDataAccess::class.java.cast(anchor(pos))
                data.`waterparked$anchorPeerCurves`()[peer] = connection
            }
            put(a, b, curve)
            put(b, a, curve.secondary())
        }
        fun remove() {
            test.setBlock(left, Blocks.AIR)
            test.setBlock(right, Blocks.AIR)
        }
        fun registered(): Set<BlockPos> {
            val anchors = SlideAnchorIndex.all(level, main)
            check(a in anchors && b in anchors) { "Missing new main-world slide anchor" }
            check(a in SlideAnchorIndex.allInBounds(level, main, AABB(a)))
            return anchors
        }
        fun absent() {
            val anchors = SlideAnchorIndex.all(level, main)
            check(a !in anchors && b !in anchors) { "Removed anchors are still indexed" }
            check(Water.field(key) == null && Water.fields(level).none { it.edge == key }) { "Removed edge is still published" }
        }
        // Other fixtures may supply water in this same space. In that case even dry
        // edges arrive via the shared worker. Never wait past an incorrect publication.
        fun awaitDry(remaining: Int = 60, ready: (Set<BlockPos>, Long) -> Unit) {
            val anchors = registered()
            val dry = Water.field(key)
            if (dry == null) {
                check(remaining > 0) { "Dry edge $key was not published within 60 ticks" }
                test.runAfterDelay(1) { awaitDry(remaining - 1, ready) }
                return
            }
            check(dry.wetSpans.isEmpty() && Water.frames(key).size >= 2)
            ready(anchors, dry.geometryRev)
        }
    }

    // A geometry revision belongs to the whole slide space. Run the baseline
    // without unrelated edits, then change a second slide at the exact refill.
    @JvmStatic
    @GameTest(template = "pool_test", batch = "slide_reload", timeoutTicks = 400)
    fun slideUnloadAndRebuild(test: GameTestHelper) = reload(test, null)

    @JvmStatic
    @GameTest(template = "current_basin", batch = "slide_reload_adjacent", timeoutTicks = 400)
    fun slideReloadBesideEdit(test: GameTestHelper) =
        reload(test, Fixture(test, BlockPos(2, 2, 12), BlockPos(6, 1, 12)))

    private fun reload(test: GameTestHelper, neighbor: Fixture?) = with(Fixture(test)) {
        fun awaitWet(initialAnchors: Set<BlockPos>, initialRevision: Long, frames: List<SlideCurveGeometry.Frame>) {
            val live = Water.field(key)
            if (live == null || live.wetSpans.isEmpty()) {
                test.runAfterDelay(1) { awaitWet(initialAnchors, initialRevision, frames) }
                return
            }
            if (neighbor == null) {
                check(live.geometryRev == initialRevision) { "Reload changed the unedited slide space revision" }
            } else {
                check(live.geometryRev > initialRevision) { "Second slide did not update the shared geometry" }
                val other = checkNotNull(Water.field(neighbor.key))
                check(other.geometryRev == live.geometryRev && other.wetSpans.isEmpty())
                check(neighbor.a !in initialAnchors && neighbor.b !in initialAnchors)
            }
            val after = Water.frames(key)
            check(frames.isNotEmpty() && frames.size == after.size)
            for (i in frames.indices) {
                val frame = frames[i]
                check(frame.copy(profile=null) == after[i].copy(profile=null) &&
                    frame.profile.contentEquals(after[i].profile)) { "Reload changed slide frame $i" }
            }
            remove()
            test.runAfterDelay(3) {
                absent()
                check(a in initialAnchors && b in initialAnchors)
                build()
                test.runAfterDelay(4) {
                    awaitDry { _, rebuiltRevision ->
                        check(rebuiltRevision > live.geometryRev) { "Rebuilt slide kept the removed layout revision" }
                        remove()
                        neighbor?.remove()
                        test.runAfterDelay(3) {
                            absent()
                            neighbor?.absent()
                            test.succeed()
                        }
                    }
                }
            }
        }
        test.runAfterDelay(2) {
            absent()
            build()
        }
        test.runAfterDelay(6) {
            awaitDry { initialAnchors, initialRevision ->
                val frames = Water.frames(key)
                val first = anchor(a)
                first.onChunkUnloaded()
                check(a !in SlideAnchorIndex.all(level, main))
                check(a in initialAnchors)
                first.onLoad()
                registered()
                neighbor?.build()
                first.refillWater()
                Water.refresh(level)
                test.runAfterDelay(2) { awaitWet(initialAnchors, initialRevision, frames) }
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "slide_publication", timeoutTicks = 400)
    fun slideDryPublication(test: GameTestHelper) = checkPublication(test, null)

    @JvmStatic
    @GameTest(template = "current_basin", batch = "slide_shared_publication", timeoutTicks = 400)
    fun slideDryBesideWet(test: GameTestHelper) =
        checkPublication(test, Fixture(test, BlockPos(2, 2, 12), BlockPos(6, 1, 12)))

    private fun checkPublication(test: GameTestHelper, control: Fixture?) = with(Fixture(test)) {
        fun otherSource() = SlideAnchorIndex.all(level, main).any { pos ->
            pos != a && pos != b && level.hasChunkAt(pos) &&
                (level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity)?.hasWater() == true
        }
        fun withDry(ready: (SlideSurfaceField) -> Unit) {
            if (Water.field(key) == null) {
                check(otherSource() && Water.hasPendingInput(level)) { "Dry publication must be synchronous without other sources" }
            }
            awaitDry { _, _ ->
                val field = checkNotNull(Water.field(key))
                check(field.wetSpans.isEmpty() && field.junctions.isEmpty() && field.exits.isEmpty())
                val legacy = checkNotNull(Water.field(access,a,b))
                check(legacy.segments.isEmpty() && legacy.exit == null)
                check(Water.fields(level).any { it === field } && Water.fields(space).any { it === field })
                if (control != null) {
                    check(checkNotNull(Water.field(control.key)).wetSpans.isNotEmpty())
                    check(Water.immersion(access) != null)
                } else if (Water.fields(space).none { it.wetSpans.isNotEmpty() || it.exits.isNotEmpty() }) {
                    check(Water.immersion(access) == null)
                }
                ready(field)
            }
        }
        fun fill() {
            anchor(a).refillWater()
            Water.refresh(level)
            check(Water.field(key) == null) { "A pending wet solve exposed an old dry field" }
        }
        fun awaitWet(before: SlideSurfaceField, repeat: Boolean) {
            val wet = Water.field(key)
            if (wet == null) {
                test.runAfterDelay(1) { awaitWet(before,repeat) }
                return
            }
            check(wet.generation > before.generation && wet.sourceRev > before.sourceRev)
            check(wet.geometryRev == before.geometryRev && wet.length == before.length)
            val shape = checkNotNull(Water.frozen(key))
            val fields = Water.fields(level)
            check(fields === Water.fields(level) && fields.any { it === wet })
            val legacy = checkNotNull(Water.field(access,a,b))
            check(legacy.segments.isNotEmpty() && legacy.exit != null)
            val middle = wet.length*.5
            val point = checkNotNull(Water.surface(wet,middle,.5)).surface
            val jet = wet.exits.single().flight
            check(jet.size >= 2) { "Expected a falling sheet at the open lip" }
            val falling = jet[1].position
            check(Water.contact(access,point,.12) != null && Water.jetFluid(access,falling,.12) != null)
            check(Water.immersion(access) != null)

            val inlet = anchor(a)
            val amount = inlet.waterAmount()
            check(amount > 0 && inlet.drainWater(amount) == amount)
            Water.refresh(level)
            // The old film and jet must disappear immediately, even while the worker
            // is recomputing the other wet edges in this space.
            fun checkWithdrawn() {
                check(fields.any { it === wet } && Water.fields(level).none { it === wet })
                check(Water.surface(wet,middle,.5) == null)
                check(Water.contact(access,point,.12) == null && Water.jetFluid(access,falling,.12) == null)
            }
            checkWithdrawn()
            if (control != null) check(Water.field(key) == null)
            if (Water.field(key) == null) check(Water.pendingEdge(key,level.gameTime,wet.geometryRev))
            withDry { after ->
                check(after.generation > wet.generation && after.sourceRev > wet.sourceRev)
                check(after.geometryRev == wet.geometryRev && after.length == wet.length)
                check(Water.frozen(key) === shape)
                check(Water.surface(after,middle,.5) == null)
                checkWithdrawn()
                if (repeat) {
                    fill()
                    test.runAfterDelay(1) { awaitWet(after,false) }
                } else {
                    remove()
                    control?.remove()
                    test.runAfterDelay(3) {
                        absent()
                        control?.absent()
                        test.succeed()
                    }
                }
            }
        }
        test.runAfterDelay(2) {
            build()
            control?.apply {
                build()
                anchor(a).refillWater()
            }
        }
        test.runAfterDelay(6) {
            withDry { initial ->
                fill()
                test.runAfterDelay(1) { awaitWet(initial,true) }
            }
        }
    }
}
