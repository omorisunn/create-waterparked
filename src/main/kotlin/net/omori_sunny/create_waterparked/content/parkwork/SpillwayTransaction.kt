package net.omori_sunny.create_waterparked.content.parkwork

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.*
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.BlockSnapshot
import net.neoforged.neoforge.event.EventHooks
import net.neoforged.neoforge.event.level.BlockEvent
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.floor

/** Structural edits run on the level thread. No inventory transaction starts until the full footprint is validated. */
internal object SpillwayTransaction {
    private const val QUIET = Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_SUPPRESS_DROPS
    private val editing = WeakHashMap<Level,MutableSet<BlockPos>>()
    fun busy(world: Level,pos: BlockPos) = !world.isClientSide && editing[world]?.contains(pos)==true
    private fun available(world: Level,p: BlockPos) = !world.isOutsideBuildHeight(p) && world.worldBorder.isWithinBounds(p) && world.isLoaded(p)
    private fun replaceable(state: BlockState) = !state.hasBlockEntity() && state.canBeReplaced() && state.fluidState.isEmpty
    private fun Player.permits(world: Level,p: BlockPos,side: Direction,stack: ItemStack) =
        !isSpectator && mayBuild() && world.mayInteract(this,p) && mayUseItemAt(p,side,stack)
    private fun hit(player: Player,pos: BlockPos): BlockHitResult? {
        if (!player.canInteractWithBlock(pos,0.0) || player.isSpectator || !player.mayBuild()) return null
        val result=player.pick(player.blockInteractionRange(),1f,false) as? BlockHitResult ?: return null
        return result.takeIf { it.type==HitResult.Type.BLOCK && it.blockPos==pos }
    }
    private fun positions(pos: BlockPos,face: Direction,layout: SpillwayLayout) = layout.tiles.associateBy { pos.local(it.i,it.j,face) }
    private fun owns(root: SpillwayData,cell: SpillwayData?,t: SpillwayLayout.Tile): Boolean =
        cell != null && !cell.readOnly && !cell.be.isRemoved && cell.id==root.id && cell.i==t.i && cell.j==t.j &&
            cell.face==root.face && cell.rootPos==root.pos && (cell===root || cell.machine==null &&
            cell.be.blockState===SpillwayCell.state(root.layout,root.face,t))

    fun canPlace(ctx: BlockPlaceContext,layout: SpillwayLayout,face: Direction): Boolean {
        val world=ctx.level
        for ((p,t) in positions(ctx.clickedPos,face,layout)) {
            if (!available(world,p) || ctx.player?.permits(world,p,ctx.clickedFace,ctx.itemInHand)==false) return false
            if (p==ctx.clickedPos) continue
            if (!replaceable(world.getBlockState(p))) return false
            if (layout.kind==WorkKind.FLUME_SPILLWAY) {
                if (!world.isUnobstructed(SpillwayCell.state(layout,face,t),p,CollisionContext.empty())) return false
            } else if (!world.isUnobstructed(null,layout.basinShell(t,face,0).basinShape().move(
                    p.x.toDouble(),p.y.toDouble(),p.z.toDouble()))) return false
        }
        return true
    }
    /** First placement is already inside BlockItem's CommonHooks snapshot and item consumption. */
    fun place(world: ServerLevel,pos: BlockPos,first: ()->Boolean): Boolean {
        val placed=mutableListOf(BlockSnapshot.create(world.dimension(),world,pos))
        val captured=world.captureBlockSnapshots
        val start=world.capturedBlockSnapshots.size
        if (!first()) return false
        var committed=false
        try {
            val root=world.spillAt(pos) ?: return false
            val tiles=positions(pos,root.face,root.layout)
            for ((p,t) in tiles) {
                if (p==pos) continue
                if (!available(world,p) || !replaceable(world.getBlockState(p))) return false
                placed+=BlockSnapshot.create(world.dimension(),world,p)
                if (!world.setBlock(p,SpillwayCell.state(root.layout,root.face,t),Block.UPDATE_ALL)) return false
                world.spillAt(p)?.bind(root,t) ?: return false
            }
            root.be.setChanged()
            if (!captured) refresh(world,tiles.keys)
            committed=true
            return true
        } finally {
            if (!committed) {
                world.captureBlockSnapshots=false
                try {
                    rollback(world,placed)
                    if (captured) world.capturedBlockSnapshots.subList(start,world.capturedBlockSnapshots.size).clear()
                } finally { world.captureBlockSnapshots=captured }
            }
        }
    }

