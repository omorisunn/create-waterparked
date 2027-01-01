package net.omori_sunny.create_waterparked.content.roller

import com.simibubi.create.content.kinetics.belt.behaviour.BeltProcessingBehaviour
import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour.TransportedResult
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.logistics.box.PackageItem
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import dev.ryanhcode.sable.Sable
import it.unimi.dsi.fastutil.ints.IntOpenHashSet
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.ByteTag
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.IntArrayTag
import net.minecraft.nbt.IntTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.BlockTags
import net.minecraft.util.Mth
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.RollerPayloadTrace
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.game.cargo.spawnCargo
import net.omori_sunny.create_waterparked.game.physics.BeltSlideFeeder
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal class RaftRetry(val loadId: Int, val forward: Boolean, val until: Long) {
    fun holds(id: Int, direction: Boolean, now: Long) = id == loadId && direction == forward && now < until
}

// the deck's own item list: a level run carries its loads at its own speed, gravity adds to that off level, and coming level drops it
class RollerDeckInventory(var deck: RollerConveyorBlockEntity) {

    val transportedItems: MutableList<TransportedItemStack> = ArrayList()
    private val toInsert: MutableList<TransportedItemStack> = ArrayList()
    private val toRemove: MutableList<TransportedItemStack> = ArrayList()
    var lazyClientItem: TransportedItemStack? = null
    var positiveOrder: Boolean = true
    private var stepTrace = ""
    // the last tick a step row was printed for each side and lane, so the step line cannot flood the log
    private val stepMarks = arrayOf(LongArray(LOWER_LANE + 1), LongArray(LOWER_LANE + 1))
    private var endTrace = ""
    private var backTrace = ""
    // the id every load answers to across keyframes, carried in the run's own tag so two loads of the same kind
    // can never answer for each other
    private val loadIds = IdentityHashMap<TransportedItemStack, Int>()
    internal val trackedLoadCount: Int get() = loadIds.size
    internal fun trackedLoadId(load: TransportedItemStack): Int = loadIds[load] ?: 0
    private var nextLoadId = 1
    // WS68: every diagnostic line on this route hangs off one switch, so a run started with
    // -Dcreatewaterparked.pathdiag=true turns the load lines on; without it the routes stay quiet
    private val pathDiagnostics = System.getProperty("createwaterparked.pathdiag", "false") == "true"
    // An authoritative replacement can arrive after this client tick's first frame.
    internal var renderRevision = 0
        private set
    private val clock = RollerStepClock()
    internal val loadSampleTick: Long get() = clock.sourceTick
    // A load may meet several controllers during one server tick. Keep those receipts
    // local to the handoff tick. Create's external lock would also persist into saves.
    private var handoffTick = Long.MIN_VALUE
    private var handoffs: IdentityHashMap<TransportedItemStack, Boolean>? = null
    private var neighbours: RollerNeighbours<TransportedItemStack>? = null
    private var raftRetry: RaftRetry? = null
    // Once the chunk is dirty, movement needs no further storage work until its next save.
    private var trackMotion = true

    fun tick() {
        val world = deck.level ?: return
        val count = clock.steps(world.gameTime, world.isClientSide)
        if (count > 0 && world.isClientSide) renderRevision++
        repeat(count) { step() }
    }

    private fun flushPending(): Boolean {
        if (toInsert.isEmpty() && toRemove.isEmpty()) return false
        toInsert.forEach(::insert)
        toInsert.clear()
        if (toRemove.isNotEmpty()) {
            transportedItems.removeAll(toRemove)
            toRemove.forEach(loadIds::remove)
            toRemove.clear()
        }
        return true
    }

    private fun step() {
        lazyClientItem?.let { if (it.locked) lazyClientItem = null else it.locked = true }

        if (flushPending()) deck.notifyUpdate()
        val speed = deck.directionAwareTravelSpeed
        if (speed != 0f) {
            val positive = speed > 0f
            if (positiveOrder != positive) {
                positiveOrder = positive
                transportedItems.reverse()
                deck.notifyUpdate()
            }
        }
        advance(speed)
        clearHandoffs()
    }

    private fun recordHandoff(load: TransportedItemStack, tick: Long) {
        if (handoffTick != tick) clearHandoffs()
        handoffTick = tick
        val moved = handoffs ?: IdentityHashMap<TransportedItemStack, Boolean>(2).also { handoffs = it }
        moved[load] = true
    }

    private fun clearHandoffs() {
        if (handoffTick == Long.MIN_VALUE) return
        handoffTick = Long.MIN_VALUE
        // Reuse the small receipt table for capped rows. Release larger ones after a rebuild.
        if ((handoffs?.size ?: 0) > 8) handoffs = null else handoffs?.clear()
    }

    fun canInsertAt(segment: Int): Boolean =
        canInsertAtFromSide(segment, RollerDeckFace.UPPER.side, RollerDeckFace.UPPER.lane)

    // the lane a load on the given face rides in, so callers never spell the two faces out
    fun faceOf(transported: TransportedItemStack): RollerDeckFace = RollerDeckFace.ofLane(laneOf(transported))

    fun canInsertAtFromSide(segment: Int, side: Direction, lane: Int = UPPER_LANE): Boolean =
        canInsertAtFromSide(segment, side, lane, ItemStack.EMPTY)

    internal fun canInsertAtFromSide(segment: Int, side: Direction, lane: Int, stack: ItemStack): Boolean {
        if (deck.movementFacing == side.opposite) return false
        return hasRoom(lane, inletOffset(segment, side), stack)
    }

    // The shaft may have reversed since the previous inventory tick. Use its
    // current direction for both the reservation and the actual insertion.
    internal fun inletOffset(segment: Int, side: Direction): Float {
        val speed = deck.directionAwareTravelSpeed
        if (side.axis == deck.deckFacing.axis) return if (speed < 0f) segment + 1f else segment.toFloat()
        return segment + .5f - Math.signum(speed) / 16f
    }

