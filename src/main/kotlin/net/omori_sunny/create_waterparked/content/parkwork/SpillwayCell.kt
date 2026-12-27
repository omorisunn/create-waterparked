package net.omori_sunny.create_waterparked.content.parkwork

import com.simibubi.create.content.fluids.FluidPropagator
import com.simibubi.create.api.contraption.transformable.TransformableBlockEntity
import com.simibubi.create.api.equipment.goggles.IProxyHoveringInformation
import com.simibubi.create.content.contraptions.StructureTransform
import com.simibubi.create.foundation.blockEntity.SyncedBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.*
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.client.model.data.ModelData
import net.neoforged.neoforge.client.model.data.ModelProperty
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.network.SpillwaySlicePayload
import java.util.UUID

internal val Direction.turn get() = (get2DDataValue()+2)%4
internal fun BlockPos.local(i: Int,j: Int,face: Direction) = relative(face.clockWise,i).relative(face.opposite,j)
internal val BlockEntity.spill: SpillwayData? get() = when (this) {
    is SpillwayCellEntity -> data
    is ParkworkBlockEntity -> work.spill
    else -> null
}
internal fun BlockGetter.spillAt(pos: BlockPos) = if (this is Level && !isLoaded(pos)) null else getBlockEntity(pos)?.spill

/** Only immutable, cell-local inputs cross the chunk baking thread boundary. */
internal data class SpillwayShell(val face: Direction,val n: Int,val x0: Int,val x1: Int,val z0: Int,val z1: Int,
                                  val edges: Int,val pipes: Int,val depth: Int,
                                  val kind: WorkKind=WorkKind.FLUME_SPILLWAY,val caps: Int=0,val root: Boolean=false) {
    val left get() = edges and 1 != 0
    val right get() = edges and 2 != 0
    val front get() = edges and 4 != 0
    val back get() = edges and 8 != 0
    val start get() = x0+if (left) 2 else 0
    val end get() = x1-if (right) 2 else 0
    fun connected(d: Direction) = pipes and (1 shl d.ordinal) != 0
    companion object { val MODEL = ModelProperty<SpillwayShell>() }
}

internal data class Bridge(val id: UUID,val partner: UUID,val distance: Int) {
    fun save() = CompoundTag().also { it.putUUID("Id",id); it.putUUID("Partner",partner); it.putInt("Offset",distance) }
}

internal fun SpillwayLayout.writeFootprint(tag: CompoundTag) {
    tag.putInt("Left",left); tag.putInt("Right",right)
    if (kind==WorkKind.FLUME) tag.putInt("Corner",corner)
}

internal fun WorkSpec.readFootprint(tag: CompoundTag,links: Set<Int>) = runCatching {
    SpillwayLayout(size,tag.getInt("Left"),tag.getInt("Right"),-1 in links,1 in links,kind,tag.getInt("Corner"))
}.getOrNull()