    private data class Change(val root: SpillwayData,val after: SpillwayLayout?,val face: Direction=root.face,
                              val links: Map<Int,Bridge> = root.bridges.toMap(),val toggle: Direction?=null)
    private fun guarded(world: ServerLevel,positions: Set<BlockPos>,action: () -> Boolean): Boolean {
        val active=editing.getOrPut(world) { mutableSetOf() }
        if (positions.any(active::contains)) return false
        active.addAll(positions)
        try { return action() } finally { active.removeAll(positions) }
    }
    private fun rollback(world: ServerLevel,snapshots: List<BlockSnapshot>) {
        val restoring=world.restoringBlockSnapshots
        world.restoringBlockSnapshots=true
        try { for (s in snapshots.asReversed()) if (!s.restore(QUIET)) s.restoreBlockEntity(world,s.pos) }
        finally { world.restoringBlockSnapshots=restoring }
    }
    private fun refresh(world: ServerLevel,positions: Collection<BlockPos>) {
        // Removed cells now notify as air. Rebuild surviving rims once, without propagating notifications.
        val basins=linkedSetOf<SpillwayData>()
        fun collect(p: BlockPos) {
            val root=world.spillAt(p)?.root() ?: return
            if (root.machine?.spec?.basin==true) basins.add(root)
        }
        for (p in positions) {
            collect(p)
            for (side in Direction.Plane.HORIZONTAL) collect(p.relative(side))
        }
        for (root in basins) root.refreshBasin(world)
        for (p in positions) if (world.isLoaded(p)) {
            val state=world.getBlockState(p)
            world.invalidateCapabilities(p)
            world.sendBlockUpdated(p,state,state,Block.UPDATE_ALL)
            world.updateNeighborsAt(p,state.block)
            // FluidPipeBlock changes its connected sides in updateShape, not just neighborChanged.
            state.updateNeighbourShapes(world,p,Block.UPDATE_CLIENTS)
            world.updateNeighbourForOutputSignal(p,state.block)
            world.spillAt(p)?.let { data -> data.updatePorts(world); data.be.sendData() }
        }
    }
    private fun resize(root: SpillwayData,layout: SpillwayLayout,links: Map<Int,Bridge>) {
        val cycle=root.machine!!.cycle
        root.rev++
        root.bridges.clear(); root.bridges.putAll(links)
        cycle.layout=layout
        root.lost+=cycle.take(cycle.water-layout.capacity,true)
        root.checkStructure=true
        root.shell=null; root.frame=null
        root.machine!!.changed()
    }
    private fun apply(world: Level,player: Player,hit: BlockHitResult,changes: List<Change>,
                      building: ItemStack?=null,medium: BlockPos?=null,breaking: Boolean=false,preview: Boolean=false,
                      originalBreak: Boolean=false): Boolean {
        val before=linkedMapOf<BlockPos,SpillwayData>()
        val states=linkedMapOf<BlockPos,BlockState>()
        val binds=linkedMapOf<BlockPos,Pair<SpillwayData,SpillwayLayout.Tile>>()
        val shapes=hashMapOf<BlockPos,VoxelShape>()
        for ((root,next,face,_,toggle) in changes) {
            if (root.readOnly || root.legacy || root.be.isRemoved || root.rev==Long.MAX_VALUE) return false
            for ((p,t) in positions(root.pos,root.face,root.layout)) {
                if (!available(world,p)) return false
                val cell=world.spillAt(p)
                if (!owns(root,cell,t) || cell!!.rev!=root.rev || before.put(p,cell)!=null) return false
                states[p]=Blocks.AIR.defaultBlockState()
            }
            if (next==null) continue
            if (!breaking && next.capacity < root.machine!!.cycle.water) return false
            val state=root.be.blockState.setValue(FACING,face)
            for ((p,t) in positions(root.pos,face,next)) {
                states[p]=when {
                    p!=root.pos -> SpillwayCell.state(next,face,t)
                    toggle!=null -> state.cycle(FlumeBlock.caps.getValue(toggle))
                    else -> state
                }
                if (next.kind!=WorkKind.FLUME_SPILLWAY) shapes[p]=next.basinShell(t,face,0).basinShape()
                binds[p]=root to t
            }
        }
        if (medium!=null) {
            val root=changes.single().root
            val state=root.be.blockState
            states[medium]=if (root.layout.kind==WorkKind.FLUME)
                state.setValue(FlumeBlock.caps.getValue(hit.direction.opposite),false) else state
            if (root.layout.kind!=WorkKind.FLUME_SPILLWAY) {
                val inward=if (hit.direction==root.face.clockWise) 1 else 2
                shapes[medium]=root.layout.basinShell(root.layout.tile(0,0),root.face,inward).basinShape()
            }
        }
        for ((p,state) in states) {
            if (!available(world,p) || !player.permits(world,p,hit.direction,building ?: player.mainHandItem)) return false
            val old=world.getBlockState(p)
            if (p !in before && !replaceable(old)) return false
            if (!state.isAir && (old!==state || p in shapes)) {
                val delta=Shapes.join(shapes[p] ?: state.getCollisionShape(world,p),old.getCollisionShape(world,p),BooleanOp.ONLY_FIRST)
                if (!world.isUnobstructed(null,delta.move(p.x.toDouble(),p.y.toDouble(),p.z.toDouble()))) return false
            }
        }
        if (preview) return true
        if (world !is ServerLevel) return false
        val snapshots=states.keys.map { BlockSnapshot.create(world.dimension(),world,it,Block.UPDATE_ALL) }
        val captured=world.captureBlockSnapshots
        val success=guarded(world,states.keys) {
            world.captureBlockSnapshots=false
            var committed=false
            try {
                if (breaking) for (s in snapshots) {
                    if (originalBreak && s.pos==hit.blockPos) continue
                    if (NeoForge.EVENT_BUS.post(BlockEvent.BreakEvent(world,s.pos,s.state,player)).isCanceled) return@guarded false
                }
                if (before.any { (p,c) -> world.spillAt(p)!==c || c.be.isRemoved }) return@guarded false
                for ((p,state) in states.entries.sortedBy { (_,state) -> state.block is ParkworkBlock }) {
                    if (world.getBlockState(p)!==state && !world.setBlock(p,state,QUIET)) return@guarded false
                }
                if (medium==null) for ((root,next,_,links) in changes) if (next!=null) resize(root,next,links)
                for ((p,pair) in binds) {
                    val cell=world.spillAt(p) ?: return@guarded false
                    cell.bind(pair.first,pair.second); cell.frame=null; cell.shell=null
                }
                if (!breaking && EventHooks.onMultiBlockPlace(player,snapshots,hit.direction)) return@guarded false
                if (states.any { (p,s) -> world.getBlockState(p)!==s } || binds.any { (p,b) -> !owns(b.first,world.spillAt(p),b.second) }) return@guarded false
                committed=true
                true
            } finally {
                try { if (!committed) rollback(world,snapshots) } finally { world.captureBlockSnapshots=captured }
            }
        }
        if (success) building?.consume(1,player)
        refresh(world,states.keys)
        return success
    }
    private fun outward(world: Level,hit: BlockHitResult): BlockHitResult {
        if (!hit.direction.axis.isHorizontal) return hit
        val root=world.spillAt(hit.blockPos)?.root() ?: return hit
        if (root.layout.kind==WorkKind.FLUME_SPILLWAY) return hit
        return hit.withDirection(root.layout.wall(root.face,hit.location.subtract(Vec3.atLowerCornerOf(root.pos)),hit.direction))
    }
    private data class Extension(val changes: List<Change>,val sign: Int,val target: BlockPos,val medium: BlockPos?=null)
    private fun extension(world: Level,hit: BlockHitResult,stack: ItemStack): Extension? {
        val cell=world.spillAt(hit.blockPos) ?: return null
        val root=cell.root() ?: return null
        if (stack.isEmpty || stack.item!==root.be.blockState.block.asItem()) return null
        val sign=when (hit.direction) { root.face.clockWise -> 1; root.face.counterClockWise -> -1; else -> return null }
        val old=root.layout
        if (old.bridged(sign) || cell.i != (if (sign<0) old.columns.first else old.columns.last)) return null
        val target=root.pos.local(cell.i+sign,0,root.face)
        if (!available(world,target)) return null
        val other=world.spillAt(target)?.root()
        return when {
            old.size==WorkSize.MEDIUM -> {
                if (old.kind==WorkKind.FLUME && !root.machine!!.open(hit.direction)) return null
                Extension(listOf(Change(root,old)),sign,target,target)
            }
            other!=null -> {
                if (other===root || other.face!=root.face || other.layout.kind!=old.kind || other.layout.size!=old.size || other.pos.y!=root.pos.y) return null
                val d=(other.pos.x-root.pos.x)*root.face.clockWise.stepX+(other.pos.z-root.pos.z)*root.face.clockWise.stepZ
                if (other.pos!=root.pos.local(d,0,root.face) || (if (sign>0) old.gapTo(other.layout,d) else other.layout.gapTo(old,-d))!=16) return null
                val id=if (world.isClientSide) root.id else UUID.randomUUID()
                val a=Change(root,old.bridge(sign) ?: return null,links=root.bridges+(sign to Bridge(id,other.id,d)))
                val b=Change(other,other.layout.bridge(-sign) ?: return null,links=other.bridges+(-sign to Bridge(id,root.id,-d)))
                Extension(listOf(a,b),sign,target)
            }
            else -> Extension(listOf(Change(root,old.extend(sign) ?: return null)),sign,target)
        }
    }
    data class Preview(val target: BlockPos,val state: BlockState,val pieces: Map<BlockPos,SpillwayShell>)
    fun preview(world: Level,player: Player,request: BlockHitResult,stack: ItemStack): Preview? {
        val hit=outward(world,request)
        val plan=extension(world,hit,stack) ?: return null
        if (!apply(world,player,hit,plan.changes,stack,plan.medium,preview=true)) return null
        val root=plan.changes.first().root
        val layout=root.layout
        val added=layout.added(plan.sign)
        val pieces=linkedMapOf<BlockPos,SpillwayShell>()
        val outside=world.spillAt(plan.target.relative(hit.direction))?.root()
        val join=if (plan.changes.size==2) true else if (outside==null) false else {
            val origin=plan.medium ?: root.pos
            val next=plan.changes.first().after!!
            next.touches(outside.layout,plan.sign,origin,outside.pos,root.face,outside.face) &&
                (layout.kind!=WorkKind.FLUME || root.machine!!.open(hit.direction) && outside.machine!!.open(hit.direction.opposite))
        }
        val caps=if (plan.medium==null) root.basinCaps() else root.basinCaps() and (1 shl hit.direction.opposite.ordinal).inv()
        for (t in layout.previewTiles(plan.sign)) {
            val edges=SpillwayLayout.encodeEdges(!join && plan.sign<0 && t.x0+16*t.i==added.first,
                !join && plan.sign>0 && t.x1+16*t.i==added.last+1,t.j==layout.rows.first,t.j==layout.rows.last)
            pieces[root.pos.local(t.i,t.j,root.face)]=SpillwayShell(root.face,layout.size.span,t.x0,t.x1,t.z0,t.z1,
                edges,0,16*t.j-layout.z0,layout.kind,caps,plan.medium!=null && layout.kind!=WorkKind.FLUME_SPILLWAY)
        }
        return Preview(plan.target,root.be.blockState,pieces)
    }
    fun extend(world: ServerLevel,player: Player,hand: InteractionHand,request: BlockHitResult): Boolean {
        val actual=hit(player,request.blockPos) ?: return false
        if (actual.direction!=request.direction) return false
        val hit=outward(world,actual)
        val stack=player.getItemInHand(hand)
        val plan=extension(world,hit,stack) ?: return false
        val success=apply(world,player,hit,plan.changes,stack,plan.medium)
        if (success) world.playSound(null,hit.blockPos,SoundEvents.COPPER_PLACE,SoundSource.BLOCKS,1f,1f)
        return success
    }
    fun rotate(world: ServerLevel,pos: BlockPos,player: Player): Boolean {
        val hit=hit(player,pos) ?: return false
        val root=world.spillAt(pos)?.root() ?: return false
        val change=if (root.layout.kind==WorkKind.FLUME && hit.direction.axis.isHorizontal) {
            Change(root,root.layout,toggle=outward(world,hit).direction)
        } else {
            if (root.bridges.isNotEmpty()) return false
            val nextFace=root.face.clockWise
            Change(root,root.layout.oriented(nextFace.turn),nextFace)
        }
        if (!apply(world,player,hit,listOf(change))) return false
        IWrenchable.playRotateSound(world,pos)
        return true
    }
    fun cut(world: ServerLevel,pos: BlockPos,player: Player,harvest: Boolean,wrench: Boolean): Boolean {
        val hit=hit(player,pos) ?: return false
        val root=world.spillAt(pos)?.root() ?: return false
        val right=root.face.clockWise
        val dx=hit.location.x-root.pos.x-.5-hit.direction.stepX*1e-5
        val dz=hit.location.z-root.pos.z-.5-hit.direction.stepZ*1e-5
        val cut=root.layout.cut(floor(8+16*(dx*right.stepX+dz*right.stepZ)).toInt())
        var refund=cut.refund
        val links=root.bridges.toMutableMap()
        val changes=mutableListOf<Change>()
        for ((sign,b) in root.bridges) if (cut.remaining?.bridged(sign)!=true) {
            val other=world.spillAt(root.pos.local(b.distance,0,root.face)) ?: return false
            if (other.machine==null || other.id!=b.partner || other.bridges[-sign]!=Bridge(b.id,root.id,-b.distance)) return false
            if (sign<0) refund++
            changes+=Change(other,other.layout.unlink(-sign),links=other.bridges-(-sign))
            links.remove(sign)
        }
        changes+=Change(root,cut.remaining,links=links)
        val block=root.be.blockState.block
        if (!apply(world,player,hit,changes,breaking=true,originalBreak=!wrench)) return false
        if (harvest && !player.isCreative && world.gameRules.getBoolean(GameRules.RULE_DOBLOCKDROPS)) {
            val stack=ItemStack(block,refund)
            if (wrench) player.inventory.placeItemBackInInventory(stack) else Block.popResource(world,pos,stack)
        }
        if (wrench) IWrenchable.playRemoveSound(world,pos)
        return true
    }

