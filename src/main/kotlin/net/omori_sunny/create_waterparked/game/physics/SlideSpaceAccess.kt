package net.omori_sunny.create_waterparked.game.physics

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3

// block and coordinate access for main or sub level slide space
interface SlideSpaceAccess {
    val level: ServerLevel
    val space: SlideSpace
    fun getBlockEntity(pos: BlockPos): BlockEntity?
    fun getBlockState(pos: BlockPos): BlockState
    fun toWorld(local: Vec3): Vec3
    fun toWorldNormal(local: Vec3): Vec3
    fun worldToLocal(world: Vec3): Vec3
    fun worldNormalToLocal(world: Vec3): Vec3
    fun worldVelocityAt(localPos: Vec3): Vec3
    fun localGravity(): Vec3
    fun worldVector(p: Vec3, v: Vec3): Vec3 = toWorld(p.add(v)).subtract(toWorld(p))
    fun localVector(pWorld: Vec3, v: Vec3): Vec3 = worldToLocal(pWorld.add(v)).subtract(worldToLocal(pWorld))
}

class MainSlideSpaceAccess(override val level: ServerLevel) : SlideSpaceAccess {
    override val space: SlideSpace = SlideSpace.Main
    private companion object { val gravity = Vec3(0.0, -32.0, 0.0) }
    override fun getBlockEntity(pos: BlockPos): BlockEntity? = if (level.hasChunkAt(pos)) level.getBlockEntity(pos) else null
    override fun getBlockState(pos: BlockPos): BlockState = level.getBlockState(pos)
    override fun toWorld(local: Vec3): Vec3 = local
    override fun toWorldNormal(local: Vec3): Vec3 = local.normalize()
    override fun worldToLocal(world: Vec3): Vec3 = world
    override fun worldNormalToLocal(world: Vec3): Vec3 = world
    override fun worldVector(p: Vec3, v: Vec3): Vec3 = v
    override fun localVector(pWorld: Vec3, v: Vec3): Vec3 = v
    override fun worldVelocityAt(localPos: Vec3): Vec3 = Vec3.ZERO
    override fun localGravity(): Vec3 = gravity
}

class SubSlideSpaceAccess(
    override val level: ServerLevel,
    val sub: ServerSubLevel
) : SlideSpaceAccess {
    override val space: SlideSpace = SlideSpace.SubLevel(sub.uniqueId)

    // sub level blocks sit at plot global positions, treated as local
    override fun getBlockEntity(pos: BlockPos): BlockEntity? = if (level.hasChunkAt(pos)) level.getBlockEntity(pos) else null
    override fun getBlockState(pos: BlockPos): BlockState = level.getBlockState(pos)

    override fun toWorld(local: Vec3): Vec3 = sub.logicalPose().transformPosition(local)
    override fun worldToLocal(world: Vec3): Vec3 = sub.logicalPose().transformPositionInverse(world)

    // Sable's normal transforms apply scale and rotation, without adding the
    // remote plot origin. Keep the magnitude for velocity and gravity.
    override fun toWorldNormal(local: Vec3): Vec3 = sub.logicalPose().transformNormal(local).normalize()
    override fun worldNormalToLocal(world: Vec3): Vec3 = sub.logicalPose().transformNormalInverse(world)
    override fun worldVector(p: Vec3, v: Vec3): Vec3 = sub.logicalPose().transformNormal(v)
    override fun localVector(pWorld: Vec3, v: Vec3): Vec3 = sub.logicalPose().transformNormalInverse(v)
    override fun localGravity(): Vec3 = worldNormalToLocal(Vec3(0.0, -32.0, 0.0))

    // Already in world blocks/second, including angular motion around the COM.
    override fun worldVelocityAt(localPos: Vec3): Vec3 =
        Sable.HELPER.getVelocity(level, sub, localPos)
}