internal class SpillwayData(val be: SyncedBlockEntity) {
    val pos get() = be.blockPos
    val face get() = be.blockState.getValue(FACING)
    val machine get() = (be as? ParkworkBlockEntity)?.work
    val layout get() = machine!!.cycle.layout!!
    var id: UUID = UUID.randomUUID()
    var rev = 0L
    var i = 0; var j = 0
    val rootPos get() = pos.local(-i,-j,face)
    val bridges = mutableMapOf<Int,Bridge>()
    var legacy = false
    var checkStructure = true
    var unknown: CompoundTag? = null
    var shell: SpillwayShell? = null
    var joins = 0
    var frame: SpillwaySlicePayload? = null
    var lost = 0L
    var copied = false
    var resuming = false
    val readOnly get() = unknown != null
    fun model() = shell?.let { ModelData.of(SpillwayShell.MODEL,it) } ?: ModelData.EMPTY
    fun bind(root: SpillwayData,t: SpillwayLayout.Tile) {
        i=t.i; j=t.j; id=root.id; rev=root.rev; copied=false; be.setChanged()
    }
    fun transform(transform: StructureTransform) {
        if (readOnly) return
        if (transform.mirror!=null && transform.mirror!=Mirror.NONE) {
            i = -i
            machine?.cycle?.let { it.layout=layout.mirror() }
            val old=bridges.toMap(); bridges.clear()
            for ((s,b) in old) bridges[-s]=b.copy(distance= -b.distance)
        }
        shell=null; frame=null; checkStructure=true
    }
    fun root(): SpillwayData? {
        val world = be.level ?: return null
        if (be.isRemoved || readOnly || copied || world.spillAt(pos) !== this || SpillwayTransaction.busy(world,pos)) return null
        if (machine != null) return this.takeUnless { legacy }
        val root = world.spillAt(rootPos) ?: return null
        if (root.machine == null || root.be.isRemoved || root.readOnly || root.legacy || root.copied || root.rev != rev || root.id != id ||
            root.face != face || i !in root.layout.columns || j !in root.layout.rows ||
            be.blockState !== SpillwayCell.state(root.layout,face,root.layout.tile(i,j))) return null
        return root
    }
    fun inlet(side: Direction?): IFluidHandler? {
        val facing = face
        fun connected() = root()?.machine?.takeIf { work -> when (work.spec.kind) {
            WorkKind.FLUME -> work.open(side)
            WorkKind.RETURN_DRAIN -> machine != null && (side == null || side == Direction.DOWN)
            else -> SpillwayLayout.inlet(facing.ordinal,side?.ordinal)
        } }
        if (connected() == null) return null
        val owner = id; val generation = rev
        return object : IFluidHandler {
            private fun current() = if (be.isRemoved || generation != rev || owner != id || facing != face) null else connected()
            override fun getTanks() = 1
            override fun getTankCapacity(tank: Int) = current()?.getTankCapacity(tank) ?: 0
            override fun getFluidInTank(tank: Int) = current()?.getFluidInTank(tank) ?: FluidStack.EMPTY
            override fun isFluidValid(tank: Int,stack: FluidStack) = current()?.isFluidValid(tank,stack) ?: false
            override fun fill(resource: FluidStack,action: FluidAction) = current()?.fill(resource,action) ?: 0
            override fun drain(resource: FluidStack,action: FluidAction) = current()?.drain(resource,action) ?: FluidStack.EMPTY
            override fun drain(maxDrain: Int,action: FluidAction) = current()?.drain(maxDrain,action) ?: FluidStack.EMPTY
        }
    }
    fun save(tag: CompoundTag) {
        unknown?.let { tag.put("SpillwayV1",it.copy()); return }
        val data = CompoundTag()
        data.putInt("Version",1); data.putUUID("Id",id); data.putLong("Rev",rev); data.putLong("Origin",pos.asLong())
        data.putBoolean("Copied",copied)
        if (machine != null) {
            layout.writeFootprint(data)
            for ((s,bridge) in bridges) data.put("Bridge$s",bridge.save())
            data.putBoolean("Migrating",legacy); data.putLong("Lost",lost)
        } else {
            data.putInt("I",i); data.putInt("J",j)
            // End caps are structural. Never persist a transient liquid frame or a pipe mask.
            shell?.let { data.putInt("Edges",it.edges) }
        }
        tag.put("SpillwayV1",data)
    }
    fun load(tag: CompoundTag) {
        checkStructure=true; resuming=true
        shell=null; frame=null
        if (!tag.contains("SpillwayV1")) {
            legacy=machine != null
            machine?.cycle?.let { it.layout=it.layout!!.oriented(face.turn) }
            return
        }
        val data=tag.getCompound("SpillwayV1")
        unknown=data.copy()
        if (data.getInt("Version") != 1 || !data.hasUUID("Id") || data.getLong("Rev") !in 0 until Long.MAX_VALUE) return
        rev=data.getLong("Rev"); id=data.getUUID("Id")
        copied=data.getBoolean("Copied") || data.contains("Origin") && data.getLong("Origin")!=pos.asLong()
        val work=machine
        if (work != null) {
            bridges.clear()
            for (s in listOf(-1,1)) if (data.contains("Bridge$s")) {
                val b=data.getCompound("Bridge$s")
                if (!b.hasUUID("Id") || !b.hasUUID("Partner") || b.getInt("Offset")*s !in 3..130) return
                bridges[s]=Bridge(b.getUUID("Id"),b.getUUID("Partner"),b.getInt("Offset"))
            }
            work.cycle.layout=work.spec.readFootprint(data,bridges.keys) ?: return
            legacy=data.getBoolean("Migrating"); lost=data.getLong("Lost").coerceAtLeast(0)
        } else {
            i=data.getInt("I"); j=data.getInt("J")
            if (i !in -64..64 || j !in -1..1 || i==0 && j==0) return
            if (data.contains("Edges") && data.getInt("Edges") in 0..15) {
                val n=be.blockState.getValue(SpillwayCell.SIZE)
                shell=SpillwayCell.shell(be.blockState,data.getInt("Edges"),0,j*16-8+8*n)
            }
        }
        unknown=null
    }
    fun writeVisual(tag: CompoundTag) {
        shell?.let {
            tag.putIntArray("Shell",intArrayOf(it.edges,it.pipes,it.depth))
            if (it.kind!=WorkKind.FLUME_SPILLWAY) { tag.putInt("BasinCaps",it.caps); tag.putInt("BasinJoins",joins) }
        }
        frame?.writeTag(tag)
    }
    fun readVisual(tag: CompoundTag) {
        val values=tag.getIntArray("Shell")
        val state=be.blockState
        if (values.size != 3 || !state.hasProperty(FACING)) return
        joins=tag.getInt("BasinJoins") and 3
        shell=SpillwayCell.shell(state,values[0],values[1],values[2],tag.getInt("BasinCaps"))
        frame=frame?.takeIf { it.owner==id && it.rev==rev }
        SpillwaySlicePayload.fromTag(tag,pos,id,rev)?.let(::accept)
        be.requestModelDataUpdate()
        be.level?.let { if (it.isClientSide) it.sendBlockUpdated(pos,state,state,Block.UPDATE_CLIENTS) }
    }
    fun accept(packet: SpillwaySlicePayload) {
        if (packet.owner != id || packet.rev != rev || packet.time < (frame?.time ?: -1L)) return
        frame=packet
    }
    fun ports(level: ServerLevel): Int {
        var mask=0
        val kind=(be.blockState.block as? SpillwayCell)?.kind ?: machine!!.spec.kind
        val flume=if (kind==WorkKind.FLUME) root()?.machine else null
        for (d in Direction.entries) {
            when (kind) {
                WorkKind.FLUME -> if (flume?.open(d) != true) continue
                WorkKind.RETURN_DRAIN -> if (machine==null || d!=Direction.DOWN) continue
                else -> if (d == face) continue
            }
            val p=pos.relative(d)
            if (!level.isLoaded(p)) continue
            val pipe=FluidPropagator.getPipe(level,p) ?: continue
            if (pipe.canHaveFlowToward(level.getBlockState(p),d.opposite)) mask=mask or (1 shl d.ordinal)
        }
        return mask
    }
    fun updatePorts(level: ServerLevel) {
        val before=shell ?: return
        val ports=ports(level)
        if (ports != before.pipes) { shell=before.copy(pipes=ports); be.sendData() }
    }
}