    // A hopper, a crossing line and a dropped stack compete for the same
    // space. An inlet becomes free when a load has travelled clear, even
    // backwards, irrespective of where that load originally came from.
    private fun hasRoom(lane: Int, offset: Float, stack: ItemStack): Boolean {
        if (!offset.isFinite() || offset < 0f || offset > deck.deckLength) return false
        val hull = stack.item is InflatableBoat1x2Item
        val range = reach(hull)
        fun occupies(load: TransportedItemStack): Boolean {
            val distance = abs(load.beltPosition - offset)
            return distance < range && (distance < 1f || distance < spacing(hull, load)) && laneOf(load) == lane &&
                !load.stack.isEmpty && !toRemove.contains(load)
        }
        // Check the nearest end first, or the expected cell in a full queue.
        // This hint can reject an offer, never accept it. Both faces, pending
        // loads and any out-of-order processing results still get a full scan.
        val count = transportedItems.size
        if (count > 1 && (count == deck.deckLength || offset < 1f || offset >= deck.deckLength - 1f)) {
            val slot = min(offset.toInt(), count - 1)
            val index = if (positiveOrder) count - 1 - slot else slot
            if (occupies(transportedItems[index])) return false
        }
        if (transportedItems.any(::occupies) || toInsert.any(::occupies)) return false

        // A hopper beside a controller seam can place a stack across a neighbouring hull.
        // Only inspect joined controllers within reach, without creating inventories.
        fun clear(forward: Boolean, margin: Float): Boolean {
            if (margin >= range) return true
            val neighbour = joinedDeck(deck, forward)
                ?: return !hull || margin >= HULL_STOP || !solidStop(deck, forward)
            return entryRoom(neighbour, forward, lane, hull, -margin) >= -margin
        }
        return clear(false, offset) && clear(true, deck.deckLength - offset)
    }

    internal fun insertFromHandler(segment: Int, stack: ItemStack, simulate: Boolean): ItemStack {
        val offset = inletOffset(segment, Direction.UP)
        if (!hasRoom(UPPER_LANE, offset, stack)) return stack
        return offerStack(stack, simulate) { count ->
            enqueue(RollerDeckFace.UPPER, segment, stack.copyWithCount(count), Direction.UP, offset, false)
        }
    }

    // A caller can supply more than one legal stack. Reserve just one slot and
    // leave the rest with the source, also when a Create input is simulating.
    internal inline fun offerStack(stack: ItemStack, simulate: Boolean, accept: (Int) -> Unit): ItemStack {
        val count = minOf(stack.count, stack.maxStackSize)
        if (count <= 0) return stack
        val remainder = if (stack.count > count) stack.copyWithCount(stack.count - count) else ItemStack.EMPTY
        if (!simulate) accept(count)
        return remainder
    }

    fun addItem(newStack: TransportedItemStack) {
        toInsert.add(newStack)
        traceLoad("in", newStack, "")
    }

    // one insertion path for both faces, so the lower lane is the upper one mirrored through the deck
    @JvmOverloads
    fun insertOn(face: RollerDeckFace, segment: Int, stack: ItemStack, from: Direction?,
                 hullOffset: Float? = null, landing: Float = RollerMomentum.NO_LANDING): ItemStack {
        if (stack.isEmpty) return ItemStack.EMPTY
        val offset = hullOffset ?: inletOffset(segment, face.side)
        if (!hasRoom(face.lane, offset, stack)) return stack
        // A boat entity can only leave as a whole.
        if (hullOffset != null && stack.count > stack.maxStackSize) return stack
        return offerStack(stack, false) { count ->
            enqueue(face, segment, stack.copyWithCount(count), from, offset, hullOffset != null, landing)
        }
    }

    private fun enqueue(face: RollerDeckFace, segment: Int, stack: ItemStack, from: Direction?,
                        offset: Float, hull: Boolean, landing: Float = RollerMomentum.NO_LANDING) {
        val transported = TransportedItemStack(stack)
        (transported as RollerMomentumAccess).`waterparked$setDeckLane`(face.lane)
        // Only this accepted load owns the sampled velocity. A nested Create insert can
        // build other stacks while checking room. Thrown boats take their drive from the rollers.
        if (landing.isFinite() && stack.item !is InflatableBoat1x2Item) {
            val limit = RollerMomentum.speedLimit()
            transported.`waterparked$setRollerSpeed`(landing.coerceIn(-limit, limit))
        }
        transported.insertedAt = if (from == null) NO_INSERTION else segment
        transported.insertedFrom = from ?: face.side
        transported.beltPosition = offset
        transported.prevBeltPosition = transported.beltPosition
        // The hull just moved as an entity. Skip the first inventory step.
        if (hull) transported.lockedExternally = true
        addItem(transported)
        deck.notifyUpdate()
    }

    fun removeItem(transported: TransportedItemStack) {
        toRemove.add(transported)
    }

    fun getStackAtOffset(offset: Int): TransportedItemStack? {
        val min = offset.toFloat()
        val max = offset + 1f
        for (transported in transportedItems) {
            val at = transported.beltPosition
            if (at > max) continue
            // An interior seam belongs to the preceding slot. At the reverse
            // outlet there is no preceding roller to expose a held load.
            if ((at > min || offset == 0 && at == 0f) && !toRemove.contains(transported)) return transported
        }
        return null
    }

    // a load leaves the way it was travelling, no faster than the deck itself carries one, and true means the world took it
    fun eject(
        transported: TransportedItemStack,
        exitFacing: Direction,
        lane: Int = UPPER_LANE,
        forward: Boolean = exitFacing == deck.deckFacing
    ): Boolean = eject(transported, exitFacing, lane, forward, null)