    fun orphan(world: ServerLevel,pos: BlockPos) { guarded(world,setOf(pos)) { world.removeBlock(pos,false) } }
    /** Rebind copies only when all cells are present. The first loaded half of a bridge may see its partner later. */
    private fun rekey(world: ServerLevel,root: SpillwayData): Boolean {
        val tiles=positions(root.pos,root.face,root.layout)
        if (tiles.any { (p,t) -> !owns(root,world.spillAt(p),t) }) return false
        val id=UUID.randomUUID()
        for ((s,b) in root.bridges) {
            val other=world.spillAt(root.pos.local(b.distance,0,root.face)) ?: return false
            if (other.machine==null || other.readOnly || other.id!=b.partner || other.bridges[-s]!=Bridge(b.id,root.id,-b.distance)) return false
        }
        for ((s,b) in root.bridges) {
            val other=world.spillAt(root.pos.local(b.distance,0,root.face))!!
            val pairId=UUID.randomUUID()
            root.bridges[s]=b.copy(id=pairId)
            other.bridges[-s]=Bridge(pairId,id,-b.distance); other.be.setChanged()
        }
        root.id=id; root.rev++
        for ((p,t) in tiles) world.spillAt(p)!!.bind(root,t)
        refresh(world,tiles.keys)
        return true
    }
    /** An unloaded chunk is not evidence of an orphan. Old proxy IDs are checked in WORLD axes. */
    fun validate(world: ServerLevel,root: SpillwayData): Boolean {
        if (busy(world,root.pos)) return false
        if (root.copied && !rekey(world,root)) return false
        if (!root.checkStructure && !root.legacy && (world.gameTime+root.pos.asLong())%100L!=0L) return true
        root.checkStructure=false
        val pending=Pending.get(world)
        if (pending.take(root.pos,root.id,root.rev)) { forced(world,root.pos); orphan(world,root.pos); return false }
        for ((s,b) in root.bridges.toMap()) {
            val p=root.pos.local(b.distance,0,root.face)
            if (!world.isLoaded(p)) continue
            val other=world.spillAt(p)
            if (other?.readOnly==true) continue
            if (other?.id!=b.partner || other.bridges[-s]?.id!=b.id) resize(root,root.layout.unlink(s),root.bridges-s)
        }
        var complete=true
        val changed=mutableSetOf<BlockPos>()
        for (t in root.layout.tiles) {
            val p=root.pos.local(t.i,t.j,root.face)
            if (p==root.pos) continue
            if (!world.isLoaded(p)) { complete=false; continue }
            val state=world.getBlockState(p)
            if (root.legacy && state.block is ParkworkProxyBlock) {
                val proxy=state.block as ParkworkProxyBlock
                val c=t.offset(root.face.turn)
                if (state!==proxy.part(c,root.layout.size,root.layout.kind==WorkKind.FLUME) || proxy.anchor(p,state)!=root.pos) return false
                if (!guarded(world,setOf(p)) { world.setBlock(p,SpillwayCell.state(root.layout,root.face,t),QUIET) }) return false
                world.spillAt(p)?.bind(root,t) ?: return false
                changed+=p
            }
            val cell=world.spillAt(p)
            if (cell?.readOnly==true) return false
            if (cell!=null && cell.id==root.id && cell.rev<root.rev && cell.machine==null && cell.face==root.face &&
                cell.i==t.i && cell.j==t.j && state!==SpillwayCell.state(root.layout,root.face,t)) {
                // A force-removed bridge retracts its partner's half inside the very same occupied cell.
                val wanted=SpillwayCell.state(root.layout,root.face,t)
                if (!guarded(world,setOf(p)) { world.setBlock(p,wanted,QUIET) }) return false
                cell.shell=null; cell.frame=null
            }
            if (!owns(root,cell,t)) {
                if (!root.legacy) { forced(world,root.pos); orphan(world,root.pos) }
                return false
            }
            if (cell!!.rev!=root.rev || cell.shell==null || root.resuming) {
                if (cell.rev!=root.rev) { cell.shell=null; cell.frame=null; cell.bind(root,t) }
                changed+=p
            }
        }
        root.resuming=false
        if (root.legacy && complete) { root.legacy=false; root.be.setChanged(); changed+=root.pos }
        if (changed.isNotEmpty()) refresh(world,changed)
        return !root.legacy
    }
    /** No pixel information on command/explosion. Only matched UUIDs may be removed or unlinked. */
    fun forced(world: ServerLevel,pos: BlockPos,explosion: Explosion?=null) {
        if (world.restoringBlockSnapshots || busy(world,pos)) return
        val cell=world.spillAt(pos) ?: return
        if (cell.readOnly) return
        val root=if (cell.machine!=null) cell else world.spillAt(cell.rootPos)
        if (root==null && !world.isLoaded(cell.rootPos)) { Pending.get(world).add(cell.rootPos,cell.id,cell.rev); return }
        if (root?.machine==null || root.id!=cell.id || root.readOnly || root.rev!=cell.rev) return
        val cells=positions(root.pos,root.face,root.layout)
        val block=root.be.blockState.block
        val count=1+root.layout.left+root.layout.right+root.bridges.size
        guarded(world,cells.keys) {
            for ((s,b) in root.bridges) {
                val other=world.spillAt(root.pos.local(b.distance,0,root.face)) ?: continue
                if (other.machine!=null && other.id==b.partner && other.bridges[-s]?.id==b.id && !other.readOnly)
                    resize(other,other.layout.unlink(-s),other.bridges-(-s))
            }
            for ((p,t) in cells) if (p!=pos && world.isLoaded(p)) {
                val state=world.getBlockState(p)
                if (owns(root,world.spillAt(p),t) || root.legacy && state.block is ParkworkProxyBlock &&
                    state===ParkworkRegistry.proxy.get().part(t.offset(root.face.turn),root.layout.size,root.layout.kind==WorkKind.FLUME)) world.removeBlock(p,false)
            }
            if (explosion!=null && block.canDropFromExplosion(cell.be.blockState,world,pos,explosion)) {
                val drops=if (explosion.blockInteraction==Explosion.BlockInteraction.DESTROY_WITH_DECAY)
                    (0 until count).count { world.random.nextFloat()<=1f/explosion.radius() } else count
                if (drops>0) Block.popResource(world,pos,ItemStack(block,drops))
                world.removeBlock(pos,false)
            }
            true
        }
    }

