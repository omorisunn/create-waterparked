package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.chunk.ChunkAccess
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.omori_sunny.create_waterparked.content.park.WaterImpact
import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import kotlin.math.abs

/** Separate the small fixed footprint at the supply pipe from the wider
 * manifold, hopper and plunger. Only the anchor owns these cached shapes. */
internal class FixtureBlock(spec: WorkSpec, properties: Properties) : ParkworkBlock(spec,properties), WaterImpact by FixtureImpact {
    override val frame get() = ParkworkRegistry.fixtureFrame.get()
    private val body = FixtureBody(spec)
    private val decks = if (spec.kind == WorkKind.LIFT_PLATFORM)
        Array(LiftPlatform.TRAVEL+1) { if (it == 0) body else FixtureBody(spec,it) } else null

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult) =
        when (spec.kind) {
            WorkKind.WAVE_MAKER -> WaveMaker.use(level,pos,player,hit)
            WorkKind.WATER_CANNON -> WaterCannon.use(level,pos,player,hit)
            WorkKind.MOORING_JET -> MooringJet.use(level,pos,player,hit)
            else -> InteractionResult.PASS
        }

    override fun entityInside(state: BlockState, level: Level, pos: BlockPos, entity: Entity) =
        PoloGoal.touch(level,pos,state,entity)

    override fun stepOn(level: Level, pos: BlockPos, state: BlockState, entity: Entity) {
        if (spec.kind == WorkKind.SURF_PAD && level is ServerLevel) SurfPad.step(level,pos,entity)
        super.stepOn(level,pos,state,entity)
    }

    internal fun part(state: BlockState, cell: Cell, level: BlockGetter, pos: BlockPos) =
        (decks?.get(level.machine(pos)?.cycle?.lift ?: 0) ?: body).shape(state.getValue(HORIZONTAL_FACING).turn,cell)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        part(state,Cell.ORIGIN,level,pos)

    /** Rotating the manifold must not move the arms through someone standing
     * between two outlets. No block writes, signals or particles on failure. */
    internal fun clearToRotate(level: Level, pos: BlockPos, state: BlockState, player: Player): Boolean {
        val turn = state.getValue(HORIZONTAL_FACING).turn
        for (cell in spec.cells) {
            val p = pos.plusCell(cell)
            val added = body.added(turn,cell)
            if (added.isEmpty) continue
            if (!level.isLoaded(p) || !level.isUnobstructed(null,added.move(p.x.toDouble(),p.y.toDouble(),p.z.toDouble()))) {
                ParkFeedback.error(player)
                return false
            }
        }
        return true
    }
}

/** Only new fixtures need an owner-dependent collision shape. Keep the
 * ordinary parkwork_proxy statically cached, including in older worlds. */
// Dynamic shapes otherwise count as replaceable to FlowingFluid, even when a
// frame cell contains the lip of a poolside fixture. Collision stays per-part.
internal class FixtureFrame(properties: Properties) : ParkworkProxyBlock(properties.dynamicShape().forceSolidOn()), WaterImpact by FixtureImpact {
    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val root = owner(level,pos,state) ?: return InteractionResult.PASS
        return when (level.machine(root)?.spec?.kind) {
            WorkKind.WAVE_MAKER -> WaveMaker.use(level,root,player,hit)
            WorkKind.WATER_CANNON -> WaterCannon.use(level,root,player,hit)
            WorkKind.MOORING_JET -> MooringJet.use(level,root,player,hit)
            else -> InteractionResult.PASS
        }
    }

    override fun entityInside(state: BlockState, level: Level, pos: BlockPos, entity: Entity) =
        PoloGoal.touch(level,pos,state,entity)

    override fun stepOn(level: Level, pos: BlockPos, state: BlockState, entity: Entity) {
        if (level is ServerLevel && abs(entity.y-pos.y-1) < .04) SurfPad.step(level,anchor(pos,state),entity)
        super.stepOn(level,pos,state,entity)
    }

    // All outer cells leave part of the voxel open. The light worker must
    // never resolve their shape through a live level, even during shutdown.
    override fun propagatesSkylightDown(state: BlockState, level: BlockGetter, pos: BlockPos) = true
    override fun getOcclusionShape(state: BlockState, level: BlockGetter, pos: BlockPos) = Shapes.empty()

    @Suppress("DEPRECATION") // LevelReader exposes chunk presence through hasChunkAt.
    private fun anchorView(level: BlockGetter, root: BlockPos): BlockGetter? = when (level) {
        // getChunkNow returns null on a worker or when the chunk is absent.
        is ServerLevel -> level.chunkSource.getChunkNow(root.x shr 4,root.z shr 4)
        // A bare chunk masks X and Z instead of checking the neighbour.
        is ChunkAccess -> level.takeIf { it.pos.toLong() == ChunkPos.asLong(root) }
        is LevelReader -> level.takeIf { it.hasChunkAt(root) }
        else -> level // Render-region snapshots already contain the adjoining blocks.
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val root = anchor(pos,state)
        val cell = Cell(pos.x-root.x,pos.y-root.y,pos.z-root.z)
        if (cell.y == 0 && cell != Cell.ORIGIN) {
            val view = anchorView(level,root)
            if (view != null) {
                val host = view.getBlockState(root)
                val block = host.block as? FixtureBlock
                if (block != null && cell in block.spec.cells && state === part(cell,block.spec.size))
                    return block.part(host,cell,view,root)
            }
        }
        // Check placement before the anchor exists. Orphaned or mismatched
        // frames keep the same conservative footprint until cleanup.
        return super.getShape(state,level,pos,context)
    }
}

/** Model pixels relative to the pipe axis, north toward negative Z. The
 * hydraulic tracer and movement both see these same per-block shapes. */
internal class FixtureBody(spec: WorkSpec, lift: Int = 0) {
    private val parts = Array(4) { Array(9) { Shapes.empty() } }

    init {
        var boxes = requireNotNull(spec.kind.fixture).profile(spec.size.span,lift)
        for (turn in 0..3) {
            for (cell in spec.cells) {
                val x = cell.x*16-8.0
                val z = cell.z*16-8.0
                val bounds = AABB(x,0.0,z,x+16,16.0,z+16)
                var shape = Shapes.empty()
                for (box in boxes) if (bounds.intersects(box)) {
                    val b = bounds.intersect(box).move(-x,0.0,-z)
                    val part = Shapes.box(b.minX/16,b.minY/16,b.minZ/16,b.maxX/16,b.maxY/16,b.maxZ/16)
                    shape = Shapes.joinUnoptimized(shape,part,BooleanOp.OR)
                }
                parts[turn][cell.index] = shape.optimize()
            }
            boxes = boxes.map { AABB(-it.maxZ,it.minY,it.minX,-it.minZ,it.maxY,it.maxX) }
        }
    }

    fun shape(turn: Int, cell: Cell) = parts[turn][cell.index]

    fun added(turn: Int, cell: Cell): VoxelShape =
        Shapes.joinUnoptimized(shape((turn+1)%4,cell),shape(turn,cell),BooleanOp.ONLY_FIRST)
}
