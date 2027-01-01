package net.omori_sunny.create_waterparked.content.micro

import net.minecraft.core.BlockPos
import net.minecraft.server.TickTask
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.pattern.BlockInWorld
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.ArrayVoxelShape
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.BlockSnapshot
import net.neoforged.neoforge.event.EventHooks
import net.neoforged.neoforge.event.level.BlockEvent
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.pump.CreativePumpOrientation
import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import kotlin.math.floor
import kotlin.math.abs
import kotlin.math.round

class MicroPartItem(val part: MicroPartDef) : Item(Properties().stacksTo(64)) {
    override fun useOn(context: UseOnContext) = MicroEdit.tryPlace(context,this)
}

object MicroVoxelShapes {
    val boxes = Array(27) { i ->
        val x = i%3; val y = i/9; val z = i/3%3
        Shapes.box(x/3.0,y/3.0,z/3.0,(x+1)/3.0,(y+1)/3.0,(z+1)/3.0)
    }

    private val thirds = DoubleArray(4) { it / 3.0 }
    private class OccupiedCells(grid: BitSetDiscreteVoxelShape) :
        ArrayVoxelShape(grid,thirds,thirds,thirds)

    // Use one native voxel grid to preserve holes and disconnected cells.
    // A single vanilla optimize pass emits the same ordered collision boxes.
    fun union(mask: Int): VoxelShape {
        var bits = mask and ((1 shl boxes.size)-1)
        if (bits == 0) return Shapes.empty()
        if (bits.countOneBits() == 1) return boxes[bits.countTrailingZeroBits()]
        val grid = BitSetDiscreteVoxelShape(3,3,3)
        while (bits != 0) {
            val i = bits.countTrailingZeroBits()
            grid.fill(i%3,i/9,i/3%3)
            bits = bits and (bits-1)
        }
        return OccupiedCells(grid).optimize()
    }
}

/** Local coordinates avoid rounding world positions and wrapping at negative host boundaries. */
internal object MicroPlacement {
    private const val EPS = 1e-5
    fun pumpOutlet(clickedFace: MicroFace, target: MicroCell): MicroFace? {
        val outlet = clickedFace.back
        return outlet.takeIf { MicroCell(CREATIVE_PUMP.word(outlet)).feeds(outlet,target) }
    }

    fun index(p: MicroPoint, d: MicroFace, adjacent: Boolean = false): Int {
        fun axis(t: Double, normal: Int): Int {
            if (adjacent && normal != 0) return if (normal > 0) 0 else 2
            val n = t * 3
            val snapped = if (abs(n-round(n)) <= 3*EPS) round(n) else n
            return floor(snapped - normal*EPS).toInt().coerceIn(0,2)
        }
        return axis(p.x,d.dx) + 3*axis(p.z,d.dz) + 9*axis(p.y,d.dy)
    }
    fun occupied(p: MicroPoint, d: MicroFace, mask: Int, inside: Boolean): Int? {
        val preferred = index(p,d)
        fun onFace(t: Double, cell: Int, normal: Int): Boolean = when {
            normal == 0 || inside -> t*3 in cell-3*EPS..cell+1+3*EPS
            else -> abs(t*3 - cell - (if (normal > 0) 1 else 0)) <= 3*EPS
        }
        fun matches(i: Int) = mask and (1 shl i) != 0 && onFace(p.x,i%3,d.dx) &&
            onFace(p.y,i/9,d.dy) && onFace(p.z,i/3%3,d.dz)
        if (matches(preferred)) return preferred
        return (0..26).firstOrNull(::matches)
    }
}

