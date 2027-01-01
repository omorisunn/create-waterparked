package net.omori_sunny.create_waterparked.game

import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import com.simibubi.create.AllDataComponents
import com.simibubi.create.AllItems
import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.silvergold.simulatedcoasters.track.CoasterAnchorBezierOptimizer
import dev.silvergold.simulatedcoasters.track.CoasterBezierHandleEdit
import dev.silvergold.simulatedcoasters.track.CoasterTrackGauge
import dev.silvergold.simulatedcoasters.track.graph.CoasterTrackPropagator
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackItem
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideEditFailure.*
import net.omori_sunny.create_waterparked.game.flow.solver.SlideAnchorClearance
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.game.physics.SubSlideSpaceAccess
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

enum class SlideEditFailure(val key: String) {
    MISSING("create_waterparked.anchor.edit.missing"),
    DENIED("create_waterparked.anchor.edit.denied"),
    STALE("create_waterparked.anchor.edit.stale"),
    INVALID("create_waterparked.anchor.edit.invalid"),
    SPACE("create_waterparked.anchor.edit.space"),
    REACH("create_waterparked.anchor.edit.reach");

    fun reject(player: Player): Boolean {
        // Late packets and superseded drags still fail validation, but are not new gestures.
        if (this != STALE) ParkFeedback.error(player)
        return false
    }
}

// Slide connection state machine.
object WaterslideTrackPlacement {

    fun setAnchorFirstSelection(stack: ItemStack, anchor: BlockPos) {
        stack.remove(AllDataComponents.TRACK_CONNECTING_FROM)
        stack.set(ModDataComponents.CONNECTING_FROM, anchor.immutable())
    }

    fun clearAnchorFirstSelection(stack: ItemStack) {
        stack.remove(ModDataComponents.CONNECTING_FROM)
        stack.remove(AllDataComponents.TRACK_CONNECTING_FROM)
        stack.remove(AllDataComponents.TRACK_EXTENDED_CURVE)
    }

    fun readAnchorFirstSelection(stack: ItemStack): BlockPos? {
        stack.get(ModDataComponents.CONNECTING_FROM)?.let { return it.immutable() }
        val from = stack.get(AllDataComponents.TRACK_CONNECTING_FROM) ?: return null
        return from.pos().immutable()
    }

    fun hasAnchorFirstSelection(stack: ItemStack): Boolean =
        stack.item is WaterslideTrackItem &&
            (stack.has(ModDataComponents.CONNECTING_FROM) || stack.has(AllDataComponents.TRACK_CONNECTING_FROM))

    fun clearPendingConnection(stack: ItemStack) {
        clearAnchorFirstSelection(stack)
    }

    fun applyAnchorFirstSelection(
        level: Level,
        stack: ItemStack,
        anchor: BlockPos,
        player: Player?,
        hand: InteractionHand
    ) {
        if (player is ServerPlayer) {
            val be = editableAnchor(player, anchor)
            if (be == null || be.legCount() >= 2) {
                if (be != null) ParkFeedback.error(player)
                syncMainHand(player, hand, readAnchorFirstSelection(stack))
                return
            }
        }
        if (player is ServerPlayer) syncMainHand(player, hand, anchor)
        else setAnchorFirstSelection(stack, anchor)
    }

    fun syncMainHand(player: ServerPlayer, hand: InteractionHand, anchorFirstOrNull: BlockPos?) {
        val stack = player.getItemInHand(hand)
        if (stack.item !is WaterslideTrackItem) return
        if (anchorFirstOrNull == null) clearPendingConnection(stack) else setAnchorFirstSelection(stack, anchorFirstOrNull)
        player.setItemInHand(hand, stack)
        if (hand == InteractionHand.MAIN_HAND) syncSlot(player, player.inventory.selected)
    }

    // The old custom payload conflates packed (0,0,0) with absence. Item components retain presence.
    fun syncSlot(player: ServerPlayer, slot: Int) {
        if (slot !in 0..8) return
        player.connection.send(ClientboundContainerSetSlotPacket(
            ClientboundContainerSetSlotPacket.PLAYER_INVENTORY, 0, slot, player.inventory.getItem(slot)
        ))
    }

    fun clearServerTrackSelection(player: ServerPlayer, hand: InteractionHand) {
        syncMainHand(player, hand, null)
    }