    private fun eject(
        transported: TransportedItemStack,
        exitFacing: Direction,
        lane: Int,
        forward: Boolean,
        brokenCell: BlockPos?
    ): Boolean {
        val level = deck.level ?: return false
        val outPos = deck.vectorForOffset(transported.beltPosition)
        // Create's own belt throw, copied: the speed is the belt's own speed with a floor of an eighth, the direction is
        // the line the belt runs, and the stack is nudged clear by a thousandth - never launched into the distance.
        // The belt never tilts, so its own speed is all a load leaves with; ours do, and a fast slider lobbed out at
        // the drive speed alone would fall straight back onto the tilt it left - so the load keeps no less than it
        // was moving by
        val movementSpeed = max(max(abs(deck.runDeckSpeed()), abs(carriedSpeed(transported))), 1 / 8f)
        // Create's chain direction carries the speed sign, so on a belt it is always the way the load itself was
        // moving; our loads can also keep their own slide momentum against the drive, so the sign is read off the
        // load's travel this tick instead of the drive - the one reading that stays right on either face and in a sub-level
        val runSign = if (forward) 1.0 else -1.0
        val localAxis = Vec3.atLowerCornerOf(deck.deckFacing.normal).scale(runSign)
        val face = RollerDeckFace.ofLane(lane)
        val pose = Sable.HELPER.getContaining(level, deck.blockPos)?.logicalPose()
        val worldAxis = if (pose != null) pose.transformNormal(localAxis) else localAxis
        // the hop off the belt is a world up eighth on Create; here it points out of the face the load rides, so an
        // inverted run or the lower lane kicks the stack away from the deck instead of back into it
        val outNormal = Vec3(0.0, face.lift, 0.0)
        val worldNormal = if (pose != null) pose.transformNormal(outNormal) else outNormal
        var outMotion = worldAxis.normalize()
            .scale(movementSpeed.toDouble())
            .add(worldNormal.scale(1 / 8.0))
        // Create's belt, BeltInventory:443 exactly: the stack appears eleven sixteenths above the surface it rode
        // (six sixteenths above the cell centre), here measured off the face so both lanes leave on their own side
        val localLift = face.surface + face.lift * (11.0 / 16.0) - 0.5
        var spawn = outPos.add(0.0, localLift, 0.0)
        // the load is pushed clear along the line the belt runs, never along the face it leaves by: a face normal
        // points down on the lower deck, and pushing that way drops the load under its own rollers
        var clearance = localAxis
        if (pose != null) {
            spawn = pose.transformPosition(spawn)
            // the throw is already world space (it was aimed through the same pose above), so only the spot and the
            // nudge are carried across here
            clearance = pose.transformNormal(clearance)
        }
        // Create nudges the stack a thousandth clear; inside a plot the deck's inside callback fires on a bare cell
        // overlap, so a stack born straddling the end cell is taken straight back on its first move. The push is a
        // full stack width instead, along the run and never along the face it leaves by
        spawn = spawn.add(clearance.normalize().scale(RollerOutlet.NUDGE))
        val clear = when {
            pose == null && face == RollerDeckFace.UPPER ->
                RollerOutlet.flatSpawn(level, spawn, exitFacing, transported.stack, brokenCell)
            RollerOutlet.insideBorder(level.worldBorder, spawn, transported.stack) -> spawn
            else -> null
        }
        if (clear != null) spawn = clear
        else {
            // A live outlet can wait. A torn-down controller cannot.
            if (brokenCell == null) return false
            val cut = if (pose == null) brokenCell else BlockPos.containing(pose.transformPosition(Vec3.atCenterOf(brokenCell)))
            spawn = RollerOutlet.brokenSpawn(level, cut, exitFacing, transported.stack)
            outMotion = Vec3.ZERO
        }
        traceLoad("out", transported, "exit=$exitFacing fwd=$forward lane=$lane len=${deck.deckLength}")
        // A join listener may mutate the entity and veto the spawn. Keep ownership on the
        // deck, including the original stack and its components, until the level accepts it.
        val entity = ItemEntity(level, spawn.x, spawn.y, spawn.z, transported.stack.copy())
        entity.deltaMovement = outMotion
        // Create's belt does both of these, and both matter here: the pick up delay keeps the stack from being caught
        // again the moment it lands, and hurtMarked tells the client the new velocity straight away
        entity.setDefaultPickUpDelay()
        entity.hurtMarked = true
        return entity.spawnCargo()
    }

    // temporary: reports every load the run takes in and hands out, so an early exit reads straight off the log
    private fun traceLoad(action: String, transported: TransportedItemStack, detail: String) {
        if (!pathDiagnostics) return
        CreateWaterparked.LOGGER.debug(
            "[roller load] {} deck={} pos={} lane={} run={} {}", action, deck.blockPos, transported.beltPosition,
            laneOf(transported), deck.runDeckSpeed(), detail
        )
    }

    // temporary: what the server decides at an end, so a run that ends short names its own numbers
    private fun traceEnd(
        world: Level,
        transported: TransportedItemStack,
        from: Float,
        movement: Float,
        diffToEnd: Float,
        ending: Ending,
        forward: Boolean
    ) {
        if (world.isClientSide) return
        if (!pathDiagnostics) return
        val line = "$ending|${(from * 10).toInt()}|undefined|$forward"
        if (line == endTrace) return
        endTrace = line
        CreateWaterparked.LOGGER.debug(
            "[roller end] deck={} lane={} from={} len={} move={} diff={} ending={} fwd={}",
            deck.blockPos, laneOf(transported), from, deck.deckLength, movement, diffToEnd, ending, forward
        )
    }

    // temporary: one line per distinct step and lane, at most once every STEP_TRACE_TICKS ticks, so a whole run of
    // small changes cannot flood the log while a jump still shows up
    private fun traceStep(transported: TransportedItemStack, from: Float, step: Float, seed: Float) {
        if (!pathDiagnostics) return
        val client = deck.level?.isClientSide == true
        val now = deck.level?.gameTime ?: 0L
        val lane = laneOf(transported)
        val gate = if (client) 1 else 0
        if (now - stepMarks[gate][lane] < STEP_TRACE_TICKS) return
        val line = "${(step * 100).toInt()}|${(seed * 100).toInt()}|${deck.deckLength}|$client|$lane|${now / STEP_TRACE_TICKS}"
        if (line == stepTrace) return
        stepMarks[gate][lane] = now
        stepTrace = line
        CreateWaterparked.LOGGER.debug(
            "[roller step] deck={} side={} lane={} from={} to={} step={} seed={} len={}",
            deck.blockPos, if (client) "client" else "server", laneOf(transported),
            from, transported.beltPosition, step, seed, deck.deckLength
        )
    }

    // temporary: one line while a load counted outside the run is pulled back onto it
    private fun traceBack(transported: TransportedItemStack) {
        if (!pathDiagnostics) return
        val line = transported.beltPosition.toString()
        if (line == backTrace) return
        backTrace = line
        CreateWaterparked.LOGGER.debug(
            "[roller load] back deck={} pos={} len={} lane={}",
            deck.blockPos, transported.beltPosition, deck.deckLength, laneOf(transported)
        )
    }

    fun mirrorAbout(pivot: Int) = relocate(pivot, true)

    fun shiftBy(offset: Int) {
        if (offset != 0) relocate(offset, false)
    }

    private fun relocate(offset: Int, mirror: Boolean) {
        fun move(position: Float) = if (mirror) offset - position else offset + position
        fun transfer(load: TransportedItemStack) {
            load.beltPosition = move(load.beltPosition)
            load.prevBeltPosition = move(load.prevBeltPosition)
            load.insertedAt = NO_INSERTION
            if (!mirror) return
            // Velocity is signed in the old controller's frame. Reversing that frame
            // must preserve world momentum and leave the missing-landing marker alone.
            val access = load as RollerMomentumAccess
            val speed = access.`waterparked$rollerSpeed`()
            if (speed != RollerMomentum.NO_LANDING && speed != 0f) access.`waterparked$setRollerSpeed`(-speed)
        }
        transportedItems.forEach(::transfer)
        toInsert.forEach(::transfer)
        lazyClientItem?.let(::transfer)
        if (mirror) raftRetry = null
        sortItems()
    }