object MicroEdit {
    private fun BlockHitResult.local() = MicroPoint(location.x-blockPos.x, location.y-blockPos.y, location.z-blockPos.z)
    fun selected(hit: BlockHitResult, be: MicroWaterparkBlockEntity): Int? {
        if (hit.blockPos != be.blockPos || be.isRemoved || be.readOnly) return null
        return MicroPlacement.occupied(hit.local(),hit.direction.micro,be.grid.occupied,hit.isInside)
    }
    fun cellAt(hit: BlockHitResult, outside: Boolean): MicroCoord {
        val cell = MicroCoord(hit.blockPos.asLong(),MicroPlacement.index(hit.local(),hit.direction.micro))
        return if (outside) cell.next(hit.direction.micro) else cell
    }
    private fun sight(player: Player, pos: BlockPos): BlockHitResult? {
        if (!player.level().isLoaded(pos)) return null
        val hit = player.pick(player.blockInteractionRange(),1f,false) as? BlockHitResult ?: return null
        return hit.takeIf { it.type == HitResult.Type.BLOCK && it.blockPos == pos }
    }
    private fun validPos(player: Player, pos: BlockPos): Boolean {
        val world = player.level()
        return !player.isSpectator && world.isLoaded(pos) && world.worldBorder.isWithinBounds(pos) &&
            !world.isOutsideBuildHeight(pos) && world.mayInteract(player,pos)
    }
    private fun validHit(player: Player, hit: BlockHitResult): Boolean {
        val p = hit.local()
        return validPos(player,hit.blockPos) && player.canInteractWithBlock(hit.blockPos,1.0) &&
            (0..2).all { p[it] in -1e-5..1.00001 } && player.eyePosition.distanceTo(hit.location) <= player.blockInteractionRange()+1.0
    }
    internal data class Placement(val cell: MicroCoord, val inherited: MicroFace?)
    internal fun resolve(ctx: UseOnContext, player: Player, item: MicroPartItem): Placement? {
        val world = ctx.level
        val stack = ctx.itemInHand
        if (world !== player.level() || stack.isEmpty || stack.item !== item || player.getItemInHand(ctx.hand) !== stack) return null
        val hit = BlockHitResult(ctx.clickLocation,ctx.clickedFace,ctx.clickedPos,ctx.isInside)
        if (!validHit(player,hit) || !MicroRegistry.block.get().isEnabled(world.enabledFeatures())) return null
        if (!player.mayBuild() && !stack.canPlaceOnBlockInAdventureMode(BlockInWorld(world,hit.blockPos,false))) return null
        val placement = BlockPlaceContext(ctx)
        val source = world.getBlockEntity(hit.blockPos) as? MicroWaterparkBlockEntity
        var inherited: MicroFace? = null
        val cell = if (source != null) {
            val slot = selected(hit,source) ?: return null
            val old = source.grid[slot] ?: return null
            if (item.part == CREATIVE_PUMP) inherited = MicroPlacement.pumpOutlet(ctx.clickedFace.micro,old)
            if (item.part == FLUME_SPILLWAY && old.part == FLUME_SPILLWAY &&
                MicroSpillway.joins(old.face,ctx.clickedFace.micro,old.face)) {
                if (!world.isClientSide) {
                    val actual = sight(player,hit.blockPos) ?: return null
                    if (selected(actual,source) != slot || actual.direction != ctx.clickedFace) return null
                }
                inherited = old.face
            }
            MicroCoord(hit.blockPos.asLong(),slot).next(ctx.clickedFace.micro)
        } else {
            MicroCoord(placement.clickedPos.asLong(),MicroPlacement.index(hit.local(),ctx.clickedFace.micro,!placement.replacingClickedOnBlock()))
        }
        if (item.part == CREATIVE_PUMP && inherited == null) inherited = placement.nearestLookingDirection.opposite.micro
        val pos = BlockPos.of(cell.host)
        if (!validPos(player,pos) || !player.mayUseItemAt(pos,ctx.clickedFace,stack)) return null
        val old = world.getBlockState(pos)
        val be = world.getBlockEntity(pos)
        if (old.block === MicroRegistry.block.get()) {
            if (be !is MicroWaterparkBlockEntity || be.isRemoved || be.readOnly || be.grid[cell.index] != null) return null
        } else {
            if (be != null || old.hasBlockEntity()) return null
            val dest = if (placement.clickedPos == pos) placement else BlockPlaceContext.at(placement,pos,ctx.clickedFace)
            if (dest.clickedPos != pos || !dest.canPlace() || !old.canBeReplaced(dest) ||
                !MicroRegistry.block.get().defaultBlockState().canSurvive(world,pos)) return null
        }
        val box = MicroVoxelShapes.boxes[cell.index].move(pos.x.toDouble(),pos.y.toDouble(),pos.z.toDouble())
        return Placement(cell,inherited).takeIf { world.isUnobstructed(null,box) }
    }