    fun commitSecondAnchorOnServer(
        player: ServerPlayer,
        hand: InteractionHand,
        firstAnchor: BlockPos?,
        secondAnchor: BlockPos
    ): Boolean {
        if (firstAnchor == null || firstAnchor == secondAnchor) return INVALID.reject(player)
        val level = player.serverLevel()
        val stack = player.getItemInHand(hand)
        if (stack.item !is WaterslideTrackItem) return false
        val selected = readAnchorFirstSelection(stack)
        if (selected != firstAnchor) return STALE.reject(player)
        val ok = connect(level, player, firstAnchor, secondAnchor)
        clearServerTrackSelection(player, hand)
        return ok
    }

    fun tryConnectSecondAnchorOnServer(
        level: ServerLevel,
        player: Player,
        stack: ItemStack,
        secondAnchor: BlockPos,
        hand: InteractionHand
    ): Boolean {
        if (player !is ServerPlayer || player.serverLevel() !== level || player.getItemInHand(hand) !== stack) return false
        return commitSecondAnchorOnServer(player, hand, readAnchorFirstSelection(stack), secondAnchor)
    }

    /** Positions are real plot block positions. Never search every sublevel for a local-coordinate match. */
    private fun editableAnchor(player: ServerPlayer, pos: BlockPos, checkReach: Boolean = true): WaterslideAnchorBlockEntity? {
        fun fail(reason: SlideEditFailure): WaterslideAnchorBlockEntity? {
            reason.reject(player)
            return null
        }
        val level = player.serverLevel()
        if (!player.isAlive || player.isSpectator || !player.mayBuild()) return fail(DENIED)
        if (!level.hasChunkAt(pos)) return fail(MISSING)
        val be = level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: return fail(MISSING)
        if (!level.mayInteract(player, pos)) return fail(DENIED)
        if (!be.radius.isFinite() || be.radius <= 0 || !be.jointBankRadians.isFinite() ||
            be.hasLift() && !be.storedLiftBlocks.isFinite() || be.openEndExtensionBlocks !in 0f..256f) return fail(INVALID)
        // A remote neighbor can be another full span away from the selected endpoints.
        if (!checkReach) return be
        val sub = Sable.HELPER.getContaining(level, pos)
        val world = if (sub == null) Vec3.atCenterOf(pos) else
            SubSlideSpaceAccess(level, sub as? ServerSubLevel ?: return fail(SPACE)).toWorld(Vec3.atCenterOf(pos))
        val range = player.blockInteractionRange() + CoasterTrackGauge.maxCoasterCurvePacketInteractionRangeBlocks()
        return be.takeIf { player.eyePosition.distanceToSqr(world) <= range * range } ?: fail(REACH)
    }

    private fun editablePeer(player: ServerPlayer, be: WaterslideAnchorBlockEntity, peer: BlockPos): BezierConnection? {
        val level = player.serverLevel()
        val pos = be.blockPos
        val raw = be.anchorPeerCurvesView[peer] ?: run {
            MISSING.reject(player)
            return null
        }
        val other = editableAnchor(player, peer, checkReach = false) ?: return null
        val reverse = other.anchorPeerCurvesView[pos]
        // Older worlds may store a shared profile at just one end.
        val localProfile = be.curveProfileFor(peer)
        val remoteProfile = other.curveProfileFor(pos)
        val problem = when {
            SlideSpace.ofLevelAndSub(level, peer) != SlideSpace.ofLevelAndSub(level, pos) -> SPACE
            reverse == null -> MISSING
            !WaterslideTrackMaterials.isWaterslide(raw) || !WaterslideTrackMaterials.isWaterslide(reverse) ||
                !SlideAnchorClearance.validControls(raw) || !SlideAnchorClearance.validControls(reverse) -> INVALID
            !SlideAnchorClearance.reciprocal(pos, peer, raw, reverse) ||
                localProfile != null && remoteProfile != null && localProfile != remoteProfile -> STALE
            else -> return raw
        }
        problem.reject(player)
        return null
    }

    /** A sector change writes just this edge, not the other legs of either junction. */
    internal fun editableCurve(player: ServerPlayer, a: BlockPos, b: BlockPos): BezierConnection? {
        val be = editableAnchor(player, a) ?: return null
        val raw = editablePeer(player, be, b) ?: return null
        return if (raw.isPrimary) raw else raw.secondary()
    }

