package net.omori_sunny.create_waterparked.client.flywheel

import dev.ryanhcode.sable.Sable
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import net.omori_sunny.create_waterparked.content.roller.RollerDeckInventory
import net.omori_sunny.create_waterparked.content.roller.RollerMomentum
import net.omori_sunny.create_waterparked.content.roller.RollerMomentumAccess
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Function
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.round

// one easing state per roller, since each roller rolls at the speed of the load resting on it
internal object RollerConveyorSpin {

    private const val EASE_TICKS = 4.0
    internal const val TICKS_PER_SECOND = 20
    private const val MAX_STEP_TICKS = 5.0
    private const val SPEED_EPSILON = 0.05f
    private const val IDLE_TICKS = 10 * TICKS_PER_SECOND
    private const val SWEEP_TICKS = 5 * TICKS_PER_SECOND
    private const val UNITS_PER_TURN = 1 shl 22
    private const val MAX_SHARED_LENGTH = 256 // Hard upper bound of deckMaxLength, also bounds client allocations.
    // A segment already supplies an immutable position. Reusing it and the factory avoids
    // allocating boxed longs and captured adapters in every visual's frame callback.
    private val decks = ConcurrentHashMap<BlockPos, Deck>()
    private val createDeck = Function<BlockPos, Deck> { Deck() }
    @Volatile
    private var nextSweep = Double.NaN

    fun clear() {
        decks.clear()
        nextSweep = Double.NaN
    }

    // shared between the flywheel visual and the plain renderer fallback, so both draw one layout and one speed
    internal const val ROLLER_COUNT = 6
    internal const val MIN_ROLLER_OFFSET = 4f / 3f
    internal const val ROLLER_PITCH = 8f / 3f
    internal const val BLOCK_LENGTH = 16.0
    internal const val ROLLER_CENTRE_Y = 2f / 16f
    // One turn still advances seven texels of tread. The eight flats keep the gaps nearly constant.
    internal const val SPINDLE_FACES = 8
    internal const val SPINDLE_SIDE = .875
    internal val ROLL_SPEED_PER_BLOCK = (TICKS_PER_SECOND * BLOCK_LENGTH * 360 / (SPINDLE_FACES * SPINDLE_SIDE)).toFloat()

    internal fun rollerSlice(slot: Int): Float =
        ((MIN_ROLLER_OFFSET + slot * ROLLER_PITCH) / BLOCK_LENGTH).toFloat()

    // Neighbours in each pair present a corner and a flat together. Modulo the 45° facet pitch
    // the six phases are spaced by 7.5°. Whole facets also stagger the highlights in the texture.
    internal fun rollerPhase(slot: Int): Float = (slot / 2) * 97.5f + (slot % 2) * 67.5f

    // The physical hinge rotates around positive world X or Z, but both meshes turn about local X.
    internal fun localHingeAngle(facing: Direction, angle: Float): Float =
        (facing.stepZ - facing.stepX) * angle

    // World coordinates can legitimately exceed a million blocks. Only a real plot has a separate shaft.
    internal fun hideStub(world: Level, pos: BlockPos): Boolean = world !is PonderLevel &&
        (RollerConveyorBlock.insideSubLevel(world, pos) || Sable.HELPER.getContaining(world, pos) != null)

    // Shaft-driven rollers keep turning without a rider. Free rollers respond to contact alone.
    internal fun driveSpeed(head: RollerConveyorBlockEntity, rate: Float): Float {
        if (head.kineticSpeed() == 0f && !head.hingeAssembled()) return 0f
        val limit = RollerMomentum.speedLimit()
        return head.runDeckSpeed().coerceIn(-limit, limit) * rate
    }

    internal fun sampleLoads(
        be: RollerConveyorBlockEntity, inventory: RollerDeckInventory?, rate: Float, targets: RollerTargetSampler
    ) {
        if (inventory == null) return
        for (transported in inventory.transportedItems) {
            val local = transported.beltPosition - be.index
            // Read the same displacement that is interpolated for drawing. It already contains
            // gravity, speed limits, queue spacing and holds at a press or a blocked exit.
            val step = transported.beltPosition - transported.prevBeltPosition
            if (step == 0f) continue
            val face = RollerDeckFace.ofLane((transported as RollerMomentumAccess).`waterparked$deckLane`())
            targets.load(local, step * rate, face == RollerDeckFace.LOWER)
        }
    }