    /** Cells already carry their own delayed orphan record. A destroyed cell needs a reverse tombstone too. */
    private class Pending : SavedData() {
        private val records=mutableSetOf<Triple<BlockPos,UUID,Long>>()
        fun add(pos: BlockPos,id: UUID,rev: Long) { records+=Triple(pos,id,rev); setDirty() }
        fun take(pos: BlockPos,id: UUID,rev: Long) = records.remove(Triple(pos,id,rev)).also { if (it) setDirty() }
        override fun save(tag: CompoundTag,provider: HolderLookup.Provider): CompoundTag {
            val list=ListTag()
            for ((p,id,rev) in records) list.add(CompoundTag().also { it.putLong("P",p.asLong()); it.putUUID("Id",id); it.putLong("Rev",rev) })
            tag.put("Broken",list); return tag
        }
        companion object {
            private val factory=Factory(::Pending,{ tag,_ -> Pending().also { data ->
                val list=tag.getList("Broken",10)
                for (index in list.indices) list.getCompound(index).let { if (it.hasUUID("Id")) data.records+=Triple(BlockPos.of(it.getLong("P")),it.getUUID("Id"),it.getLong("Rev")) }
            } })
            fun get(world: ServerLevel) = world.dataStorage.computeIfAbsent(factory,"create_waterparked_spillways")
        }
    }
}