    fun tryPlace(ctx: UseOnContext, item: MicroPartItem): InteractionResult {
        val player = ctx.player ?: return InteractionResult.PASS
        val (target,inherited) = resolve(ctx,player,item) ?: return if (item.part == FLUME_SPILLWAY)
            InteractionResult.FAIL else InteractionResult.PASS
        if (ctx.level.isClientSide) return InteractionResult.sidedSuccess(true)
        val world = ctx.level as? ServerLevel ?: return InteractionResult.PASS
        val stack = ctx.itemInHand
        val d = ctx.clickedFace.micro
        val face = inherited ?: when { item.part.horizontal -> player.direction.micro; item.part == FLUID_PORT -> d.back; else -> d }
        val pos = BlockPos.of(target.host)
        val snapshot = BlockSnapshot.create(world.dimension(),world,pos,Block.UPDATE_ALL)
        val old = world.getBlockEntity(pos) as? MicroWaterparkBlockEntity
        val revision = old?.revision ?: 0
        val state = old?.blockState?.cycle(MicroWaterparkBlock.REVISION) ?: MicroRegistry.block.get().defaultBlockState()
        val captured = world.captureBlockSnapshots
        // The state transition must be the first write: CommonHooks captures the old grid here.
        if (!world.setBlock(pos,state,Block.UPDATE_ALL)) return InteractionResult.FAIL
        fun rollback(): InteractionResult {
            val restoring = world.restoringBlockSnapshots
            try {
                world.captureBlockSnapshots = false
                world.restoringBlockSnapshots = true
                snapshot.restore()
            } finally {
                world.restoringBlockSnapshots = restoring
                world.captureBlockSnapshots = captured
            }
            return InteractionResult.FAIL
        }
        val be = world.getBlockEntity(pos) as? MicroWaterparkBlockEntity ?: return rollback()
        if ((old != null && old !== be) || be.isRemoved || be.readOnly || be.revision != revision ||
            be.grid[target.index] != null || !be.grid.put(target.index,item.part.word(face))) return rollback()
        val placed = be.grid[target.index] ?: return rollback()
        if (!captured && (EventHooks.onBlockPlace(player,snapshot,ctx.clickedFace) ||
                world.getBlockEntity(pos) !== be || be.grid[target.index] !== placed)) return rollback()
        stack.consume(1,player)
        // tell (not execute) queues behind CommonHooks. Restoring a snapshot replaces the cell.
        fun publish() {
            if (world.server.getLevel(world.dimension()) !== world || !world.isLoaded(pos) ||
                world.getBlockEntity(pos) !== be || be.isRemoved || be.grid[target.index] !== placed) return
            be.publishStructureChange()
            world.playSound(null,pos,SoundEvents.COPPER_PLACE,SoundSource.BLOCKS,.6f,1.35f)
            world.gameEvent(player,GameEvent.BLOCK_PLACE,pos)
        }
        if (captured) world.server.tell(TickTask(world.server.tickCount,::publish)) else publish()
        return InteractionResult.CONSUME
    }

    private fun rotated(c: MicroCell, d: MicroFace, connected: Boolean): Int {
        val f = c.face
        return when (c.part) {
            COPPER_PIPE -> c.word xor (d.bit shl 11)
            FLUME -> when {
                d.dy != 0 -> c.word
                c.mode && f == d -> c.word and MicroPartDef.MODE.inv()
                connected || c.blocked(d) -> c.word xor (d.bit shl 11)
                else -> c.facing(d) or MicroPartDef.MODE
            }
            GLASS_PIPE -> c.facing(when { f.dx != 0 -> MicroFace.U; f.dy != 0 -> MicroFace.N; else -> MicroFace.E })
            CREATIVE_PUMP -> c.facing(CreativePumpOrientation.wrenchRotate(f.direction,d.direction).micro)
            FOUNTAIN_NOZZLE -> c.facing(f.nextNozzleFace())
            else -> c.facing(MicroFace.entries[(f.ordinal+1) % if (c.part.horizontal) 4 else 6])
        }
    }