    // a second run joining this one brings its loads along, still at the place they sit on
    fun mergeInto(target: RollerDeckInventory) {
        val tick = deck.level?.gameTime
        if (tick != null && handoffTick == tick) handoffs?.keys?.forEach { target.recordHandoff(it, tick) }
        for (transported in transportedItems) {
            if (tick != null && clock.hasStepped(tick)) target.recordHandoff(transported, tick)
            transported.insertedAt = NO_INSERTION
            target.transportedItems.add(transported)
        }
        for (pending in toInsert) pending.insertedAt = NO_INSERTION
        target.toInsert.addAll(toInsert)
        target.toRemove.addAll(toRemove)
        if (target.lazyClientItem == null) target.lazyClientItem = lazyClientItem
        target.sortItems()
        transportedItems.clear()
        toInsert.clear()
        toRemove.clear()
        loadIds.clear()
        clearHandoffs()
        raftRetry = null
        lazyClientItem = null
    }

    private fun sortItems() {
        transportedItems.sortByDescending { it.beltPosition }
        if (!positiveOrder) transportedItems.reverse()
    }

    /** Split a row at a removed or turned roller. A turned roller still supports its own cargo. */
    internal fun cutAt(index: Int, successor: RollerDeckInventory?, pivot: RollerDeckInventory? = null) {
        val level = deck.level ?: return
        val farEdge = index + 1f
        var changed = flushPending()
        var moved = false
        var rotated = false
        val iterator = transportedItems.iterator()
        while (iterator.hasNext()) {
            val load = iterator.next()
            // A centre exactly on either edge can still rest on the surviving deck.
            if (load.beltPosition <= index) continue
            val far = load.beltPosition >= farEdge && successor != null && successor !== this
            val target = if (far) successor else if (load.beltPosition <= farEdge) pivot else null
            if (target === this) continue // A turned head keeps its own load.
            if (!load.stack.isEmpty && target != null) {
                if (far) {
                    if (!moved) target.flushPending()
                    moved = true
                } else {
                    if (!rotated) target.flushPending()
                    rotated = true
                }
                val offset = if (far) farEdge else index.toFloat()
                load.beltPosition -= offset
                load.prevBeltPosition -= offset
                load.insertedAt = NO_INSERTION
                val tick = level.gameTime
                if (clock.hasStepped(tick) || handoffTick == tick && handoffs?.remove(load) == true)
                    target.recordHandoff(load, tick)
                target.transportedItems.add(load)
            } else if (!load.stack.isEmpty) {
                // If the rest of the deck is unloaded, release stranded cargo at the
                // loaded cut instead of spawning items in a remote chunk.
                if (load.beltPosition >= farEdge) load.beltPosition = index + .5f
                if (!release(load, deck.positionForOffset(index))) continue
            }
            iterator.remove()
            val id = loadIds.remove(load)
            if (id != null && raftRetry?.loadId == id) raftRetry = null
            changed = true
        }
        if (moved && successor != null) {
            successor.sortItems()
            successor.deck.notifyUpdate()
        }
        if (rotated && pivot != null) {
            pivot.sortItems()
            pivot.deck.notifyUpdate()
        }
        if (changed) deck.notifyUpdate()
    }

    private fun release(load: TransportedItemStack, brokenCell: BlockPos): Boolean {
        val facing = deck.movementFacing
        return eject(load, facing, laneOf(load), facing == deck.deckFacing, brokenCell)
    }

    fun ejectAll() = drain { release(it, deck.blockPos) }

    // A damaged row can have no world controller. Release both lanes at a known clear world cell.
    internal fun dropAt(level: ServerLevel, pos: BlockPos) {
        drain { load ->
            // The only free cell may be a restored roller under a full ceiling.
            // A 12-pixel package fits on its 3-pixel plate, but not at mid-height.
            val height = if (load.stack.item is PackageItem) RollerDeckFace.UPPER.surface else .5
            val entity = ItemEntity(level, pos.x + .5, pos.y + height, pos.z + .5, load.stack)
            entity.setDefaultPickUpDelay()
            entity.hurtMarked = true
            entity.spawnCargo()
        }
    }

    private inline fun drain(accept: (TransportedItemStack) -> Unit) {
        // A deck may be broken between an accepted insertion/extraction and its next tick.
        flushPending()
        for (load in transportedItems) if (!load.stack.isEmpty) accept(load)
        transportedItems.clear()
        loadIds.clear()
        clearHandoffs()
        raftRetry = null
        lazyClientItem = null
    }

    internal fun hasCargo(): Boolean = transportedItems.isNotEmpty() || toInsert.isNotEmpty()

    // the loads a run carries when it comes back level lose the slope speed gravity gave them, at once
    fun clearSlopeSpeeds() {
        for (list in arrayOf(transportedItems, toInsert)) {
            for (transported in list) (transported as RollerMomentumAccess).`waterparked$setRollerSpeed`(0f)
        }
        deck.notifyUpdate()
    }

    fun applyToEachWithin(position: Float, maxDistanceToPosition: Float, processFunction: (TransportedItemStack) -> TransportedResult?) {
        var dirty = false
        for (transported in transportedItems) {
            if (abs(position - transported.beltPosition) >= maxDistanceToPosition) continue
            if (toRemove.contains(transported)) continue
            val stackBefore = transported.stack.copy()
            val result = processFunction(transported) ?: continue
            if (result.didntChangeFrom(stackBefore)) continue
            dirty = true
            if (result.hasHeldOutput()) queueRemainder(position, transported, result)
            toInsert.addAll(result.outputs)
            toRemove.add(transported)
        }
        if (dirty) deck.notifyUpdate()
    }

    // Queue unprocessed inputs on the approach side. A free load can travel
    // against the list order, and a shaft can reverse mid-stroke.
    private fun queueRemainder(position: Float, source: TransportedItemStack, result: TransportedResult) {
        val held = result.heldOutput ?: return
        val centre = position.toInt() + .5f
        val speed = deck.loadTravelSpeed(carriedSpeed(source), slideAcceleration() != 0f)
        val outgoing = when {
            speed != 0f -> speed > 0f
            source.beltPosition != centre -> source.beltPosition > centre
            else -> positiveOrder
        }
        val nudge = if (outgoing) PRESS_OFFSET else -PRESS_OFFSET
        // Only reposition copies of the held stack. Keep special offsets from add-ons.
        if (abs(source.beltPosition - centre) <= PRESS_OFFSET) {
            for (output in result.outputs) {
                if (output.beltPosition == source.beltPosition) output.beltPosition = centre + nudge
            }
        }
        held.beltPosition = centre - nudge
        toInsert.add(held)
    }

