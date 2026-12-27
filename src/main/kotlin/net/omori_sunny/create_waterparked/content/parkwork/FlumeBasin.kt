package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import java.util.concurrent.ConcurrentHashMap

/** Legacy proxy + unexpanded item geometry use the same clipped floor and walls as live cells. */
internal class FlumeBasin(size: WorkSize) {
    private val layout = SpillwayLayout(size,kind=WorkKind.FLUME)
    fun shape(cell: Cell) = layout.tileAt(cell,0)?.let { layout.basinShell(it,Direction.NORTH,0).basinShape() } ?: Shapes.empty()
    fun water(amount: Int, capacity: Int) = layout.waterBox(Direction.NORTH,0,amount,capacity)
    companion object {
        private val sizes by lazy { WorkSize.entries.associateWith(::FlumeBasin) }
        fun of(size: WorkSize) = sizes.getValue(size)
    }
}

internal fun SpillwayLayout.basinShell(tile: SpillwayLayout.Tile,face: Direction,joins: Int,caps: Int=0,pipes: Int=0) =
    SpillwayShell(face,size.span,tile.x0,tile.x1,tile.z0,tile.z1,edges(tile,joins),pipes,16*tile.j-z0,
        kind,caps,tile.i==0 && tile.j==0)

private val basinShapes = ConcurrentHashMap<SpillwayShell,VoxelShape>()
internal fun SpillwayShell.basinShape(): VoxelShape = basinShapes.computeIfAbsent(copy(pipes=0,depth=0,caps=0,root=false)) { s ->
    fun box(x0: Int,z0: Int,x1: Int,z1: Int,height: Int): VoxelShape {
        val b=SpillwayLayout.Tile(0,0,x0,x1,z0,z1).bounds(s.face.turn)
        return Shapes.box(b[0]/16.0,0.0,b[1]/16.0,b[2]/16.0,height/16.0,b[3]/16.0)
    }
    with(s) {
        var shape=box(x0,z0,x1,z1,if (kind==WorkKind.RETURN_DRAIN) 15 else 4)
        if (left) shape=Shapes.or(shape,box(x0,z0,x0+2,z1,16))
        if (right) shape=Shapes.or(shape,box(x1-2,z0,x1,z1,16))
        if (front) shape=Shapes.or(shape,box(x0,z0,x1,z0+2,16))
        if (back) shape=Shapes.or(shape,box(x0,z1-2,x1,z1,16))
        shape
    }
}

/** Rotate about the anchor centre, not the centre of an asymmetric extended footprint. */
internal fun SpillwayLayout.basinBox(face: Direction,joins: Int=0,water: Boolean=false,top: Double=1.0): AABB {
    val wall=if (water) 2 else 0
    val a=SpillwayLayout.rotate(Cell(x0-8+(if (joins and 1==0) wall else 0),0,z0-8+wall),face.turn)
    val b=SpillwayLayout.rotate(Cell(x1-8-(if (joins and 2==0) wall else 0),0,z1-8-wall),face.turn)
    return AABB(.5+a.x/16.0,if (water) .25 else .0,.5+a.z/16.0,.5+b.x/16.0,top,.5+b.z/16.0)
}
internal fun SpillwayLayout.waterBox(face: Direction,joins: Int,amount: Int,volume: Int=capacity): AABB? {
    if (amount<=0 || volume<=0) return null
    val fill=amount.toDouble()/volume
    return basinBox(face,joins,true,(if (kind==WorkKind.RETURN_DRAIN) 4.05+7.7*fill else 4+11*fill)/16)
}

/** Both the inside and outside face of a wall target the same valve / extension. */
internal fun SpillwayLayout.wall(facing: Direction,hit: Vec3,face: Direction): Direction {
    val mid=basinBox(facing).center
    return if (face.axis==Direction.Axis.X) {
        if (hit.x<mid.x) Direction.WEST else Direction.EAST
    } else if (hit.z<mid.z) Direction.NORTH else Direction.SOUTH
}

internal fun SpillwayData.basinCaps(): Int = if (layout.kind!=WorkKind.FLUME) 0 else
    FlumeBlock.caps.entries.sumOf { (d,cap) -> if (be.blockState.getValue(cap)) 1 shl d.ordinal else 0 }

internal fun SpillwayData.joined(world: Level,sign: Int): Boolean {
    val x=if (sign<0) layout.columns.first-1 else layout.columns.last+1
    val other=world.spillAt(pos.local(x,0,face))?.root() ?: return false
    val side=if (sign<0) face.counterClockWise else face.clockWise
    return layout.touches(other.layout,sign,pos,other.pos,face,other.face) &&
        (layout.kind!=WorkKind.FLUME || machine!!.open(side) && other.machine!!.open(side.opposite))
}

internal fun SpillwayLayout.touches(other: SpillwayLayout,sign: Int,pos: BlockPos,target: BlockPos,
                                    face: Direction,otherFace: Direction): Boolean {
    val delta=Cell(target.x-pos.x,target.y-pos.y,target.z-pos.z)
    return if (sign>0) joinedTo(other,delta,face.turn,otherFace.turn,true)
        else other.joinedTo(this,delta.back,otherFace.turn,face.turn,true)
}

/** No per-cell ticking or tank. Refresh structural masks on edits, reload and neighbouring changes. */
internal fun SpillwayData.refreshBasin(world: ServerLevel) {
    val before=joins
    joins=SpillwayLayout.encodeEdges(joined(world,-1),joined(world,1),false,false)
    val caps=basinCaps()
    for (t in layout.tiles) {
        val cell=world.spillAt(pos.local(t.i,t.j,face)) ?: continue
        if (cell.id!=id || cell.rev!=rev || cell.readOnly || cell.rootPos!=pos || cell.face!=face) continue
        val shell=layout.basinShell(t,face,joins,caps,cell.ports(world))
        if (cell.shell==shell && (this!==cell || before==joins)) continue
        cell.shell=shell
        cell.be.setChanged(); cell.be.sendData()
    }
}

internal open class BasinBlock(spec: WorkSpec,properties: Properties) : ParkworkBlock(spec,properties) {
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val data=level.spillAt(pos)
        if (data!=null && data.face==state.getValue(HORIZONTAL_FACING)) data.shell?.let { return it.basinShape() }
        val face=state.getValue(HORIZONTAL_FACING)
        val layout=SpillwayLayout(spec.size,kind=spec.kind).oriented(face.turn)
        return layout.basinShell(layout.tile(0,0),face,0).basinShape()
    }
}

internal class FlumeBlock(spec: WorkSpec, properties: Properties) : BasinBlock(spec,properties) {
    init {
        registerDefaultState(caps.values.fold(defaultBlockState()) { state,cap -> state.setValue(cap,false) })
    }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block,BlockState>) {
        super.createBlockStateDefinition(builder)
        for (cap in caps.values) builder.add(cap)
    }
    companion object {
        val caps = Direction.Plane.HORIZONTAL.associateWith { BooleanProperty.create("capped_${it.serializedName}") }
    }
}

/** No extra tank on a proxy; never resolve a stale cell or force a chunk load. */
internal fun Level.flumeAt(p: BlockPos, state: BlockState): ParkworkMachine? {
    val block=state.block
    if (block is ParkworkProxyBlock) return block.owner(this,p,state)?.let(::machine)?.takeIf { it.spec.flume }
    if (block !is FlumeBlock && (block !is SpillwayCell || block.kind!=WorkKind.FLUME)) return null
    return spillAt(p)?.root()?.machine?.takeIf { it.spec.flume }
}
