package net.omori_sunny.create_waterparked.network
// Legacy wall-rivet protocol. Ordinary Coasters rivet gestures stay with Coasters.

import com.simibubi.create.content.trains.track.BezierConnection
import dev.silvergold.simulatedcoasters.SimulatedCoasters
import dev.silvergold.simulatedcoasters.rivet.RivetBlock
import dev.silvergold.simulatedcoasters.rivet.RivetHostKey
import dev.silvergold.simulatedcoasters.rivet.RivetPlacement
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideRivetBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract
import net.omori_sunny.create_waterparked.feedback.ParkFeedback

class WaterslideRivetPayload(
    val curveA: BlockPos,
    val curveB: BlockPos,
    val remove: Boolean,
    val hitX: Float,
    val hitY: Float,
    val hitZ: Float
) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnServer(ctx: IPayloadContext) {
        ctx.enqueueWork {
            val player = ctx.player() as? ServerPlayer ?: return@enqueueWork
            if (!player.isAlive || player.isSpectator || !player.mayBuild() || player.isPassenger || player.isUsingItem ||
                !hitX.isFinite() || !hitY.isFinite() || !hitZ.isFinite() || player.isShiftKeyDown != remove) return@enqueueWork
            val held = player.mainHandItem
            if (held.isEmpty || !held.`is`(SimulatedCoasters.RIVET.get())) return@enqueueWork
            val level = player.serverLevel()
            val hit = Vec3(hitX.toDouble(), hitY.toDouble(), hitZ.toDouble())
            val eye = player.eyePosition
            val reach = player.blockInteractionRange()
            val depth = hit.subtract(eye).dot(player.lookAngle)
            if (!reach.isFinite() || depth !in 0.0..reach || eye.distanceToSqr(hit) > reach*reach ||
                eye.add(player.lookAngle.scale(depth)).distanceToSqr(hit) > .0625) return@enqueueWork
            val bounds = AABB(eye,hit)
            if (!level.hasChunkAt(curveA) || !level.hasChunkAt(curveB) ||
                !level.hasChunksAt(BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ),
                    BlockPos.containing(bounds.maxX,bounds.maxY,bounds.maxZ)) ||
                !level.mayInteract(player,curveA) || !level.mayInteract(player,curveB) ||
                level.getBlockEntity(curveB) !is WaterslideAnchorBlockEntity) return@enqueueWork
            val curve = findCurve(level,curveA,curveB) ?: return@enqueueWork
            if (curve.bePositions.first != curveA || curve.bePositions.second != curveB) return@enqueueWork
            val projected = projectHit(curve,hit) ?: return@enqueueWork
            val radius = radiusAt(level,curve,projected.first).toDouble()
            val scale = SlideCurveGeometry.sectionSampler(level,curve)(projected.first)?.let {
                SlideProfile.multiplierAt(it,projected.second).toDouble()
            } ?: 1.0
            if (!radius.isFinite() || radius <= 0 || !scale.isFinite() || scale <= 0) return@enqueueWork
            val distance = hit.distanceTo(curve.getPosition(projected.first.toDouble()))
            if (distance < SlideAnchorLiftContract.innerRadius(radius,scale)-.15 ||
                distance > SlideAnchorLiftContract.outerRadius(radius,ModConfig.wallThickness().toDouble(),scale)+.15) return@enqueueWork
            val obstruction = level.clip(ClipContext(eye,hit,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player))
            fun allowed(pos: BlockPos, face: Direction) = level.hasChunkAt(pos) && level.worldBorder.isWithinBounds(pos) &&
                player.canInteractWithBlock(pos,0.0) && level.mayInteract(player,pos) && player.mayUseItemAt(pos,face,held) &&
                (obstruction.type == HitResult.Type.MISS || obstruction.blockPos == pos)

            if (remove) {
                val pos = rivetBlockNear(level,hit) ?: return@enqueueWork
                val facing = level.getBlockState(pos).getValue(RivetBlock.FACING)
                if (!allowed(pos,facing) || !player.gameMode.destroyBlock(pos)) {
                    ParkFeedback.error(player)
                    return@enqueueWork
                }
            } else {
                val inward = radialAt(curve, projected.first, projected.second).scale(-1.0)
                // air cell adjacent to the tube inner wall, containing the hit
                val pos = BlockPos.containing(
                    hit.x + inward.x * 0.45, hit.y + inward.y * 0.45, hit.z + inward.z * 0.45
                )
                val facing = Direction.getNearest(inward.x, inward.y, inward.z)
                if (!level.hasChunkAt(pos) || level.getBlockState(pos).block === ModBlocks.WATERSLIDE_RIVET) return@enqueueWork
                if (!allowed(pos,facing) || !level.isEmptyBlock(pos)) {
                    ParkFeedback.error(player)
                    return@enqueueWork
                }
                val state = ModBlocks.WATERSLIDE_RIVET.defaultBlockState().setValue(RivetBlock.FACING, facing)
                if (!level.setBlock(pos,state,3)) {
                    ParkFeedback.error(player)
                    return@enqueueWork
                }
                val be = level.getBlockEntity(pos) as? WaterslideRivetBlockEntity ?: return@enqueueWork
                be.bindHost(RivetHostKey.world(curveA),facing,RivetPlacement.Attachment(.5,.5,.5),projected.second.toInt())
                be.bindCurve(curveB,projected.first,projected.second)
                if (!player.abilities.instabuild) held.shrink(1)
            }

            for (pos in listOf(curve.bePositions.getFirst(), curve.bePositions.getSecond())) {
                (level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity)
                    ?.let { player.connection.send(ClientboundBlockEntityDataPacket.create(it)) }
            }
        }
    }

    // server-side wall projection: nearest curve point to the hit, angle from
    // the radial direction in the stable frame
    private fun projectHit(curve: BezierConnection, hit: Vec3): Pair<Float, Float>? {
        val samples = maxOf(64, curve.getSegmentCount() * 4)
        var bestT = -1f
        var bestD = Double.MAX_VALUE
        for (i in 0..samples) {
            val t = i.toFloat() / samples
            val d = hit.distanceToSqr(curve.getPosition(t.toDouble()))
            if (d < bestD) {
                bestD = d
                bestT = t
            }
        }
        if (bestT < 0f) return null
        val tangent = SlideCurveGeometry.unitTangentAt(curve, bestT)
        val (lateral, up) = SlideCurveGeometry.stableFrame(tangent)
        if (lateral.lengthSqr() < 1.0E-12 || up.lengthSqr() < 1.0E-12) return null
        val rel = hit.subtract(curve.getPosition(bestT.toDouble()))
        val angle = Math.toDegrees(kotlin.math.atan2(rel.dot(up), rel.dot(lateral))).toFloat()
        return bestT to ((angle % 360f) + 360f) % 360f
    }

    private fun radiusAt(level: Level, curve: BezierConnection, t: Float): Float {
        val r0 = SlideCurveGeometry.radiusAt(level, curve.bePositions.getFirst())
        val r1 = SlideCurveGeometry.radiusAt(level, curve.bePositions.getSecond())
        return Mth.lerp(t, r0, r1)
    }

    private fun radialAt(curve: BezierConnection, t: Float, angle: Float): Vec3 {
        val tangent = SlideCurveGeometry.unitTangentAt(curve, t)
        val (lateral, up) = SlideCurveGeometry.stableFrame(tangent)
        val rad = Math.toRadians(angle.toDouble())
        return lateral.scale(Math.cos(rad)).add(up.scale(Math.sin(rad)))
    }

    private fun rivetBlockNear(level: Level, hit: Vec3): BlockPos? {
        val center = BlockPos.containing(hit)
        var closest: BlockPos? = null
        var best = Double.POSITIVE_INFINITY
        for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
            val pos = center.offset(dx, dy, dz)
            if (!AABB(pos).inflate(.5).contains(hit) || !level.hasChunkAt(pos) ||
                !level.getBlockState(pos).`is`(ModBlocks.WATERSLIDE_RIVET)) continue
            val be = level.getBlockEntity(pos) as? WaterslideRivetBlockEntity ?: continue
            val distance = hit.distanceToSqr(Vec3.atCenterOf(pos))
            if (be.hostPos() == curveA && be.curvePeer == curveB && distance < best) {
                closest = pos
                best = distance
            }
        }
        return closest
    }

    private fun findCurve(level: Level, a: BlockPos, b: BlockPos): BezierConnection? {
        val be = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return null
        val raw = be.getAnchorPeerCurvesView()[b] ?: return null
        val primary = if (raw.isPrimary) raw else raw.secondary()
        return if (WaterslideTrackMaterials.isWaterslide(primary)) primary else null
    }

    companion object {
        val TYPE: CustomPacketPayload.Type<WaterslideRivetPayload> = CustomPacketPayload.Type(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "waterslide_rivet")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, WaterslideRivetPayload> =
            StreamCodec.composite(
                BlockPos.STREAM_CODEC, WaterslideRivetPayload::curveA,
                BlockPos.STREAM_CODEC, WaterslideRivetPayload::curveB,
                ByteBufCodecs.BOOL, WaterslideRivetPayload::remove,
                ByteBufCodecs.FLOAT, WaterslideRivetPayload::hitX,
                ByteBufCodecs.FLOAT, WaterslideRivetPayload::hitY,
                ByteBufCodecs.FLOAT, WaterslideRivetPayload::hitZ,
                ::WaterslideRivetPayload
            )
    }
}