    // Keep damaged coordinates out of lane ordering, interpolation and Create's
    // processing effects. Prefer the other sample and then the recorded inlet.
    private fun restoreLoad(tag: CompoundTag, registries: HolderLookup.Provider): TransportedItemStack {
        val load = TransportedItemStack.read(tag, registries)
        if (!load.beltPosition.isFinite()) {
            load.beltPosition = if (load.prevBeltPosition.isFinite() && tag.contains("PrevPos")) load.prevBeltPosition
                else load.insertedAt.coerceIn(0, max(1, deck.deckLength) - 1) + .5f
        }
        if (!load.prevBeltPosition.isFinite() || !tag.contains("PrevPos")) load.prevBeltPosition = load.beltPosition
        if (!load.sideOffset.isFinite()) load.sideOffset = if (load.prevSideOffset.isFinite()) load.prevSideOffset else 0f
        if (!load.prevSideOffset.isFinite() || !tag.contains("PrevOffset")) load.prevSideOffset = load.sideOffset
        val access = load as RollerMomentumAccess
        val lane = access.`waterparked$deckLane`()
        if (lane !in UPPER_LANE..LOWER_LANE) access.`waterparked$setDeckLane`(lane.coerceIn(UPPER_LANE, LOWER_LANE))
        return load
    }

    // Each keyframe replaces the entire list with new stack identities. A client
    // may never call write(), so it must release the previous references here.
    fun read(nbt: CompoundTag, registries: HolderLookup.Provider) {
        trackMotion = true
        transportedItems.clear()
        toInsert.clear()
        toRemove.clear()
        lazyClientItem = null
        loadIds.clear()
        clearHandoffs()
        neighbours?.clear()
        renderRevision++
        deck.level?.let { world ->
            if (world.isClientSide) clock.keyframe(world.gameTime,
                if (nbt.contains("SyncTick", Tag.TAG_LONG.toInt())) nbt.getLong("SyncTick") else -1L)
        }
        val ids = nbt.getIntArray("LoadIds")
        val items = nbt.getList("Items", Tag.TAG_COMPOUND.toInt())
        // The server repairs a missing counter or duplicate ids once at load.
        // Clients can accept the resulting stable sequence without a second set.
        val seen = if (ids.size < 2 || deck.level?.isClientSide == true) null
            else IntOpenHashSet(min(ids.size, items.size))
        nextLoadId = max(nextLoadId, nbt.getInt("NextLoadId"))
        for (index in items.indices) {
            val transported = restoreLoad(items.getCompound(index), registries)
            transportedItems.add(transported)
            if (index >= ids.size) continue
            val id = ids[index]
            if (id <= 0 || seen?.add(id) == false) continue
            loadIds[transported] = id
            if (id >= nextLoadId) nextLoadId = if (id == Int.MAX_VALUE) id else id + 1
        }
        // Only the server retries deployment. Predicting past a held lip made the boat
        // appear to leave and get pulled back on each position update.
        raftRetry = if (deck.level?.isClientSide == true && nbt.contains("RaftHold"))
            RaftRetry(nbt.getInt("RaftHold"), nbt.getBoolean("RaftForward"), Long.MAX_VALUE) else null
        if (nbt.contains("LazyItem")) lazyClientItem = restoreLoad(nbt.getCompound("LazyItem"), registries)
        positiveOrder = nbt.getBoolean("PositiveOrder")
        sortItems()
    }

    @JvmOverloads
    fun write(registries: HolderLookup.Provider, clientPacket: Boolean = false): CompoundTag {
        if (!clientPacket) trackMotion = true
        flushPending()
        val nbt = CompoundTag()
        val itemsNBT = ListTag()
        val idsNBT = IntArray(transportedItems.size)
        var assigned = 0
        for (index in transportedItems.indices) {
            val transported = transportedItems[index]
            itemsNBT.add(transported.serializeNBT(registries))
            val id = idOf(transported)
            idsNBT[index] = id
            if (id != 0) assigned++
        }
        // Once newly arrived loads have ids, only external removals need a sweep.
        if (assigned != loadIds.size) pruneLoadIds()
        nbt.put("Items", itemsNBT)
        nbt.putIntArray("LoadIds", idsNBT)
        raftRetry?.let {
            nbt.putInt("RaftHold", it.loadId)
            nbt.putBoolean("RaftForward", it.forward)
        }
        nbt.putInt("NextLoadId", nextLoadId)
        nbt.putLong("SyncTick", deck.level?.gameTime ?: 0L)
        lazyClientItem?.let { nbt.put("LazyItem", it.serializeNBT(registries)) }
        nbt.putBoolean("PositiveOrder", positiveOrder)
        return nbt
    }

    private fun insert(newStack: TransportedItemStack) {
        // Create's insert does nothing of its own here: no uuid stamp, no debounce window, no refusal
        idOf(newStack)
        if (transportedItems.isEmpty()) {
            transportedItems.add(newStack)
            return
        }
        var slot = 0
        for (transported in transportedItems) {
            if ((transported.compareTo(newStack) > 0) == positiveOrder) break
            slot++
        }
        transportedItems.add(slot, newStack)
    }

    private fun advance(drive: Float) {
        val world = deck.level ?: return
        deck.hingeTilted()
        if (transportedItems.isEmpty() && raftRetry == null) return
        RollerPayloadTrace.beforeAdvance(deck)
        // Both lanes use the same drive sample as the ordering pass. A processor can
        // change the kinetic network mid-pass, which should affect the next step.
        val driven = deck.driveControlsDirection()
        val limit = RollerMomentum.speedLimit()
        val slideAccel = slideAcceleration()
        val lanes = if (transportedItems.size < 2) null else {
            val links = neighbours ?: RollerNeighbours<TransportedItemStack>().also { neighbours = it }
            fun link() = links.rebuild(transportedItems, positiveOrder, { laneOf(it) == LOWER_LANE }, { it.beltPosition })
            // Processing or merging can reposition a load. Repair order only when necessary.
            if (!link()) {
                sortItems()
                link()
            }
            links
        }
        var ended = false
        val observeMotion = trackMotion && !world.isClientSide
        var motionChanged = false
        val held = raftRetry
        if (held != null && world.gameTime >= held.until) raftRetry = null
        // Index the starting order, including held and subsequently removed loads.
        var nextIndex = 0
        val moved = if (handoffTick == world.gameTime) handoffs else null
        val iterator = transportedItems.iterator()
        while (iterator.hasNext()) {
            val transported = iterator.next()
            val index = nextIndex++
            // Leave the previous offset intact for interpolation across the seam.
            if (moved?.containsKey(transported) == true && !transported.stack.isEmpty) continue
            val lane = laneOf(transported)
            transported.prevBeltPosition = transported.beltPosition
            transported.prevSideOffset = transported.sideOffset
            if (transported.stack.isEmpty) {
                iterator.remove()
                loadIds.remove(transported)
                ended = true
                continue
            }
            if (transported.lockedExternally) {
                transported.lockedExternally = false
                motionChanged = true
                // A held load remains a spacing constraint for the next load.
                continue
            }
            val count = transported.stack.count
            val position = transported.beltPosition
            val checkMotion = observeMotion && !motionChanged && !ended
            val slope = if (checkMotion && slideAccel != 0f) transported as RollerMomentumAccess else null
            val velocity = slope?.`waterparked$rollerSpeed`() ?: 0f
            val left = advanceItem(world, transported, lane, lanes, index, slideAccel, drive, driven, limit)
            if (count != transported.stack.count) ended = true
            if (checkMotion) {
                motionChanged = position != transported.beltPosition || transported.prevSideOffset != transported.sideOffset ||
                    (slope != null && velocity != slope.`waterparked$rollerSpeed`())
            }
            if (left) {
                iterator.remove()
                loadIds.remove(transported)
                ended = true
            }
        }
        lanes?.clear()
        // a load that really left the chain is an event and goes out at once; one that only moved waits for the
        // next keyframe, since both sides compute it themselves
        RollerPayloadTrace.afterAdvance(deck)
        if (ended && !world.isClientSide) {
            trackMotion = false
            deck.setChanged()
        } else if (observeMotion && motionChanged) {
            // A keyframe only sends a packet. Mark storage without updating comparators or sending another.
            trackMotion = false
            world.blockEntityChanged(deck.blockPos)
        }
        val holdChanged = held?.loadId != raftRetry?.loadId || held?.forward != raftRetry?.forward
        if (ended || holdChanged || transportedItems.isNotEmpty()) deck.syncRun(ended || holdChanged)
    }

