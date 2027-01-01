package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import com.simibubi.create.content.trains.track.BezierConnection
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollOptionBehaviour
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.compat.ragdoll.*
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorAttachment
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorMode
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Water
import org.joml.Matrix3d

/** Only the trailing limb's pose is synthetic. The slide, motor, live binding,
 * swept guard, panel triangles and door tick all use the production paths. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object MechanicalDoorGameTests {
    @JvmStatic
    @GameTest(template = "pool_test", batch = "door_drive")
    fun sidewaysDoorWaitsForArm(test: GameTestHelper) = guard(test, MechanicalDoorMode.SLIDE, 64)

    @JvmStatic
    @GameTest(template = "pool_test", batch = "door_drive")
    fun verticalDoorWaitsForArm(test: GameTestHelper) = guard(test, MechanicalDoorMode.LIFT, 128)

    @JvmStatic
    @GameTest(template = "pool_test", batch = "door_drive")
    fun irisWaitsForArm(test: GameTestHelper) = guard(test, MechanicalDoorMode.APERTURE, 256)

    private fun guard(test: GameTestHelper, mode: MechanicalDoorMode, rpm: Int) {
        val level = test.level
        val access = MainSlideSpaceAccess(level)
        val start = BlockPos(0, 1, 3)
        fun anchor(pos: BlockPos): WaterslideAnchorBlockEntity {
            test.setBlock(pos.below(), Blocks.STONE)
            test.setBlock(pos, ModBlocks.WATERSLIDE_ANCHOR)
            return test.getBlockEntity(pos)
        }
        val first = anchor(start)
        val last = anchor(start.east(4))
        val a = first.blockPos
        val b = last.blockPos
        val entry = first.resolvedSlideCenter(first.rawSlideLift())
        val exit = last.resolvedSlideCenter(last.rawSlideLift())
        val x = Vec3(1.0,.0,.0)
        val y = Vec3(.0,1.0,.0)
        val z = Vec3(.0,.0,1.0)
        val curve = BezierConnection(Couple.create(a,b), Couple.create(entry,exit),
            Couple.create(x,x.reverse()), Couple.create(y,y), true, false, WaterslideTrackMaterials.WATERSLIDE)
        fun install(anchor: WaterslideAnchorBlockEntity, peer: BlockPos, connection: BezierConnection) {
            AnchorPeerCurveDataAccess::class.java.cast(anchor).`waterparked$anchorPeerCurves`()[peer] = connection
        }
        install(first,b,curve)
        install(last,a,curve.secondary())
        val key = SlideEdgeKey(Water.spaceKey(access),a,b)
        val pos = BlockPos(2,2,1)
        val type = ModSlideAttachments.MECHANICAL_DOOR
        test.setBlock(pos,type.block.get().defaultBlockState().setValue(AXIS,Direction.Axis.Y))
        val host = test.getBlockEntity<SlideAttachmentBlockEntity>(pos)
        fun mount(t: Float) {
            host.bind(SlideAttachmentEntry(type.id.toString(),a,b,type.site,t,270f))
            host.getBehaviour(ScrollOptionBehaviour.TYPE)!!.value = mode.ordinal
        }
        mount(.5f)
        fun opening() = host.entry!!.data.getFloat(MechanicalDoorAttachment.TAG_OPEN)
        check(opening() == 0f)
        test.setBlock(pos.below(), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, Direction.UP))
        val motor = test.getBlockEntity<CreativeMotorBlockEntity>(pos.below())
        motor.generatedSpeed.setValue(rpm)

        val bindings = RagdollDoors()
        val arm = AABB(-.125,-.3125,-.125,.125,.3125,.125)
        val hull = RagdollHull()
        val centre = entry.lerp(exit,.5)
        fun edge() = GuideEdge(access,checkNotNull(Water.frozen(key)),checkNotNull(Water.field(key)).geometryRev)
        fun armTouches(offset: Double): Boolean {
            val edge = edge()
            val gates = bindings.refresh(edge)
            check(gates.size == 1)
            val pose = PartPose(centre.add(offset,.0,.0),x,y,z)
            check(hull.begin(pose,x.scale(8.0),Vec3.ZERO,.025,5.0,Matrix3d().scaling(30.0)))
            hull.sweep(RagdollWall(edge.shape,.125),arm,gates)
            return hull.impulse.solve()
        }
        // No passenger and no torso trigger. Only the limb can hold this door.
        test.runAfterDelay(24) {
            check(host.speed == rpm.toFloat() && opening() == 1f)
            check(host.entry!!.data.getInt(MechanicalDoorAttachment.TAG_MODE) == mode.ordinal)
            check(!armTouches(-.2)) { "open $mode blocked an arm" }
            motor.generatedSpeed.setValue(-rpm)
        }
        for (tick in 25L..33L) test.runAfterDelay(tick) {
            check(host.speed == -rpm.toFloat() && opening() == 1f) { "$mode closed on an arm at $tick" }
            check(!armTouches(-.2))
        }
        for (tick in 34L..35L) test.runAfterDelay(tick) {
            check(!armTouches(1.0))
            check(opening() == 1f) { "$mode lost clearance at $tick" }
        }
        test.runAfterDelay(37) {
            check(opening() < 1f) { "$mode still held after the arm cleared" }
        }
        test.runAfterDelay(49) {
            check(opening() == 0f && armTouches(-.2)) { "closed $mode did not stop an arm" }
            val edge = edge()
            val old = bindings.refresh(edge).single()
            mount(.82f)
            check(bindings.refresh(edge).single() !== old)
            check(!armTouches(-.2)) { "rebound door left a barrier at its old location" }
            test.setBlock(pos,Blocks.AIR)
            check(bindings.refresh(edge).isEmpty())
            test.succeed()
        }
    }
}