    fun tryEdit(player: Player, hit: BlockHitResult, stack: ItemStack, wrench: Boolean, remove: Boolean): InteractionResult {
        val pos = hit.blockPos
        if (!validHit(player,hit) || !player.mayBuild() || !player.mayUseItemAt(pos,hit.direction,stack)) return InteractionResult.PASS
        val be = player.level().getBlockEntity(pos) as? MicroWaterparkBlockEntity ?: return InteractionResult.PASS
        val index = selected(hit,be) ?: return InteractionResult.PASS
        val c = be.grid[index] ?: return InteractionResult.PASS
        val face = hit.direction.micro
        val word = when {
            remove -> c.word
            wrench -> rotated(c,face,be.connections[index] and face.bit != 0)
            c.part == COPPER_VALVE -> c.word xor MicroPartDef.OPEN
            c.part == FLUID_PORT -> c.word xor MicroPartDef.MODE
            c.part == SHOWERHEAD -> c.word xor MicroPartDef.SLANT
            c.part == BRASS_PUMP -> c.word
            else -> return InteractionResult.PASS
        }
        if (!remove && word == c.word && (wrench || c.manual >= 200)) return InteractionResult.PASS
        val world = player.level() as? ServerLevel ?: return InteractionResult.sidedSuccess(true)
        val fixture = c.part.fixture
        if (!remove && fixture != null && word != c.word) {
            val added = MicroFixtureCollision.added(index,fixture,c.face.ordinal,(word ushr 8) and 3)
            if (!added.isEmpty && !world.isUnobstructed(null,added.move(pos.x.toDouble(),pos.y.toDouble(),pos.z.toDouble()))) {
                ParkFeedback.error(player)
                return InteractionResult.FAIL
            }
        }
        val revision = be.revision
        if (remove) {
            if (NeoForge.EVENT_BUS.post(BlockEvent.BreakEvent(world,pos,be.blockState,player)).isCanceled) return InteractionResult.FAIL
        } else if (EventHooks.onBlockPlace(player,BlockSnapshot.create(world.dimension(),world,pos),hit.direction)) return InteractionResult.FAIL
        if (be.revision != revision || be.isRemoved || world.getBlockEntity(pos) !== be || be.grid[index] !== c) return InteractionResult.FAIL
        val capture = world.captureBlockSnapshots
        try {
            world.captureBlockSnapshots = false
            when {
                remove -> removeOne(world,be,player,index,true)
                word != c.word -> {
                    c.word = word
                    if (c.part == FOUNTAIN_NOZZLE || c.part.fixture != null) {
                        // A structural update can be sent before the next hydraulic step.
                        c.path = emptyList(); c.pathFluid = null; c.flow = 0
                    }
                    be.structureChanged()
                }
                else -> { c.manual = 200; be.setChanged(); MicroWaterWorld.wake(world,pos) }
            }
        } finally { world.captureBlockSnapshots = capture }
        world.playSound(null,pos,SoundEvents.COPPER_HIT,SoundSource.BLOCKS,.65f,1.3f)
        return InteractionResult.CONSUME
    }

    fun breakTarget(world: ServerLevel, be: MicroWaterparkBlockEntity, player: Player): Boolean {
        val hit = sight(player,be.blockPos) ?: return false
        val index = selected(hit,be) ?: return false
        if (!player.mayBuild() || !validHit(player,hit) || !player.mayUseItemAt(be.blockPos,hit.direction,player.mainHandItem)) return false
        return removeOne(world,be,player,index,false)
    }
    private fun removeOne(world: ServerLevel, be: MicroWaterparkBlockEntity, player: Player, index: Int, refund: Boolean): Boolean {
        val removed = be.grid.remove(index) ?: return false
        MicroWaterWorld.spill(world,removed.water)
        val last = be.grid.occupied == 0
        if (last) world.removeBlock(be.blockPos,false) else be.structureChanged()
        if (!player.isCreative) {
            val stack = ItemStack(MicroRegistry.itemsByPart.getValue(removed.part).get())
            if (refund) player.inventory.placeItemBackInInventory(stack) else Block.popResource(world,be.blockPos,stack)
        }
        return last
    }
}