    // A true answer means the load left the chain.
    private fun advanceItem(
        world: Level,
        transported: TransportedItemStack,
        lane: Int,
        lanes: RollerNeighbours<TransportedItemStack>?,
        index: Int,
        slideAccel: Float,
        drive: Float,
        driven: Boolean,
        limit: Float
    ): Boolean {
        val carried = carriedSpeed(transported, limit)
        val sliding = slideAccel != 0f
        val raft = transported.stack.item is InflatableBoat1x2Item
        val belt = if (raft && !sliding) drive else RollerMotion.beltSpeed(drive, driven, carried, sliding)
        var movement = belt + if (sliding) carried else 0f
        val currentPos = transported.beltPosition
        // a load counted outside the run is pulled back onto it, so it can only ever leave at a real end
        if (currentPos < 0f || currentPos > deck.deckLength) {
            transported.beltPosition = currentPos.coerceIn(0f, deck.deckLength.toFloat())
            transported.prevBeltPosition = transported.beltPosition
            traceBack(transported)
            return false
        }
        var blocked = false
        val front = lanes?.ahead(index, movement)
        if (front != null) {
            val diff = front.beltPosition - currentPos
            // A packed queue is blocked regardless of its neighbour's item type.
            val separation = abs(diff)
            if (separation <= 1f) blocked = true
            else {
                val gap = spacing(raft, front)
                // Keep overlapping hulls in place until the leader moves clear.
                if (separation <= gap) blocked = true
                else movement = if (movement > 0f) min(movement, diff - gap) else max(movement, diff + gap)
            }
        }
        if (blocked) return transported.locked && lane == UPPER_LANE && !world.isClientSide &&
            handleProcessing(transported, currentPos)
        movement = movement.coerceIn(-limit, limit)
        val forward = movement > 0f
        val exitFacing = if (forward) deck.deckFacing else deck.deckFacing.opposite
        var ending = Ending.UNRESOLVED
        var continuation: RollerConveyorBlockEntity? = null
        var diffToEnd = if (forward) deck.deckLength - currentPos else -currentPos
        if (abs(diffToEnd) < abs(movement) + reach(raft)) {
            // Look farther only for hulls on a joined row. A slide feeder or
            // another machine must still see the original one-block approach.
            val nearEnd = abs(diffToEnd) < abs(movement) + 1f
            val next = endPosition(deck, forward)
            val loaded = world.isLoaded(next)
            if (loaded) {
                val adjacent = world.getBlockEntity(next)
                if (adjacent is RollerConveyorBlockEntity) continuation = joinedDeck(deck, forward, adjacent)
                if (continuation != null) ending = Ending.CONTINUE
                else if (nearEnd) ending = resolveEnding(world, next, adjacent, exitFacing)
            } else if (nearEnd) ending = Ending.BLOCKED
            val room = when {
                continuation != null -> entryRoom(continuation, forward, lane, raft, .5f - END_EPSILON)
                raft && loaded && ending == Ending.BLOCKED -> -HULL_STOP
                else -> -ending.margin
            }
            diffToEnd += if (forward) room else -room
            traceEnd(world, transported, currentPos, movement, diffToEnd, ending, forward)
        }
        // An end that became blocked under a hull may stop it, never tow it backwards.
        val limited = if ((raft || continuation != null) && (movement == 0f || movement * diffToEnd < 0f)) 0f
            else if (forward) min(movement, diffToEnd) else max(movement, diffToEnd)
        // the end clamp can turn the step around on its own (a blocked or inserting end reaches margin deep), so
        // the cap is applied to the very delta that is written, after every other term has had its say
        val advance = limited.coerceIn(-limit, limit)
        val nextOffset = currentPos + advance
        if (lane == UPPER_LANE && !world.isClientSide && handleProcessing(transported, nextOffset)) return true
        if (transported.locked) return false
        // The terminal step can cross an extended lip *before* reaching the end.
        // Keep the unsent stack on this side of the crossing for the next attempt.
        if (lane == UPPER_LANE && raft && movement != 0f) {
            val id = idOf(transported)
            if (raftRetry?.holds(id, forward, world.gameTime) == true) return false
            if (world is ServerLevel && ending == Ending.EJECT && BeltSlideFeeder.feedRaft(world, deck, transported, movement)) {
                // No locked flag or detached copy: players and handlers can still take the load.
                if (!transported.stack.isEmpty) raftRetry = RaftRetry(id, forward, world.gameTime + 5)
                return transported.stack.isEmpty
            }
        }
        val pressed = limited != movement && ending != Ending.UNRESOLVED
        if (slideAccel != 0f) accumulateSlide(transported, carried, slideAccel, pressed)
        transported.beltPosition = nextOffset
        traceStep(transported, currentPos, advance, carried)
        val diffToMiddle = transported.targetSideOffset - transported.sideOffset
        transported.sideOffset += Mth.clamp(diffToMiddle * abs(limited) * 6f, -abs(diffToMiddle), abs(diffToMiddle))
        if (continuation != null) {
            val crossed = if (forward) nextOffset >= deck.deckLength else nextOffset <= 0f
            if (!crossed || advance == 0f || world.isClientSide) return false
            if (continuation.isRemoved || !continuation.isController) return false
            val target = continuation.inventory ?: return false
            val shift = if (forward) -deck.deckLength else continuation.deckLength
            target.takeFromDeck(transported, shift, world.gameTime, exitFacing)
            return true
        }
        if (limited == movement) return false
        // the server owns leaving, so a client copy can never hand a load out at a shorter end of its own
        if (world.isClientSide) return false
        if (ending == Ending.EJECT) {
            if (!reachedEnd(nextOffset, forward)) return false
            return eject(transported, exitFacing, lane, forward)
        }
        if (ending != Ending.INSERT) return false
        return insertAtEnd(world, transported, forward, exitFacing)
    }

