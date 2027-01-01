package net.omori_sunny.create_waterparked.client.flywheel

import com.simibubi.create.content.kinetics.base.KineticBlockEntityVisual
import com.simibubi.create.content.kinetics.base.RotatingInstance
import com.simibubi.create.foundation.render.AllInstanceTypes
import com.simibubi.create.foundation.utility.ServerSpeedProvider
import dev.engine_room.flywheel.api.instance.Instance
import dev.engine_room.flywheel.api.visual.DynamicVisual
import dev.engine_room.flywheel.api.visualization.VisualizationContext
import dev.engine_room.flywheel.lib.instance.SimpleInstanceType
import dev.engine_room.flywheel.lib.model.Models
import dev.engine_room.flywheel.lib.visual.SimpleDynamicVisual
import dev.ryanhcode.sable.Sable
import net.minecraft.client.Minecraft
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.roller.RollerContactBounds
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import net.omori_sunny.create_waterparked.content.roller.RollerHinge
import java.util.function.Consumer
import kotlin.math.abs

// six rollers bridging the two rails, laid out along the rails' length and spun about their own long axis in the block's local frame
class RollerConveyorVisual(
    ctx: VisualizationContext,
    be: RollerConveyorBlockEntity,
    partialTick: Float
) : KineticBlockEntityVisual<RollerConveyorBlockEntity>(ctx, be, partialTick), SimpleDynamicVisual {

    private val rollers = ArrayList<RotatingInstance>(ROLLER_COUNT)
    private val applied = arrayOfNulls<RollerConveyorSpin.Spin>(ROLLER_COUNT)
    private val facing = blockState.getValue(RollerConveyorBlock.HORIZONTAL_FACING)
    private val hingeShaft = if (blockState.getValue(RollerConveyorBlock.HINGE) == RollerHinge.Side.NONE) null
        else instancerProvider().instancer(AllInstanceTypes.ROTATING, Models.partial(ModPartialModels.ROLLER_SHAFT))
            .createInstance()
    private var lastHingeAngle = Float.NaN
    private var lastStubHidden = false
    private var stubDiag = ""

    init {
        try {
            // Both the block state and visual position are fixed for this Flywheel visual's lifetime.
            val instancer = instancerProvider().instancer(SPINDLE, Models.partial(ModPartialModels.ROLLER))
            val yaw = -facing.toYRot() * Mth.DEG_TO_RAD
            val corner = visualPosition
            repeat(ROLLER_COUNT) { slot ->
                val roller = instancer.createInstance()
                val offset = RollerConveyorSpin.rollerSlice(slot) - .5f
                roller.rotation.rotationY(yaw)
                roller.setPosition(corner.x + facing.stepX * offset,
                    corner.y + RollerConveyorSpin.ROLLER_CENTRE_Y - .5f, corner.z + facing.stepZ * offset)
                rollers.add(roller)
            }
            hingeShaft?.let { shaft ->
                shaft.rotation.rotationY(yaw)
                shaft.setPosition(corner.x.toFloat(), corner.y.toFloat(), corner.z.toFloat())
                    .setRotationAxis(facing.stepZ.toFloat(), 0f, -facing.stepX.toFloat())
                    .setRotationalSpeed(0f)
                    .setChanged()
                updateHinge()
            }
            updateSpin(partialTick)
        } catch (e: Throwable) {
            CreateWaterparked.LOGGER.error("[RollerConveyor] visual init failed", e)
        }
    }

    override fun update(partialTick: Float) {
        // Plot copies also need a client inventory tick. The shared clock deduplicates the two paths.
        blockEntity.mirrorTick()
        updateSpin(partialTick)
        if (hingeShaft != null) updateHinge()
    }

    override fun beginFrame(ctx: DynamicVisual.Context) {
        updateSpin(ctx.partialTick())
        if (hingeShaft != null) updateHinge()
    }

    override fun updateLight(partialTick: Float) {
        relight(if (hingeShaft == null) rollers else rollers + hingeShaft)
    }

    override fun _delete() {
        for (roller in rollers) roller.delete()
        hingeShaft?.delete()
    }

    override fun collectCrumblingInstances(consumer: Consumer<Instance?>) {
        for (roller in rollers) consumer.accept(roller)
        if (hingeShaft != null) consumer.accept(hingeShaft)
    }

    // Only numbers survive this frame: no deck, level, or entity is retained in the shared spin cache.
    internal class RiderScan {
        private val sampler = RollerTargetSampler()

        @Synchronized
        fun targets(
            blockEntity: RollerConveyorBlockEntity, head: RollerConveyorBlockEntity?, length: Int, selected: Int
        ): RollerTargets {
            val tick = Minecraft.getInstance().levelRenderer.ticks
            val rate = ServerSpeedProvider.get()
            val inventory = head?.deckInventory
            val drive = RollerConveyorSpin.driveSpeed(head ?: blockEntity, rate)
            val layout = blockEntity.index * 6 + blockEntity.deckFacing.ordinal
            return sampler.sample(tick, blockEntity, inventory, inventory?.renderRevision ?: 0, layout,
                rate, drive, length, selected) {
                RollerConveyorSpin.sampleLoads(blockEntity, inventory, rate, sampler)
                scanRiders(blockEntity, rate, length)
            }
        }

        private fun scanRiders(blockEntity: RollerConveyorBlockEntity, rate: Float, length: Int) {
            val world = blockEntity.level ?: return
            if (world !== Minecraft.getInstance().level) return
            val deck = blockEntity.blockPos
            val facing = blockEntity.deckFacing
            val pose = if (length == 1) Sable.HELPER.getContaining(world, deck)?.lastPose() else null
            val strip = RollerContactBounds.band(
                pose, deck, facing, length, RollerDeckFace.LOWER.surface - RIDER_REACH, RollerDeckFace.UPPER.surface + RIDER_REACH
            )
            for (entity in world.getEntitiesOfClass(Entity::class.java, strip)) {
                if (entity.isPassenger) continue
                val local = RollerContactBounds.local(pose, deck, entity.boundingBox)
                // a rider either stands on the top face with their feet or hangs on the underside with the far edge
                // of their own box, so both faces read off the one surface that is nearest, inside the same band
                val upper = abs(local.minY - RollerDeckFace.UPPER.surface)
                val lower = abs(local.maxY - RollerDeckFace.LOWER.surface)
                val carried = entity is Player || entity is InflatableBoat1x2Entity
                val band = if (carried && pose == null) 1.0 / 16 else RollerDeckFace.BAND
                if (minOf(upper, lower) > band) continue
                val face = if (upper <= lower) RollerDeckFace.UPPER else RollerDeckFace.LOWER
                // A carried hull's deltaMovement can be zero or oppose the drive. Its contact, not its
                // inertia, decides which rollers display the run's signed surface speed.
                val travel = if (carried || blockEntity.hingeAssembled() || blockEntity.kineticSpeed() != 0f) {
                    blockEntity.runDeckSpeed() * rate
                } else {
                    val velocity = pose?.transformNormalInverse(entity.deltaMovement) ?: entity.deltaMovement
                    (velocity.x * facing.stepX + velocity.z * facing.stepZ).toFloat()
                }
                val centre = if (pose == null) entity.position() else pose.transformPositionInverse(entity.position())
                val slice = 0.5 + (centre.x - deck.x - 0.5) * facing.stepX + (centre.z - deck.z - 0.5) * facing.stepZ
                sampler.rider(facing, local, slice, travel * face.lift.toFloat())
            }
        }
    }

    private fun updateSpin(partialTick: Float) {
        val ticks = Minecraft.getInstance().levelRenderer.ticks + partialTick.toDouble()
        val deck = RollerConveyorSpin.frame(blockEntity.blockPos, ticks)
        val targets = deck.targets(blockEntity, ticks)
        for (slot in rollers.indices) {
            val spin = deck.advance(slot, targets[slot], ticks)
            if (applied[slot] === spin) continue
            applied[slot] = spin
            rollers[slot].setRotationalSpeed(spin.phaseStep.toFloat()).setRotationOffset(spin.offset).setChanged()
        }
    }

    private fun updateHinge() {
        val shaft = hingeShaft ?: return
        val world = blockEntity.level
        val hidden = world == null || RollerConveyorSpin.hideStub(world, blockEntity.blockPos)
        reportStub(hidden)
        if (hidden != lastStubHidden) {
            shaft.setVisible(!hidden)
            shaft.setChanged()
            lastStubHidden = hidden
        }
        if (hidden) return
        val angle = RollerConveyorSpin.localHingeAngle(facing, hingeAngle())
        if (angle != lastHingeAngle) {
            shaft.setRotationOffset(angle).setChanged()
            lastHingeAngle = angle
        }
    }

    // temporary: names what hides the stub, so a run that still shows two shafts can be read from the log
    private fun reportStub(hidden: Boolean) {
        if (!stubDiagEnabled) return
        val world = blockEntity.level
        val line = "hinge=${blockState.getValue(RollerConveyorBlock.HINGE)} assembled=${blockEntity.hingeAssembled()} " +
            "plot=${RollerConveyorBlock.insideSubLevel(world, blockEntity.blockPos)} " +
            "sub=${world != null && Sable.HELPER.getContaining(world, blockEntity.blockPos) != null} hidden=$hidden"
        if (line == stubDiag) return
        stubDiag = line
        CreateWaterparked.LOGGER.debug("[roller stub] {} {}", blockEntity.blockPos, line)
    }

    // the controller owns the swing angle and syncs it to clients, so a segment reads it there and falls back to its own angle when that controller is not loaded
    private fun hingeAngle(): Float {
        if (blockEntity.isController) return blockEntity.hingeAngle
        val head = blockEntity.controllerPosition() ?: return blockEntity.hingeAngle
        val world = blockEntity.level ?: return blockEntity.hingeAngle
        if (!world.isLoaded(head)) return blockEntity.hingeAngle
        val controller = world.getBlockEntity(head) as? RollerConveyorBlockEntity ?: return blockEntity.hingeAngle
        return controller.hingeAngle
    }

    companion object {
        // off unless a run asks for it: the stub line costs two sub level lookups a frame per segment to build
        private val stubDiagEnabled = System.getProperty("createwaterparked.stubdiag", "false") == "true"
        private const val ROLLER_COUNT = RollerConveyorSpin.ROLLER_COUNT
        private const val RIDER_REACH = 1.0
        // Reuse Create's shaft layout and bounds. Only the spindle reads speed as phase units
        // per tick. The real hinge shaft still uses the ordinary rotating instance.
        private val SPINDLE = AllInstanceTypes.ROTATING.let { shaft ->
            SimpleInstanceType.builder<RotatingInstance>(::RotatingInstance)
                .layout(shaft.layout())
                .writer(shaft.writer())
                .cullShader(shaft.cullShader())
                .vertexShader(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "instance/roller.vert"))
                .build()
        }
    }
}
