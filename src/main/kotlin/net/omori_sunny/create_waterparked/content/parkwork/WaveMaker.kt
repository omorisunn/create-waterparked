package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.omori_sunny.create_waterparked.content.micro.MicroWaterparkBlockEntity
import net.omori_sunny.create_waterparked.content.micro.direction
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld

/** One press buys whole strokes of a pressure chamber. A short pipe pulse can
 * never spend the same water twice, even if the fall budget defers a shot. */
internal class WaveMaker(val span: Int) {
    val unit = if (span == 0) 125 else 250*span*span
    val bands = if (span == 0) 2 else 4
    fun charge(mb: Int) = (mb/unit).coerceIn(0,bands)*unit
    fun reach(mb: Int) = charge(mb)/unit*maxOf(2,span+1)
    fun radius(mb: Int) = (span*(charge(mb)/unit-1)+1).coerceAtLeast(0)/3
    private var armed = false
    private var committed = 0
    private var start = 0L
    private var direction = -1
    // At most one paid stroke per hydraulic step. A front lives for at most
    // 2 * reach ticks (32 for a full Jumbo), so even a continuously refilled
    // paddle has bounded work. No entity or world survives a front.
    private val fronts = ArrayList<WaveFront>(0)
    internal val activeFronts get() = fronts.size
    var pending = 0
        private set
    // A micro host with an empty chamber must keep advancing paid fronts.
    // Only an unresolved water reservation prevents another order.
    val busy get() = pending > 0 || fronts.isNotEmpty()

    fun reset() {
        armed = false
        direction = -1
        committed = 0
        pending = 0
        fronts.clear()
    }

    /** A held signal must go low again. Refill alone is not a pulse. */
    internal fun rising(input: Int): Boolean {
        val fire = input > 0 && armed
        armed = input == 0
        return fire
    }

    internal fun reserve(time: Long, face: Int, mb: Int): Boolean {
        if (pending != 0) return false
        committed = 0
        pending = charge(mb)
        if (pending == 0) return false
        armed = false
        direction = face
        start = time
        return true
    }

    internal fun invalidate(time: Long, face: Int, mb: Int) {
        if (direction != face || time-start !in 0L..4L || pending > mb) pending = 0
    }

    /** Called only after all live path probes succeed. Never persisted. */
    internal fun debit(stored: Int): Int {
        val amount = if (stored >= pending) pending else 0
        pending = 0
        committed = amount
        return amount
    }

    private fun request(level: ServerLevel, pos: BlockPos, face: Direction, slot: Int, water: Int): Boolean {
        if (pending != 0 || water < unit) return false
        if (span == 0 && slot != 22 + face.stepX + 3*face.stepZ) return false
        return WaveFront.ready(level,pos,face,span) && reserve(level.gameTime,face.ordinal,water)
    }

    fun tick(level: ServerLevel, pos: BlockPos, face: Direction, slot: Int, water: Int, power: Int) {
        var i = 0
        while (i < fronts.size) {
            val front = fronts[i]
            if (front.face != face || !front.advance(level)) fronts.removeAt(i) else i++
        }
        if (pending > 0) {
            invalidate(level.gameTime,face.ordinal,water)
            if (pending > 0 && !WaveFront.ready(level,pos,face,span)) pending = 0
            return
        }
        if (rising(if (water < unit) -1 else power)) request(level,pos,face,slot,water)
    }

    fun paid(level: ServerLevel, pos: BlockPos, face: Direction, mb: Int) {
        if (mb <= 0 || mb != committed || direction != face.ordinal) return
        committed = 0
        val front = WaveFront(pos,face,span,radius(mb),reach(mb),mb/unit,level.gameTime)
        if (front.advance(level)) fronts.add(front)
    }

    companion object {
        fun use(level: Level, root: BlockPos, player: Player, hit: BlockHitResult,
                host: MicroWaterparkBlockEntity? = null, slot: Int = -1): InteractionResult {
            if (player.isSpectator || player.isShiftKeyDown || !player.isAlive || !player.mainHandItem.isEmpty ||
                !DivingPlatform.freeHand(player) || hit.type != HitResult.Type.BLOCK || hit.isInside || !level.isLoaded(root))
                return InteractionResult.PASS
            val work = if (host == null) level.machine(root) else null
            val cell = host?.grid?.get(slot)
            val device = work?.cycle?.wave ?: cell?.wave ?: return InteractionResult.PASS
            if (level !is ServerLevel) return InteractionResult.SUCCESS
            if (!level.mayInteract(player,root) || host != null && (host.readOnly || host.isRemoved)) return InteractionResult.FAIL
            val facing = work?.facing ?: requireNotNull(cell).face.direction
            val water = work?.cycle?.water ?: requireNotNull(cell).water
            if (device.request(level,root,facing,slot,water) && host != null) MicroWaterWorld.wake(level,root)
            return InteractionResult.CONSUME
        }
    }
}