    /** Report only the first failing check, before calculating candidates or mutating any live BE. */
    fun editableNeighborhood(player: ServerPlayer, pos: BlockPos, checkReach: Boolean = true): WaterslideAnchorBlockEntity? {
        val be = editableAnchor(player, pos, checkReach) ?: return null
        for (peer in be.anchorPeerCurvesView.keys) editablePeer(player, be, peer) ?: return null
        return be
    }

    @JvmStatic fun canEditHandle(player: ServerPlayer, be: WaterslideAnchorBlockEntity, target: Vec3): Boolean {
        val stack = player.mainHandItem
        if (!AllItems.WRENCH.isIn(stack) && stack.item !== ModItems.BRASS_PLIER) return false
        if (!target.lengthSqr().isFinite()) return INVALID.reject(player)
        val range = CoasterTrackGauge.maxCoasterCurvePacketInteractionRangeBlocks().toDouble()
        if (!player.canInteractWithBlock(be.blockPos, range)) return REACH.reject(player)
        if (editableNeighborhood(player, be.blockPos) !== be) return false
        return be.anchorPeerCurvesView.isNotEmpty() || MISSING.reject(player)
    }

    @JvmStatic fun canCommitPreview(player: ServerPlayer, be: WaterslideAnchorBlockEntity,
                                    preview: CoasterBezierHandleEdit.PreviewResult, repin: Boolean): Boolean {
        if (!preview.valid() || preview.edited() == null || preview.allUpdated().isEmpty()) return INVALID.reject(player)
        val legs = be.anchorPeerCurvesView
        SlideAnchorClearance.batchProblem(be.blockPos, legs, preview.allUpdated(), repin)?.let { return it.reject(player) }
        for (curve in preview.allUpdated()) {
            val a = curve.bePositions.first
            val b = curve.bePositions.second
            if (a != be.blockPos && b != be.blockPos) {
                val hub = if (a in legs) a else b
                val peer = if (hub == a) b else a
                val other = editableNeighborhood(player, hub, checkReach = false) ?: return false
                if (other.anchorPeerCurvesView[peer]?.isPrimary != (hub == a)) return STALE.reject(player)
            }
            SlideAnchorClearance.validate(player.serverLevel(), curve)?.let { return it.reject(player) }
        }
        return true
    }