    // Each fresh speed is anchored to the last drawn angle. An integer phase per tick keeps
    // both renderers precise even when the global clock has accumulated millions of ticks.
    class Spin(val speed: Float, angle: Double, ticks: Double) {
        // Round onto the same grid the Flywheel float instance field can represent.
        val phaseStep = round(speed * (UNITS_PER_TURN / (360.0 * TICKS_PER_SECOND))).toFloat().toInt()
        val offset = wrap(angle - motion(ticks))

        fun angleAt(ticks: Double): Float = wrap(offset + motion(ticks))

        // Same low bits as roller.vert for either direction, including integer overflow.
        private fun motion(ticks: Double): Double {
            val whole = ticks.toInt()
            val phase = (whole * phaseStep) and (UNITS_PER_TURN - 1)
            return (phase + (ticks - whole) * phaseStep) * (360.0 / UNITS_PER_TURN)
        }
    }

    private class State(phase: Float) {
        var spin = Spin(0f, phase.toDouble(), 0.0)
        var time = Double.NaN
    }

    internal class Deck {
        private val riders by lazy { RollerConveyorVisual.RiderScan() }
        private val states = Array(ROLLER_COUNT) { State(rollerPhase(it)) }
        @Volatile
        var lastUsed = 0.0

        fun targets(be: RollerConveyorBlockEntity, ticks: Double): RollerTargets {
            val head = be.deckController()
            // Tilted runs need each segment's projected band. Partial client views and unloaded
            // controllers also keep their own sample until the complete row is known.
            if (head == null || head.deckLength !in 2..MAX_SHARED_LENGTH || be.deckLength != head.deckLength ||
                head.index != 0 || be.index !in 0 until head.deckLength || be.deckFacing != head.deckFacing ||
                head.hingeAssembled() || head.plotPose() != null)
                return riders.targets(be, head, 1, 0)
            val owner = if (be === head) this else frame(head.blockPos, ticks)
            return owner.riders.targets(head, head, head.deckLength, be.index)
        }

        fun advance(slot: Int, target: Float, ticks: Double): Spin = states[slot].advance(target, ticks)
    }

    // Resolve the six easing states together. No map lookup, sweep or volatile write per spindle.
    fun frame(pos: BlockPos, ticks: Double): Deck {
        val deck = decks.computeIfAbsent(pos.immutable(), createDeck)
        deck.lastUsed = ticks
        sweep(ticks)
        return deck
    }

    private fun State.advance(target: Float, ticks: Double): Spin = synchronized(this) {
        val last = time
        if (ticks == last) return spin
        time = ticks
        if (last.isNaN()) return spin
        val elapsed = ticks - last
        val previous = spin.speed
        // Steady rollers need neither per-frame integration nor instance uploads.
        if (previous == target && (previous == 0f || elapsed >= 0.0 && elapsed <= MAX_STEP_TICKS)) return spin

        // After a clock reset, anchor to the visible orientation without advancing it.
        val step = elapsed.coerceIn(0.0, MAX_STEP_TICKS)
        var speed = previous + (target - previous) * (1.0 - exp(-step / EASE_TICKS)).toFloat()
        if (step > 0.0 && abs(target - speed) < SPEED_EPSILON) speed = target
        val angle = spin.angleAt(last) + (previous + speed) * .5 * step / TICKS_PER_SECOND
        spin = Spin(speed, angle, ticks)
        spin
    }

    // a deck that has not been drawn for a while drops its easing states, so removed decks leave nothing behind
    private fun sweep(ticks: Double) {
        if (!nextSweep.isNaN() && ticks < nextSweep && nextSweep - ticks < SWEEP_TICKS * 2) return
        nextSweep = ticks + SWEEP_TICKS
        for ((key, deck) in decks) {
            if (abs(ticks - deck.lastUsed) <= IDLE_TICKS) continue
            decks.remove(key, deck)
        }
    }

    private fun wrap(degrees: Double): Float {
        val wrapped = degrees % 360.0
        return (if (wrapped < 0.0) wrapped + 360.0 else wrapped).toFloat()
    }
}