    // a load leaves only from the controller's own end, and that controller owns the list it sits in
    private fun reachedEnd(nextOffset: Float, forward: Boolean): Boolean =
        if (forward) nextOffset >= deck.deckLength - END_EPSILON else nextOffset <= END_EPSILON

    // a run ends in the cell past its last segment, whatever lane its load rides in
    private var rearEnd: BlockPos? = null
    private var frontEnd: BlockPos? = null

    // Reuse the immutable coordinate only. All block, controller and occupancy
    // checks still read the level, including after a same-tick replacement.
    private fun endPosition(owner: RollerConveyorBlockEntity, forward: Boolean): BlockPos {
        val offset = if (forward) owner.deckLength else -1
        if (owner !== deck) return owner.positionForOffset(offset)
        val origin = owner.blockPos
        val step = owner.deckFacing
        val x = origin.x + offset * step.stepX
        val z = origin.z + offset * step.stepZ
        val last = if (forward) frontEnd else rearEnd
        if (last != null && last.x == x && last.z == z && last.y == origin.y) return last
        val pos = BlockPos(x, origin.y, z)
        if (forward) frontEnd = pos else rearEnd = pos
        return pos
    }

    private fun idOf(transported: TransportedItemStack): Int {
        loadIds[transported]?.let { return it }
        if (deck.level?.isClientSide != false) return 0
        val id = if (nextLoadId < Int.MAX_VALUE) nextLoadId++ else {
            // An exhausted counter must never wrap onto zero or another live raft.
            val taken = IntOpenHashSet(loadIds.values)
            var free = 1
            while (free in taken) free++
            free
        }
        loadIds[transported] = id
        return id
    }

    // Other systems can modify the public load list. Drop any stale identities before a save.
    private fun pruneLoadIds() {
        if (loadIds.isEmpty()) return
        val live = IdentityHashMap<TransportedItemStack, Boolean>()
        for (transported in transportedItems) live[transported] = true
        for (transported in toInsert) live[transported] = true
        lazyClientItem?.let { live[it] = true }
        loadIds.keys.retainAll(live.keys)
    }

    // the momentum a load may keep, whatever speed it landed with and whatever an older save wrote down
    private fun carriedSpeed(transported: TransportedItemStack, limit: Float = RollerMomentum.speedLimit()): Float {
        val landing = (transported as RollerMomentumAccess).`waterparked$rollerSpeed`()
        return if (landing == RollerMomentum.NO_LANDING) 0f else landing.coerceIn(-limit, limit)
    }

    // the lane an item rides in: the lower one only exists while the run is assembled
    private fun laneOf(transported: TransportedItemStack): Int =
        (transported as RollerMomentumAccess).`waterparked$deckLane`().coerceIn(UPPER_LANE, LOWER_LANE)

    // a hinged deck has no drive of its own, so gravity moves its loads, always read along the deck's own facing
    private fun slideAcceleration(): Float {
        val gravity = RollerDeckGravity.localGravity(deck.plotPose())
        return RollerDeckGravity.accelerationAlong(gravity, deck.deckFacing) * ModConfig.rollerHingeSlideScale().toFloat()
    }

    // the pull is in blocks per second squared while the stored speed is per tick, so a tick adds a * dt * dt; only a blocked end, a load ahead or a held load skips it, since a load at rest must still start
    private fun accumulateSlide(transported: TransportedItemStack, carried: Float, acceleration: Float, pressed: Boolean) {
        if (pressed) return
        val step = acceleration * SLIDE_STEP_SECONDS * SLIDE_STEP_SECONDS
        (transported as RollerMomentumAccess).`waterparked$setRollerSpeed`(Mth.clamp(carried + step, -SLIDE_SPEED_LIMIT, SLIDE_SPEED_LIMIT))
    }

    private fun joinedDeck(
        source: RollerConveyorBlockEntity, forward: Boolean, adjacent: RollerConveyorBlockEntity? = null
    ): RollerConveyorBlockEntity? {
        val member = adjacent ?: run {
            val world = source.level ?: return null
            val pos = endPosition(source, forward)
            if (!world.isLoaded(pos)) return null
            world.getBlockEntity(pos) as? RollerConveyorBlockEntity ?: return null
        }
        if (member.isRemoved || !source.joins(member, forward)) return null
        return member.deckController()?.takeIf {
            !it.isRemoved && it.deckLength == member.deckLength && it.deckFacing == member.deckFacing
        }
    }

    private fun solidStop(owner: RollerConveyorBlockEntity, forward: Boolean): Boolean {
        val world = owner.level ?: return false
        val pos = endPosition(owner, forward)
        if (!world.isLoaded(pos)) return false
        val facing = if (forward) owner.deckFacing else owner.deckFacing.opposite
        return resolveEnding(world, pos, world.getBlockEntity(pos), facing) == Ending.BLOCKED
    }

    // An internal boundary has no lip. Stay short of the first processing
    // centre until the receiving controller takes ownership. With one-cell
    // runs, a two-block hull can extend across a second boundary.
    private fun entryRoom(
        first: RollerConveyorBlockEntity, forward: Boolean, lane: Int, hull: Boolean, limit: Float
    ): Float {
        var room = limit
        var offset = 0
        var owner = first
        while (true) {
            val loads = owner.deckInventory
            if (loads != null) room = loads.measureEntry(forward, lane, hull, offset, room)
            if (owner.deckLength >= room + reach(hull) - offset) return room
            offset += owner.deckLength
            val next = joinedDeck(owner, forward)
            if (next == null) {
                // At a one-cell cap the bow can meet the stop before the centre crosses the seam.
                if (hull && offset - room < HULL_STOP && solidStop(owner, forward)) return offset - HULL_STOP
                return room
            }
            owner = next
        }
    }

    private fun measureEntry(forward: Boolean, lane: Int, hull: Boolean, offset: Int, limit: Float): Float {
        var room = limit
        for (pass in 0..1) {
            val items = if (pass == 0) transportedItems else toInsert
            for (index in items.indices) {
                val load = items[index]
                val distance = if (forward) load.beltPosition else deck.deckLength - load.beltPosition
                if (!distance.isFinite() || offset + distance >= room + reach(hull)) continue
                val gap = offset + distance - spacing(hull, load)
                if (gap >= room || laneOf(load) != lane || load.stack.isEmpty || toRemove.contains(load)) continue
                room = gap
            }
        }
        return room
    }