    private fun connect(level: ServerLevel, player: ServerPlayer, first: BlockPos, secondAnchor: BlockPos): Boolean {
        val beA = editableNeighborhood(player, first) ?: return false
        val beB = editableNeighborhood(player, secondAnchor) ?: return false
        if (SlideSpace.ofLevelAndSub(level, first) != SlideSpace.ofLevelAndSub(level, secondAnchor)) return SPACE.reject(player)
        if (beA.anchorPeerCurvesView.containsKey(secondAnchor)) return true

        val result = WaterslideConnectionRules.validate(level, first, secondAnchor)
        if (!result.valid) return INVALID.reject(player)

        val placement = CoasterAnchorBezierOptimizer.buildAnchorAnchorPlacement(
            level, first, secondAnchor, WaterslideTrackMaterials.WATERSLIDE, false
        ) ?: return INVALID.reject(player)
        val primary = placement.primary()
        if (!CoasterAnchorBezierOptimizer.isBuiltPlacementCurveValid(primary)) return INVALID.reject(player)
        val smoothing = WaterslideNeighborSmoothing.build(level, first, secondAnchor, primary, placement)
            ?: return INVALID.reject(player)
        val oriented = inlineHandlesTowardPeer(smoothing.primary)
        // CCS can make the second click the primary end. Require both
        // checked positions and keep that orientation for attachment t.
        val primaryOwner = when {
            oriented.bePositions.first == first && oriented.bePositions.second == secondAnchor -> beA
            oriented.bePositions.first == secondAnchor && oriented.bePositions.second == first -> beB
            else -> return INVALID.reject(player)
        }
        SlideAnchorClearance.validate(level, oriented)?.let { return it.reject(player) }
        val neighbors = smoothing.neighbors.map { curve ->
            val candidate = if (curve.isPrimary) curve else curve.secondary()
            val a = candidate.bePositions.first
            val b = candidate.bePositions.second
            if (listOf(beA, beB).none { hub ->
                    hub.blockPos == a && b in hub.anchorPeerCurvesView || hub.blockPos == b && a in hub.anchorPeerCurvesView
                }) return STALE.reject(player)
            SlideAnchorClearance.validate(level, candidate)?.let { return it.reject(player) }
            val owner = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return MISSING.reject(player)
            if (owner.anchorPeerCurvesView[b]?.isPrimary != true) return STALE.reject(player)
            owner to candidate
        }.distinctBy { (_, curve) -> curve.bePositions.first to curve.bePositions.second }
        CoasterTrackPropagator.runBatchUpdate(level, Runnable {
            primaryOwner.putAnchorPeerCurve(level, oriented.bePositions.second, oriented)
            for ((owner, curve) in neighbors) owner.putAnchorPeerCurve(level, curve.bePositions.second, curve)
            beA.initCurveSectorConfig(level, secondAnchor)
        })
        logJunction(level, first, secondAnchor, placement)
        CreateWaterparked.LOGGER.debug("Slide connected {} -> {}", first, secondAnchor)

        return true
    }

// junction alignment check
    private fun logJunction(
        level: ServerLevel,
        a: BlockPos,
        b: BlockPos,
        result: CoasterAnchorBezierOptimizer.AnchorAnchorBuildResult
    ) {
        val dots = result.neighborJoinWrites.mapNotNull { write ->
            val raw = (level.getBlockEntity(write.sharedAnchor()) as? CoasterAnchorpointBlockEntity)
                ?.getAnchorPeerCurvesView()?.get(write.remotePos()) ?: return@mapNotNull null
            val bc = if (raw.isPrimary) raw else raw.secondary()
            val committed = (level.getBlockEntity(a) as? CoasterAnchorpointBlockEntity)
                ?.getAnchorPeerCurvesView()?.get(b) ?: return@mapNotNull null
            val primaryBc = if (committed.isPrimary) committed else committed.secondary()
            val nAxis = axisAt(bc, write.sharedAnchor()) ?: return@mapNotNull null
            val pAxis = axisAt(primaryBc, write.sharedAnchor()) ?: return@mapNotNull null
            nAxis.normalize().dot(pAxis.normalize())
        }
        CreateWaterparked.LOGGER.debug(
            "Slide junction {} -> {}: smoothedNeighbors={} axisDot={}",
            a, b, result.neighborJoinWrites.size, dots
        )
    }

    private fun axisAt(bc: BezierConnection, anchor: BlockPos): Vec3? {
        return if (bc.bePositions.getFirst() == anchor) {
            bc.axes.getFirst()
        } else if (bc.bePositions.getSecond() == anchor) {
            bc.axes.getSecond()
        } else {
            null
        }
    }

    // both handles are forced onto the anchor-to-anchor line, pointing
    // inwards (A --o o-- B); lengths stay untouched and the actual curve
    // endpoints (with the anchor lift) stay on the axis
    private fun inlineHandlesTowardPeer(curve: BezierConnection): BezierConnection {
        val p0 = curve.getPosition(0.0)
        val p1 = curve.getPosition(1.0)
        val u = p1.subtract(p0)
        val len = u.length()
        if (len < 1.0E-6) return curve
        val axis = u.scale(1.0 / len)
        val s0 = p0.add(axis.scale(curve.starts.getFirst().subtract(p0).length()))
        val s1 = p1.subtract(axis.scale(curve.starts.getSecond().subtract(p1).length()))
        return rebuildCurve(curve, s0, s1, axis, axis.scale(-1.0))
    }

    private fun rebuildCurve(
        curve: BezierConnection,
        s0: net.minecraft.world.phys.Vec3,
        s1: net.minecraft.world.phys.Vec3,
        ax0: net.minecraft.world.phys.Vec3,
        ax1: net.minecraft.world.phys.Vec3
    ): BezierConnection {
        val out = BezierConnection(
            curve.bePositions,
            net.createmod.catnip.data.Couple.create(s0, s1),
            net.createmod.catnip.data.Couple.create(ax0, ax1),
            curve.normals,
            curve.isPrimary,
            curve.hasGirder,
            curve.material
        )
        if (curve.smoothing != null) {
            out.smoothing = curve.smoothing?.copy()
        }
        return out
    }
}