/** No ticker, no tank. Loading a cell schedules a delayed ownership check, not a chunk load. */
class SpillwayCellEntity(pos: BlockPos,state: BlockState) : SyncedBlockEntity(ParkworkRegistry.cellEntity.get(),pos,state), TransformableBlockEntity {
    internal val data=SpillwayData(this)
    override fun transform(be: BlockEntity,transform: StructureTransform) = data.transform(transform)
    override fun getModelData() = data.model()
    override fun onLoad() {
        super.onLoad()
        (level as? ServerLevel)?.let { it.scheduleTick(blockPos,blockState.block,20) }
    }
    override fun saveAdditional(tag: CompoundTag,registries: HolderLookup.Provider) { super.saveAdditional(tag,registries); data.save(tag) }
    override fun loadAdditional(tag: CompoundTag,registries: HolderLookup.Provider) { super.loadAdditional(tag,registries); data.load(tag) }
    override fun writeClient(tag: CompoundTag,registries: HolderLookup.Provider) = super.writeClient(tag,registries).also(data::writeVisual)
    override fun readClient(tag: CompoundTag,registries: HolderLookup.Provider) { super.readClient(tag,registries); data.readVisual(tag) }
}

class SpillwayCell(properties: Properties, val kind: WorkKind=WorkKind.FLUME_SPILLWAY) : WorkPart(properties), EntityBlock, IProxyHoveringInformation {
    enum class Clip(val start: Int,val end: Int) : StringRepresentable {
        LOW(0,8),FULL(0,16),HIGH(8,16);
        override fun getSerializedName() = name.lowercase()
    }
    companion object {
        val X=EnumProperty.create("clip_x",Clip::class.java)
        val Z=EnumProperty.create("clip_z",Clip::class.java)
        val SIZE=IntegerProperty.create("size",2,3)
        private fun clip(a: Int,b: Int) = if (a>0) Clip.HIGH else if (b<16) Clip.LOW else Clip.FULL
        internal fun state(layout: SpillwayLayout,face: Direction,t: SpillwayLayout.Tile) = when (layout.kind) {
            WorkKind.FLUME -> ParkworkRegistry.flumeCell
            WorkKind.RETURN_DRAIN -> ParkworkRegistry.drainCell
            else -> ParkworkRegistry.cell
        }.get().defaultBlockState()
            .setValue(FACING,face).setValue(SIZE,layout.size.span).setValue(X,clip(t.x0,t.x1)).setValue(Z,clip(t.z0,t.z1))
        internal fun shell(state: BlockState,edges: Int,pipes: Int,depth: Int,caps: Int=0): SpillwayShell {
            val x=state.getOptionalValue(X).orElse(Clip.FULL); val z=state.getOptionalValue(Z).orElse(Clip.FULL)
            val spec=(state.block as? ParkworkBlock)?.spec
            val kind=spec?.kind ?: (state.block as SpillwayCell).kind
            val n=spec?.size?.span ?: state.getValue(SIZE)
            return SpillwayShell(state.getValue(FACING),n,x.start,x.end,z.start,z.end,edges,pipes,depth,
                kind,caps,spec?.basin==true)
        }
    }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block,BlockState>) { builder.add(FACING,X,Z,SIZE) }
    override fun newBlockEntity(pos: BlockPos,state: BlockState) = SpillwayCellEntity(pos,state)
    override fun rotate(state: BlockState,rot: Rotation) = state.setValue(FACING,rot.rotate(state.getValue(FACING)))
    override fun mirror(state: BlockState,mirror: Mirror): BlockState {
        val x=state.getValue(X)
        return state.setValue(FACING,mirror.mirror(state.getValue(FACING))).setValue(X,if (mirror==Mirror.NONE) x else clip(16-x.end,16-x.start))
    }
    override fun anchor(pos: BlockPos,state: BlockState) = pos
    override fun getInformationSource(level: Level, pos: BlockPos, state: BlockState) =
        level.spillAt(pos)?.root()?.pos ?: pos
    override fun getShape(state: BlockState,level: BlockGetter,pos: BlockPos,context: CollisionContext): VoxelShape {
        if (kind!=WorkKind.FLUME_SPILLWAY) return (level.spillAt(pos)?.shell ?: shell(state,0,0,0)).basinShape()
        val s=shell(state,0,level.spillAt(pos)?.shell?.pipes ?: 0,0)
        val b=SpillwayLayout.Tile(0,0,s.x0,s.x1,s.z0,s.z1).bounds(s.face.turn)
        var shape=box(b[0].toDouble(),0.0,b[1].toDouble(),b[2].toDouble(),16.0,b[3].toDouble())
        for (d in Direction.entries) if (s.connected(d)) {
            fun lo(axis: Int) = if (axis<0) 0.0 else 3.0
            fun hi(axis: Int) = if (axis>0) 16.0 else 13.0
            shape=Shapes.or(shape,box(lo(d.stepX),lo(d.stepY),lo(d.stepZ),hi(d.stepX),hi(d.stepY),hi(d.stepZ)))
        }
        return shape
    }
    override fun getAnalogOutputSignal(state: BlockState,level: Level,pos: BlockPos) = level.spillAt(pos)?.root()?.machine?.analog ?: 0
    override fun hasAnalogOutputSignal(state: BlockState) = true
    override fun isSignalSource(state: BlockState) = true
    override fun getSignal(state: BlockState,level: BlockGetter,pos: BlockPos,d: Direction) = level.spillAt(pos)?.root()?.machine?.signal ?: 0
    override fun tick(state: BlockState,level: ServerLevel,pos: BlockPos,random: net.minecraft.util.RandomSource) {
        val cell=level.spillAt(pos) ?: return
        if (cell.readOnly) return
        if (!level.isLoaded(cell.rootPos)) { cell.updatePorts(level); level.scheduleTick(pos,this,100); return }
        val root=level.spillAt(cell.rootPos)
        if (root?.readOnly==true) return
        if (root?.machine != null && root.id==cell.id && root.face==cell.face && cell.i in root.layout.columns && cell.j in root.layout.rows) {
            root.checkStructure=true
        } else SpillwayTransaction.orphan(level,pos)
    }
    override fun onRemove(state: BlockState,level: Level,pos: BlockPos,replacement: BlockState,moving: Boolean) {
        if (replacement.block===this) return
        if (level is ServerLevel) SpillwayTransaction.forced(level,pos)
        super.onRemove(state,level,pos,replacement,moving)
    }
}