    private fun takeFromDeck(load: TransportedItemStack, shift: Int, tick: Long, direction: Direction) {
        // The source still needs its local position for followers in this tick's spacing pass.
        val incoming = load.copy()
        incoming.beltPosition = load.beltPosition + shift
        incoming.prevBeltPosition = load.prevBeltPosition + shift
        incoming.insertedAt = if (shift < 0) 0 else deck.deckLength - 1
        incoming.insertedFrom = direction
        recordHandoff(incoming, tick)
        addItem(incoming)
        deck.notifyUpdate()
    }

    private fun resolveEnding(world: Level, pos: BlockPos, adjacent: BlockEntity?, facing: Direction): Ending {
        if (BlockEntityBehaviour.get(adjacent, DirectBeltInputBehaviour.TYPE) != null) return Ending.INSERT
        val state = world.getBlockState(pos)
        // Match Create's BlockHelper.hasBlockSolidSide. Cubes need no per-face shape test.
        if (state.`is`(BlockTags.LEAVES)) return Ending.EJECT
        val shape = state.getCollisionShape(world, pos)
        return if (shape === Shapes.block() || Block.isFaceFull(shape, facing.opposite)) Ending.BLOCKED else Ending.EJECT
    }

    private fun insertAtEnd(world: Level, transported: TransportedItemStack, forward: Boolean, exitFacing: Direction): Boolean {
        val nextPosition = endPosition(deck, forward)
        val input = BlockEntityBehaviour.get(world, nextPosition, DirectBeltInputBehaviour.TYPE) ?: return false
        if (!input.canInsertFromSide(exitFacing)) return false
        val remainder = input.handleInsertion(transported, exitFacing, false)
        if (ItemStack.matches(remainder, transported.stack)) return false
        transported.stack = remainder
        return remainder.isEmpty
    }

    // funnels, depots and arms reach a load on the deck through the behaviours they place above it
    private fun handleProcessing(transported: TransportedItemStack, nextOffset: Float): Boolean {
        if (transported.locked) {
            if (deck.gravityOnly()) return false
            val segment = transported.beltPosition.toInt()
            val processingBehaviour = processingAt(segment)
            val stackHandlerBehaviour = handlerAt(segment)
            if (stackHandlerBehaviour == null) return false
            if (processingBehaviour == null) {
                transported.locked = false
                deck.notifyUpdate()
                return false
            }
            val result = processingBehaviour.handleHeldItem(transported, stackHandlerBehaviour)
            if (result == BeltProcessingBehaviour.ProcessingResult.REMOVE) return true
            if (result == BeltProcessingBehaviour.ProcessingResult.HOLD) return false
            transported.locked = false
            deck.notifyUpdate()
            return false
        }

        // Gravity or a landing can carry a stack against the shaft. Only
        // centres crossed by this load count, excluding its starting point.
        val from = transported.beltPosition
        if (from == nextOffset) return false
        val increasing = nextOffset > from
        val step = if (increasing) 1 else -1
        var cursor = if (increasing) Mth.floor(from - .5f) + 1 else Mth.ceil(from - .5f) - 1
        while (if (increasing) cursor + .5f <= nextOffset else cursor + .5f >= nextOffset) {
            val crossing = cursor
            cursor += step
            if (deck.gravityOnly()) return false
            val processing = processingAt(crossing) ?: continue
            val handler = handlerAt(crossing) ?: continue
            if (BeltProcessingBehaviour.isBlocked(deck.level, deck.positionForOffset(crossing))) continue
            when (processing.handleReceivedItem(transported, handler)) {
                BeltProcessingBehaviour.ProcessingResult.REMOVE -> return true
                BeltProcessingBehaviour.ProcessingResult.HOLD -> {
                    transported.beltPosition = crossing + .5f + step * PRESS_OFFSET
                    transported.locked = true
                    deck.notifyUpdate()
                    return false
                }
                else -> Unit
            }
        }
        return false
    }

    private fun processingAt(segment: Int): BeltProcessingBehaviour? =
        deck.level?.let { BlockEntityBehaviour.get(it, deck.positionForOffset(segment).above(2), BeltProcessingBehaviour.TYPE) }

    private fun handlerAt(segment: Int): TransportedItemStackHandlerBehaviour? =
        deck.level?.let { BlockEntityBehaviour.get(it, deck.positionForOffset(segment), TransportedItemStackHandlerBehaviour.TYPE) }

    private enum class Ending(val margin: Float) {
        UNRESOLVED(0f),
        CONTINUE(0f),
        EJECT(0f),
        INSERT(0.25f),
        BLOCKED(0.45f)
    }

    companion object {
        // Older saves serialized a fresh inventory for every unused row. Accept only
        // this exact empty layout, so a lazy item, retry or used ID counter survives.
        internal fun pristineSave(nbt: CompoundTag): Boolean =
            nbt.size() == 5 && nbt["NextLoadId"] == IntTag.valueOf(1) && nbt["PositiveOrder"] == ByteTag.ONE &&
                nbt.contains("SyncTick", Tag.TAG_LONG.toInt()) &&
                (nbt["Items"] as? ListTag)?.isEmpty() == true && (nbt["LoadIds"] as? IntArrayTag)?.isEmpty() == true

        const val UPPER_LANE = 0
        const val LOWER_LANE = 1
        // the lower lane sits half a block under the top surface, mirroring the load height above it
        const val LOWER_LANE_DROP = 8.0 / 16.0
        // Create serializes the insertion direction unconditionally. Clear a stale
        // insertion by using a segment index no live cell can match instead.
        private const val NO_INSERTION = -1
        // Both inflatable models are two blocks long. Ordinary stacks still
        // occupy one block, regardless of their count or package contents.
        private fun reach(hull: Boolean) = if (hull) 2f else 1.5f
        private fun spacing(hull: Boolean, other: TransportedItemStack) =
            if (other.stack.item is InflatableBoat1x2Item) reach(hull) else if (hull) 1.5f else 1f
        private const val PRESS_OFFSET = 1f / 512f
        // how many ticks the step line waits between prints, per side and lane
        private const val STEP_TRACE_TICKS = 10L
        // how close to an end a load has to sit before it may leave the run
        private const val END_EPSILON = 0.001f
        // Keep the centre just inside the last slot so its handler still sees the hull.
        private const val HULL_STOP = 1f - END_EPSILON
        private const val SLIDE_STEP_SECONDS = 1f / 20f
        // the fastest a load may slide, in blocks per tick, clamped on the signed speed
        private const val SLIDE_SPEED_LIMIT = 1f
    }
}
