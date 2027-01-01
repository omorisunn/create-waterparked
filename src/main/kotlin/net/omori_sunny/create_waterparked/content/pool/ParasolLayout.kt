package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.StringRepresentable
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.registry.ModBlocks

internal enum class ParasolTrim(val dye: DyeColor) : StringRepresentable {
    CYAN(DyeColor.CYAN), RED(DyeColor.RED), YELLOW(DyeColor.YELLOW);

    override fun getSerializedName() = dye.serializedName
}

/** PAUSED remembers an open canopy while power holds the fabric against the pole. */
internal enum class ParasolMode : StringRepresentable {
    EMPTY, FOLDED, OPEN, PAUSED;

    override fun getSerializedName() = name.lowercase()
}

internal enum class ParasolPiece(val dx: Int, val dz: Int) : StringRepresentable {
    POST(0, 0), BUNDLE(0, 0), CROWN(0, 0),
    NORTH(0, -1), EAST(1, 0), SOUTH(0, 1), WEST(-1, 0),
    NORTH_EAST(1, -1), SOUTH_EAST(1, 1), SOUTH_WEST(-1, 1), NORTH_WEST(-1, -1);

    val height get() = if (this == POST) 1 else 2
    val outer get() = dx != 0 || dz != 0
    fun at(root: BlockPos): BlockPos = root.offset(dx, height, dz)
    fun root(pos: BlockPos): BlockPos = pos.offset(-dx, -height, -dz)
    override fun getSerializedName() = name.lowercase()

    fun inMode(mode: ParasolMode): ParasolPiece? = when {
        mode == ParasolMode.EMPTY -> null
        this == POST -> POST
        !outer -> if (mode == ParasolMode.OPEN) CROWN else BUNDLE
        mode == ParasolMode.OPEN -> this
        else -> null
    }
}

/** All generated cells name their single owner by offset. No searches, recursion or chunk tickets. */
internal object ParasolLayout {
    val TRIM = EnumProperty.create("trim", ParasolTrim::class.java)
    val MODE = EnumProperty.create("mode", ParasolMode::class.java)
    val PIECE = EnumProperty.create("piece", ParasolPiece::class.java)
    private val sites = ParasolPiece.entries.filter { it != ParasolPiece.BUNDLE }
    private val air = Blocks.AIR.defaultBlockState()
    // Changing fabric must not cascade into partially loaded neighbors or break another parasol.
    const val FLAGS = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE

    private data class Change(val pos: BlockPos, val before: BlockState, val after: BlockState)

    fun piece(state: BlockState) = if (state.block is ParasolPartBlock) state.getValue(PIECE) else null

    fun child(piece: ParasolPiece, trim: ParasolTrim): BlockState =
        ModBlocks.PARASOL_PART.get().defaultBlockState().setValue(PIECE, piece).setValue(TRIM, trim)

    private fun obstructed(level: ServerLevel, pos: BlockPos, mounting: Boolean): Boolean {
        val zone = if (mounting) AABB(pos.above()).expandTowards(.0, 1.0, .0)
                   else AABB(pos.above(2)).inflate(1.0, .0, 1.0)
        return !level.noCollision(null, zone) || level.getEntities(null, zone) {
            it.isAlive && !it.isSpectator && (it is LivingEntity || it.isVehicle || it.canBeCollidedWith())
        }.isNotEmpty()
    }

    /** Validate every destination and the player's permissions before changing any cell or hand. */
    fun change(level: ServerLevel, pos: BlockPos, current: BlockState, next: BlockState, player: Player?): String? {
        if (level.getBlockState(pos) !== current) return "blocked"
        val mode = next.getValue(MODE)
        val changes = ArrayList<Change>(10)
        for (site in sites) {
            val there = site.at(pos)
            val wanted = site.inMode(mode)
            if (!level.isLoaded(there)) {
                if (wanted != null) return "bounds"
                continue // Cross-chunk fabric retires on its own when its chunk is back.
            }
            val before = level.getBlockState(there)
            val owned = piece(before)?.root(there) == pos
            if (!owned && wanted == null) continue
            if (!owned && (!before.isAir || site == ParasolPiece.POST && current.getValue(MODE) != ParasolMode.EMPTY))
                return "blocked"
            if (!level.worldBorder.isWithinBounds(there) || player != null && !level.mayInteract(player, there))
                return "bounds"
            val after = if (wanted == null) air else child(wanted, next.getValue(TRIM))
            if (before !== after) changes.add(Change(there, before, after))
        }
        val mounting = current.getValue(MODE) == ParasolMode.EMPTY && mode != ParasolMode.EMPTY
        val opening = mode == ParasolMode.OPEN && current.getValue(MODE) != ParasolMode.OPEN
        if ((mounting || opening) && obstructed(level, pos, mounting)) return "blocked"

        // Apply the base last. On a failed write only undo cells which still have our new state.
        changes.add(Change(pos, current, next))
        for ((index, edit) in changes.withIndex()) {
            if (level.getBlockState(edit.pos) === edit.before && level.setBlock(edit.pos, edit.after, FLAGS)) continue
            for (i in index - 1 downTo 0) {
                val old = changes[i]
                if (level.getBlockState(old.pos) === old.after) level.setBlock(old.pos, old.before, FLAGS)
            }
            return "blocked"
        }
        return null
    }

    fun clear(level: ServerLevel, pos: BlockPos) {
        for (site in sites) {
            val there = site.at(pos)
            if (level.isLoaded(there) && piece(level.getBlockState(there))?.root(there) == pos)
                level.setBlock(there, air, FLAGS)
        }
    }

    fun centerIntact(level: ServerLevel, pos: BlockPos, mode: ParasolMode): Boolean =
        piece(level.getBlockState(pos.above())) == ParasolPiece.POST &&
            piece(level.getBlockState(pos.above(2))) == ParasolPiece.CROWN.inMode(mode)

    fun complete(level: ServerLevel, pos: BlockPos, mode: ParasolMode): Boolean = sites.all { site ->
        val expected = site.inMode(mode) ?: return@all true
        val there = site.at(pos)
        !level.isLoaded(there) || piece(level.getBlockState(there)) == expected
    }
}
