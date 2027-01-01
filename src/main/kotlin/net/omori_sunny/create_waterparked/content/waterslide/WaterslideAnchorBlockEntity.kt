package net.omori_sunny.create_waterparked.content.waterslide

import com.simibubi.create.AllBlocks
import com.simibubi.create.api.contraption.transformable.TransformableBlockEntity
import com.simibubi.create.content.contraptions.StructureTransform
import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform
import dev.silvergold.simulatedcoasters.track.assembly.CoasterBezierAssemblyRotationFix
import dev.silvergold.simulatedcoasters.track.CoasterPeerCurveHandleLengths
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlock
import dev.silvergold.simulatedcoasters.track.graph.CoasterTrackPropagator
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract as Lift
import net.omori_sunny.create_waterparked.game.flow.solver.SlideAnchorClearance
import net.omori_sunny.create_waterparked.game.fluids.SlideFluidTank
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.createmod.catnip.data.Couple
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeVisual
import net.omori_sunny.create_waterparked.client.render.WaterslideCurveRenderer
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex
import net.omori_sunny.create_waterparked.game.SlideEditFailure
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.network.Connection
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler

/** The editor and the server move the same endpoints. The tentative curve
 * owns its handle lengths until the server has validated every incident leg. */
internal fun BezierConnection.withSlideCenters(first: Vec3?, second: Vec3?): BezierConnection {
    val ends = Couple.create(first ?: starts.first, second ?: starts.second)
    val next = BezierConnection(bePositions, ends, axes, normals, true, hasGirder, material)
    next.smoothing = smoothing?.copy()
    // copyEdgeLengths would publish the proposed lengths to the live edge.
    CoasterPeerCurveHandleLengths.getCanonicalLengths(this)?.let {
        CoasterPeerCurveHandleLengths.putPreviewCanonical(next, it.first, it.second)
    }
    return next
}

class WaterslideAnchorBlockEntity(pos: BlockPos, state: BlockState) :
    CoasterAnchorpointBlockEntity(pos, state), TransformableBlockEntity {

    var waterActive: Boolean = false
        private set

    var radius: Float = ModConfig.defaultSlideRadius()
        private set

    var legacySlideGeometry = false
        private set
    fun rawSlideLift(): Float = super.getLiftBlocks().takeIf { it.isFinite() } ?: .5f
    val mountingFace get() = blockState.getValue(CoasterAnchorpointBlock.FACING)

    fun slideLiftNormal(): Vec3 {
        val lvl = level
        return if (legacySlideGeometry && lvl != null) CoasterAnchorpointBlockEntity.anchorLiftDirection(lvl, blockPos)
            else Vec3.atLowerCornerOf(mountingFace.normal)
    }

    private fun solvedLift(raw: Float, r: Float, profiles: Collection<SlideProfile>): Double {
        if (legacySlideGeometry) return (raw + r).toDouble()
        // Enclose every incident profile, including the blend at a two-leg junction.
        val multiplier = maxOf(1.0, profiles.maxOfOrNull { it.maxMultiplier.toDouble() } ?: 1.0)
        val shell = Lift.outerRadius(r.toDouble(), ModConfig.wallThickness().toDouble(), multiplier)
        return Lift.effectiveLift(r.toDouble(), raw.toDouble(), Lift.safeLift(shell))
    }

    override fun getLiftBlocks(): Float = solvedLift(rawSlideLift(), radius, curveProfiles.values).toFloat()

    fun resolvedSlideCenter(rawLift: Float): Vec3 = resolvedSlideCenter(
        rawLift.takeIf { it.isFinite() } ?: rawSlideLift(), radius, curveProfiles.values)

    internal fun centerForRadius(r: Float): Vec3 = resolvedSlideCenter(rawSlideLift(), r, curveProfiles.values)

    private fun resolvedSlideCenter(raw: Float, r: Float, profiles: Collection<SlideProfile>): Vec3 {
        val lvl = level
        val base = if (legacySlideGeometry && lvl != null) CoasterAnchorpointBlockEntity.worldCenterBase(lvl, blockPos)
            else Lift.base(blockPos, mountingFace)
        return base.add(slideLiftNormal().scale(solvedLift(raw, r, profiles)))
    }

    val sectorConfigs: MutableMap<BlockPos, WaterslideSectorConfig> = mutableMapOf()

    val curveProfiles: MutableMap<BlockPos, SlideProfile> = mutableMapOf()

    val ghostBlocks: MutableMap<BlockPos, MutableList<GhostBlockEntry>> = mutableMapOf()


    val wateredCurves: MutableMap<BlockPos, Boolean> = mutableMapOf()

    var supportBracketMaterial: BlockState = AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        private set
    var supportBeamMaterial: BlockState = AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        private set
    private var supportReceipt = ItemStack.EMPTY
    // Never mint a second payment from contradictory old slots; keep raw evidence for repair.
    private var legacyEvidence: CompoundTag? = null
    var supportRevision = 0L
        private set
    var supportBracketVisible: Boolean = true
        private set
    var supportBeamVisible: Boolean = true
        private set

    fun setSupportVisible(part: WaterslideSupportPart, visible: Boolean) {
        if (supportBracketVisible == visible && supportBeamVisible == visible) return
        supportRevision++
        supportBracketVisible = visible
        supportBeamVisible = visible
        setChanged()
        notifyBlockUpdated()
    }

    fun isSupportVisible(part: WaterslideSupportPart): Boolean =
        supportBracketVisible && supportBeamVisible

    fun supportMaterial(part: WaterslideSupportPart): BlockState =
        if (!AllBlocks.COPYCAT_BASE.has(supportBracketMaterial)) supportBracketMaterial
        else supportBeamMaterial

    fun supportConsumedItem(part: WaterslideSupportPart): ItemStack = supportReceipt.copy()

    fun hasCustomSupportMaterial(part: WaterslideSupportPart): Boolean =
        !AllBlocks.COPYCAT_BASE.has(supportBracketMaterial) ||
            !AllBlocks.COPYCAT_BASE.has(supportBeamMaterial)

    fun setSupportMaterial(part: WaterslideSupportPart, material: BlockState, consumed: ItemStack) {
        supportRevision++
        supportBracketMaterial = material
        supportBeamMaterial = material
        supportReceipt = consumed.copyWithCount(1)
        setChanged()
        notifyBlockUpdated()
    }

    fun cycleSupportMaterial(part: WaterslideSupportPart): Boolean {
        val cycled = WaterslideSupportMaterials.cycleMaterial(supportMaterial(part)) ?: return false
        supportRevision++
        supportBracketMaterial = cycled
        supportBeamMaterial = cycled
        setChanged()
        notifyBlockUpdated()
        return true
    }

    fun resetSupportMaterial(part: WaterslideSupportPart): ItemStack {
        val returned = supportConsumedItem(part)
        supportBracketMaterial = AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        supportBeamMaterial = AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        supportReceipt = ItemStack.EMPTY
        supportRevision++
        setChanged()
        notifyBlockUpdated()
        return returned
    }

    fun dropSupportConsumedItems() {
        val lvl = level ?: return
        if (lvl.isClientSide) return
        val paid = supportReceipt
        supportReceipt = ItemStack.EMPTY
        supportRevision++
        if (!paid.isEmpty) net.minecraft.world.level.block.Block.popResource(lvl, blockPos, paid)
    }

    private val waterTank = SlideFluidTank(ModConfig.anchorFluidCapacity()) { onWaterChanged() }
    private val amountSync = AnchorAmountSync()
    private val waterHandler get() = waterTank.inlet
    fun fluidView(extract: Boolean): IFluidHandler = if (extract) waterTank.outlet else waterHandler
    fun slideFluid(): FluidStack = waterTank.fluid.copy()
    fun writeCapturedTank(tag: CompoundTag, registries: HolderLookup.Provider) {
        tag.putInt("SlideTankVersion",1)
        tag.put("WaterTank", waterTank.save(registries))
        tag.putDouble("SlideDrainFraction",drainAccum)
    }
    private var drainAccum = 0.0

    fun isCurveWatered(peer: BlockPos): Boolean = wateredCurves[peer.immutable()] ?: false

    fun setCurveWatered(peer: BlockPos, watered: Boolean) {
        val key = peer.immutable()
        if (wateredCurves[key] == watered) return
        if (watered) wateredCurves[key] = true else wateredCurves.remove(key)
        setChanged()
        notifyBlockUpdated()
        waterStructureChanged()
    }

    fun hasWater(): Boolean = waterTank.fluidAmount > 0
    internal fun canSupplySlide(multi: Boolean) = hasWater() && (multi || waterTank.fluid.fluid.isSame(Fluids.WATER))

    fun waterAmount(): Int = waterTank.fluidAmount

    fun refillWater() {
        if (waterTank.fluidAmount < waterTank.capacity) {
            val filled = waterTank.fill(
                FluidStack(Fluids.WATER, waterTank.capacity),
                IFluidHandler.FluidAction.EXECUTE
            )
            if (filled > 0) {
                net.omori_sunny.create_waterparked.CreateWaterparked.LOGGER.debug(
                    "Anchor {} refilled {} mb", blockPos, filled
                )
            }
        }
    }

    internal fun drainSlideFluid(mb: Int): FluidStack = waterTank.drain(mb, IFluidHandler.FluidAction.EXECUTE)
    fun drainWater(mb: Int): Int = drainSlideFluid(mb).amount

    fun waterDrainAccum(): Double = drainAccum

    fun addDrainAccum(value: Double) {
        drainAccum += value
    }

    fun resetDrainAccum() {
        drainAccum = 0.0
    }

    private fun onWaterChanged() {
        val world = level ?: return
        if (world.isClientSide) return
        // Save every mB. Only changes of fluid or wet/dry state affect the water field.
        setChanged()
        if (hasWater() && lastFluid != null && FluidStack.isSameFluidSameComponents(lastFluid!!,waterTank.fluid)) {
            amountSync.changed()
            return
        }
        if (!hasWater() && lastFluid == null) return
        amountSync.reset()
        lastFluid = waterTank.fluid.takeUnless { it.isEmpty }?.copyWithAmount(1)
        notifyBlockUpdated()
        waterStructureChanged()
    }

    private fun syncTankAmount(world: ServerLevel) {
        if (!amountSync.tick() || !hasWater() || isRemoved || world.getBlockEntity(blockPos) !== this) return
        val players = world.chunkSource.chunkMap.getPlayers(ChunkPos(blockPos), false)
        if (players.isEmpty()) return
        val packet = ClientboundBlockEntityDataPacket.create(this) { _, _ ->
            CompoundTag().apply { putInt(TANK_AMOUNT, waterAmount()) }
        }
        for (player in players) player.connection.send(packet)
    }

    // A gauge update is not a full anchor snapshot: never read curves, receipts or support data from it.
    override fun onDataPacket(connection: Connection, packet: ClientboundBlockEntityDataPacket, registries: HolderLookup.Provider) {
        if (!packet.tag.contains(TANK_AMOUNT)) return super.onDataPacket(connection, packet, registries)
        val amount = packet.tag.getInt(TANK_AMOUNT)
        if (level?.isClientSide == true && hasWater() && amount in 1..waterTank.capacity)
            waterTank.fluid.amount = amount
    }

    fun sectorConfigFor(peer: BlockPos): WaterslideSectorConfig =
        sectorConfigs.getOrPut(peer.immutable()) { WaterslideSectorConfig.defaultConfig() }

    fun setSectorConfig(peer: BlockPos, config: WaterslideSectorConfig) {
        sectorConfigs[peer.immutable()] = config
        sectorChanged()
    }

    private fun sectorChanged() {
        setChanged()
        notifyBlockUpdated()
        waterStructureChanged()
    }

    fun removeSectorConfig(peer: BlockPos) {
        if (sectorConfigs.remove(peer.immutable()) == null) return
        removeWateredCurve(peer)
        setChanged()
        notifyBlockUpdated()
        waterStructureChanged()
    }

    fun curveProfileFor(peer: BlockPos): SlideProfile? = curveProfiles[peer.immutable()]

    fun setCurveProfile(peer: BlockPos, profile: SlideProfile?) {
        if (curveProfileFor(peer) != profile) applyGeometry(listOf(withProfile(peer, profile)))
    }

    internal fun editSharedProfile(other: WaterslideAnchorBlockEntity, profile: SlideProfile?): SlideEditFailure? =
        applyGeometry(listOf(withProfile(other.blockPos, profile), other.withProfile(blockPos, profile)))

    private fun withProfile(peer: BlockPos, profile: SlideProfile?): Geometry {
        val proposed = curveProfiles.toMutableMap()
        if (profile == null) proposed.remove(peer) else proposed[peer.immutable()] = profile
        return Geometry(this, radius, proposed)
    }

    fun ghostBlocksForPeer(peer: BlockPos): List<GhostBlockEntry> =
        ghostBlocks[peer.immutable()] ?: emptyList()

    fun ghostBlockCount(peer: BlockPos): Int = ghostBlocksForPeer(peer).size

    fun nextGhostId(peer: BlockPos): Int =
        (ghostBlocksForPeer(peer).maxOfOrNull { it.id } ?: 0) + 1

    fun ghostBlockAtCell(peer: BlockPos, cell: BlockPos): GhostBlockEntry? =
        ghostBlocksForPeer(peer).firstOrNull { it.cell == cell }

    fun addGhostBlock(peer: BlockPos, entry: GhostBlockEntry): Boolean {
        val entries = ghostBlocks.getOrPut(peer.immutable()) { mutableListOf() }
        if (entries.any { it.cell == entry.cell }) return false
        entries.add(entry)
        setChanged()
        notifyBlockUpdated()
        return true
    }

    fun removeGhostBlock(peer: BlockPos, cell: BlockPos): Boolean {
        val entries = ghostBlocks[peer.immutable()] ?: return false
        val before = entries.size
        entries.removeAll { it.cell == cell }
        if (entries.size == before) return false
        if (entries.isEmpty()) ghostBlocks.remove(peer.immutable())
        setChanged()
        notifyBlockUpdated()
        return true
    }

    fun removeGhostBlocksForPeer(peer: BlockPos) {
        if (ghostBlocks.remove(peer.immutable()) == null) return
        setChanged()
        notifyBlockUpdated()
    }

    fun removeWateredCurve(peer: BlockPos) {
        if (wateredCurves.remove(peer.immutable()) == null) return
        setChanged()
        notifyBlockUpdated()
        waterStructureChanged()
    }

    fun resetRadiusIfEmpty() {
        if (legCount() != 0) return
        val def = ModConfig.defaultSlideRadius()
        if (radius == def && !legacySlideGeometry) return
        legacySlideGeometry = false
        radius = def
        setChanged()
        notifyBlockUpdated()
        waterStructureChanged()
    }

    fun initCurveSectorConfig(level: ServerLevel, peer: BlockPos) {
        val peerPos = peer.immutable()
        val peerBe = level.getBlockEntity(peerPos) as? WaterslideAnchorBlockEntity
        val remote = peerBe?.sectorConfigs?.get(blockPos.immutable())
        val local = sectorConfigs[peerPos]

        val config = local ?: remote ?: inheritedSectorConfig(level, peerPos)
            ?: WaterslideSectorConfig.defaultConfig()
        if (local == null) setSectorConfig(peerPos, config)
        if (remote == null) peerBe?.setSectorConfig(blockPos, config)
    }

    private fun inheritedSectorConfig(level: Level, peerPos: BlockPos): WaterslideSectorConfig? {
        for ((p, c) in sectorConfigs) {
            if (p != peerPos && anchorPeerCurvesView.containsKey(p)) return c.copyOf()
        }
        val peerBe = level.getBlockEntity(peerPos) as? WaterslideAnchorBlockEntity ?: return null
        for ((p, c) in peerBe.sectorConfigs) {
            if (p != blockPos && peerBe.anchorPeerCurvesView.containsKey(p)) return c.copyOf()
        }
        return null
    }

    fun setWaterActive(active: Boolean) {
        if (waterActive == active) return
        waterActive = active
        setChanged()
        notifyBlockUpdated()
        waterStructureChanged()
    }

    override fun onLoad() {
        super.onLoad()
        val lvl = level ?: return
        if (lvl.isClientSide) {
            WaterslideCurveRenderer.registerClientAnchor(this)
        } else {
            SlideAnchorIndex.register(lvl, blockPos)
        }
    }

    override fun onChunkUnloaded() {
        super.onChunkUnloaded()
        val lvl = level ?: return
        if (lvl.isClientSide) {
            WaterslideCurveRenderer.unregisterClientAnchor(this)
        } else {
            SlideAnchorIndex.unregister(lvl, blockPos)
        }
    }

    override fun remove() {
        val lvl = level
        if (lvl?.isClientSide == true) {
            WaterslideCurveRenderer.unregisterClientAnchor(this)
        } else if (lvl != null) {
            SlideAnchorIndex.unregister(lvl, blockPos)
        }
        super.remove()
    }

    override fun getRenderBoundingBox(): AABB {
        var box = AABB(blockPos)
        for ((peer, raw) in anchorPeerCurvesView) {
            val primary = if (raw.isPrimary) raw else raw.secondary()
            if (!WaterslideTrackMaterials.isWaterslide(primary)) continue
            val far = level?.takeIf { it.hasChunkAt(peer) }?.getBlockEntity(peer) as? WaterslideAnchorBlockEntity
            val r = maxOf(radius,far?.radius ?: ModConfig.clampSlideRadius(Float.MAX_VALUE))
            val m = maxOf(1f,curveProfiles.values.maxOfOrNull { it.maxMultiplier } ?: 1f,
                if (far == null) SlideProfile.MAX_MULTIPLIER else far.curveProfiles.values.maxOfOrNull { it.maxMultiplier } ?: 1f)
            val extent = (r + ModConfig.wallThickness()) * m + 1.0
            box = box.minmax(primary.bounds.inflate(extent + maxOf(openEndExtensionBlocks,far?.openEndExtensionBlocks ?: 0f)))
        }
        return box
    }

    fun setRadius(newRadius: Float) {
        if (!newRadius.isFinite()) return
        editRadius(ModConfig.clampSlideRadius(newRadius))
    }

    internal fun editRadius(value: Float): SlideEditFailure? {
        if (!value.isFinite() || value != ModConfig.clampSlideRadius(value)) return SlideEditFailure.INVALID
        if (radius == value) return null
        return applyGeometry(listOf(Geometry(this, value, curveProfiles.toMap())))
    }

    private data class Geometry(val anchor: WaterslideAnchorBlockEntity, val radius: Float,
                                val profiles: Map<BlockPos, SlideProfile>) {
        val center = anchor.resolvedSlideCenter(anchor.rawSlideLift(), radius, profiles.values)
    }

    /** A sketch can change both hubs and their outside legs. Build each final primary once;
     * neither profile maps nor endpoint curves may change until the entire batch is valid. */
    private fun applyGeometry(changes: List<Geometry>): SlideEditFailure? {
        val lvl = level as? ServerLevel
        val byPos = changes.associateBy { it.anchor.blockPos }
        val profilesByPos = byPos.mapValues { it.value.profiles }
        val pending = mutableListOf<Pair<WaterslideAnchorBlockEntity, BezierConnection>>()
        if (lvl != null) for ((pos, change) in byPos) {
            for ((peer, raw) in change.anchor.anchorPeerCurvesView) {
                if (!raw.isPrimary && peer in byPos) continue
                if (!lvl.hasChunkAt(peer)) return SlideEditFailure.MISSING
                val other = lvl.getBlockEntity(peer) as? WaterslideAnchorBlockEntity ?: return SlideEditFailure.MISSING
                if (!SlideAnchorClearance.reciprocal(pos, peer, raw, other.anchorPeerCurvesView[pos])) return SlideEditFailure.STALE
                val owner = if (raw.isPrimary) change.anchor else other
                val bc = owner.anchorPeerCurvesView[if (raw.isPrimary) peer else pos] ?: return SlideEditFailure.MISSING
                val first = byPos[bc.bePositions.first]
                val second = byPos[bc.bePositions.second]
                val next = bc.withSlideCenters(first?.center, second?.center)
                SlideAnchorClearance.validate(lvl, next, first?.radius, second?.radius, profilesByPos)?.let { return it }
                pending += owner to next
            }
        }
        fun publish() {
            for ((anchor, radius, profiles) in changes) {
                anchor.radius = radius
                anchor.curveProfiles.clear()
                anchor.curveProfiles.putAll(profiles)
            }
            if (lvl != null) for ((owner, curve) in pending) {
                CoasterPeerCurveHandleLengths.commitPreviewLengths(curve)
                owner.putAnchorPeerCurve(lvl, curve.bePositions.second, curve)
            }
            for (change in changes) with(change.anchor) {
                setChanged()
                notifyBlockUpdated()
                waterStructureChanged()
            }
        }
        if (lvl != null) CoasterTrackPropagator.runBatchUpdate(lvl, Runnable { publish() }) else publish()
        return null
    }

    private fun waterStructureChanged() {
        val lvl = level
        if (lvl != null && !lvl.isClientSide) {
            net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
                .markSpaceDirty(lvl, SlideSpace.ofLevelAndSub(lvl, blockPos))
        }
    }

    private fun notifyBlockUpdated() {
        if (level != null && !level!!.isClientSide) {
            notifyUpdate()
        }
    }

    override fun read(source: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        val tag = relocatedAnchorTag(source, blockPos)
        waterActive = if (tag.contains("WaterActive", 1)) tag.getBoolean("WaterActive") else false
        radius = if (tag.contains("Radius", 5)) {
            ModConfig.clampSlideRadius(tag.getFloat("Radius").takeIf { it.isFinite() } ?: ModConfig.defaultSlideRadius())
        } else {
            ModConfig.defaultSlideRadius()
        }
        super.read(Lift.tagForRead(tag), registries, clientPacket)
        legacySlideGeometry = tag.getInt("SlideGeometryVersion") < 1 && anchorPeerCurvesView.isNotEmpty()
        sectorConfigs.clear()
        for (entry in tag.getList("SectorConfigs", 10)) {
            if (entry is CompoundTag && entry.contains("Peer", 4) && entry.contains("Config", 10)) {
                sectorConfigs[BlockPos.of(entry.getLong("Peer"))] =
                    WaterslideSectorConfig.read(entry.getCompound("Config"))
            }
        }
        sectorConfigs.keys.retainAll(anchorPeerCurvesView.keys)
        curveProfiles.clear()
        for (entry in tag.getList("CurveProfiles", 10)) {
            if (entry is CompoundTag && entry.contains("Peer", 4) && entry.contains("Profile", 10)) {
                SlideProfile.read(entry.getCompound("Profile"))?.let {
                    curveProfiles[BlockPos.of(entry.getLong("Peer"))] = it
                }
            }
        }
        curveProfiles.keys.retainAll(anchorPeerCurvesView.keys)
        ghostBlocks.clear()
        for (entry in tag.getList("GhostBlocks", 10)) {
            if (entry !is CompoundTag || !entry.contains("Peer", 4) || !entry.contains("Cell", 4)) continue
            val state = NbtUtils.readBlockState(blockHolderGetter(), entry.getCompound("State")) ?: continue
            val ghost = GhostBlockEntry.read(entry, state, registries) ?: continue
            ghostBlocks.getOrPut(BlockPos.of(entry.getLong("Peer"))) { mutableListOf() }.add(ghost)
        }
        ghostBlocks.keys.retainAll(anchorPeerCurvesView.keys)
        wateredCurves.clear()
        for (entry in tag.getList("WateredCurves", 10)) {
            if (entry is CompoundTag && entry.contains("Peer", 4) && entry.contains("Watered", 1)) {
                wateredCurves[BlockPos.of(entry.getLong("Peer"))] = entry.getBoolean("Watered")
            }
        }
        wateredCurves.keys.retainAll(anchorPeerCurvesView.keys)
        supportBracketMaterial = if (tag.contains("SupportBracketMaterial", 10))
            NbtUtils.readBlockState(blockHolderGetter(), tag.getCompound("SupportBracketMaterial"))
                ?: AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        else
            AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        supportBeamMaterial = if (tag.contains("SupportBeamMaterial", 10))
            NbtUtils.readBlockState(blockHolderGetter(), tag.getCompound("SupportBeamMaterial"))
                ?: AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        else
            AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        supportRevision = tag.getLong("SupportRevision")
        legacyEvidence = if (tag.contains("SupportQuarantine",10)) tag.getCompound("SupportQuarantine").copy() else null
        val migrated = tag.contains("SupportReceipt",10)
        val one = tag.getCompound(if (migrated) "SupportReceipt" else "SupportBracketItem")
        val two = if (migrated) CompoundTag() else tag.getCompound("SupportBeamItem")
        val paid = ItemStack.parseOptional(registries,one)
        val other = ItemStack.parseOptional(registries,two)
        fun valid(s: ItemStack) = s.count == 1 && (s.item as? net.minecraft.world.item.BlockItem)?.block == supportMaterial(WaterslideSupportPart.BEAM).block
        supportReceipt = when { valid(paid) -> paid; valid(other) -> other; else -> ItemStack.EMPTY }
        if ((!one.isEmpty && !valid(paid)) || (!two.isEmpty && !valid(other)) ||
            (!paid.isEmpty && !other.isEmpty && !ItemStack.isSameItemSameComponents(paid,other))) {
            legacyEvidence = CompoundTag().apply { put("Bracket",one.copy()); put("Beam",two.copy()) }
            net.omori_sunny.create_waterparked.CreateWaterparked.LOGGER.warn("Ambiguous slide support receipt at {}; preserved original data",blockPos)
        }
        supportBracketVisible = if (tag.contains("SupportBracketVisible", 1))
            tag.getBoolean("SupportBracketVisible") else true
        supportBeamVisible = if (tag.contains("SupportBeamVisible", 1))
            tag.getBoolean("SupportBeamVisible") else true
        waterTank.restore(registries, tag.getCompound("WaterTank"))
        amountSync.reset()
        drainAccum = tag.getDouble("SlideDrainFraction").takeIf { it in 0.0..1.0 } ?: 0.0
        lastFluid = waterTank.fluid.takeUnless { it.isEmpty }?.copyWithAmount(1)
        if (level?.isClientSide == true) {
            WaterslideTubeVisual.refreshAnchor(blockPos)
        } else if (level != null) {
            val topoSig = StringBuilder()
            for ((peer, raw) in anchorPeerCurvesView) {
                if (raw == null) continue
                val bc = if (raw.isPrimary) raw else raw.secondary()
                if (bc == null) continue
                topoSig.append(peer.asLong()).append('=').append(bc.getSegmentCount())
                    .append(',').append(bc.starts.getFirst().x).append(',').append(bc.starts.getFirst().y).append(',')
                    .append(bc.starts.getFirst().z).append(',').append(bc.starts.getSecond().x).append(',')
                    .append(bc.starts.getSecond().y).append(',').append(bc.starts.getSecond().z).append(';')
            }
            val sig = topoSig.toString()
            if (sig != lastPeerTopoSig) {
                lastPeerTopoSig = sig
                waterStructureChanged()
            }
        }
    }

    private var lastPeerTopoSig: String? = null

    private var lastFluid: FluidStack? = null

    fun readCaptured(tag: CompoundTag, registries: HolderLookup.Provider?) {
        val regs = registries ?: level?.registryAccess() ?: return
        read(tag, regs, false)
    }

    override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        tag.putBoolean("WaterActive", waterActive)
        tag.putFloat("Radius", radius)
        val list = ListTag()
        for ((peer, config) in sectorConfigs) {
            val entry = CompoundTag()
            entry.putLong("Peer", peer.asLong())
            val configTag = CompoundTag()
            config.write(configTag)
            entry.put("Config", configTag)
            list.add(entry)
        }
        tag.put("SectorConfigs", list)
        val profileList = ListTag()
        for ((peer, profile) in curveProfiles) {
            val entry = CompoundTag()
            entry.putLong("Peer", peer.asLong())
            val profileTag = CompoundTag()
            profile.write(profileTag)
            entry.put("Profile", profileTag)
            profileList.add(entry)
        }
        tag.put("CurveProfiles", profileList)
        val ghostList = ListTag()
        for ((peer, entries) in ghostBlocks) {
            for (entry in entries) {
                val entryTag = CompoundTag()
                entryTag.putLong("Peer", peer.asLong())
                entry.write(entryTag, registries)
                ghostList.add(entryTag)
            }
        }
        tag.put("GhostBlocks", ghostList)
        val wateredList = ListTag()
        for ((peer, watered) in wateredCurves) {
            val entry = CompoundTag()
            entry.putLong("Peer", peer.asLong())
            entry.putBoolean("Watered", watered)
            wateredList.add(entry)
        }
        tag.put("WateredCurves", wateredList)
        tag.put("SupportBracketMaterial", NbtUtils.writeBlockState(supportBracketMaterial))
        tag.put("SupportBeamMaterial", NbtUtils.writeBlockState(supportBeamMaterial))
        tag.put("SupportReceipt", supportReceipt.saveOptional(registries))
        tag.putLong("SupportRevision",supportRevision)
        legacyEvidence?.let { tag.put("SupportQuarantine",it.copy()) }
        tag.putBoolean("SupportBracketVisible", supportBracketVisible)
        tag.putBoolean("SupportBeamVisible", supportBeamVisible)
        tag.putInt("SlideGeometryVersion", if (legacySlideGeometry) 0 else Lift.GEOMETRY_VERSION)
        tag.putInt("SlideFluidVersion",1)
        writeCapturedTank(tag,registries)
        super.write(tag, registries, clientPacket)
    }

    override fun rewriteNeighborPositionsAfterAssemblyTransform(transform: AssemblyTransform) {
        val access = this as? AnchorPeerCurveDataAccess
        if (level is ServerLevel && access != null && anchorPeerCurvesView.isNotEmpty()) {
            // CCS rotates the primary Bezier in place before this callback. Give
            // its key rewrite the original addresses, since read() already
            // translated them into the destination grid. This also lets CCS
            // update the lift, tints and client data with the real transform.
            val turn = CoasterBezierAssemblyRotationFix.yAxisStructureRotation(transform)
            val relative = blockPos.subtract(transform.apply(BlockPos.ZERO))
            val oldSelf = turn?.unapplyWithoutOffset(relative) ?: relative
            val offset = oldSelf.subtract(blockPos)
            val source = anchorPeerCurvesView.keys.associateWith { it.offset(offset) }
            if (turn != null) {
                val rotated = source.mapValues { transform.apply(it.value) }
                for ((peer, curve) in anchorPeerCurvesView) {
                    if (!curve.isPrimary || (peer.asLong() < blockPos.asLong()) ==
                        (rotated.getValue(peer).asLong() < blockPos.asLong())) continue
                    CoasterPeerCurveHandleLengths.getCanonicalLengths(curve)?.let {
                        CoasterPeerCurveHandleLengths.putCanonical(curve, it.second, it.first)
                    }
                }
                remapSectorConfigs(rotated)
                remapKeys(curveProfiles, rotated)
                remapWateredCurves(rotated)
                remapGhostBlocks(rotated, turn)
            }
            remapKeys(access.`waterparked$anchorPeerCurves`(), source)
            remapKeys(access.`waterparked$railRgb`(), source)
            remapKeys(access.`waterparked$beamRgb`(), source)
        }
        super.rewriteNeighborPositionsAfterAssemblyTransform(transform)
    }

    override fun transform(blockEntity: BlockEntity, transform: StructureTransform) {
        supportBracketMaterial = transform.apply(supportBracketMaterial)
        supportBeamMaterial = transform.apply(supportBeamMaterial)

        val access = this as? AnchorPeerCurveDataAccess ?: return
        val oldCurves = access.`waterparked$anchorPeerCurves`()
        if (oldCurves.isEmpty()) return

        val selfPos = worldPosition
        val selfVec = Vec3.atCenterOf(selfPos)
        val newCurves = HashMap<BlockPos, BezierConnection>(oldCurves.size)
        val keyRemap = HashMap<BlockPos, BlockPos>(oldCurves.size)

        for ((oldPeer, bc) in oldCurves.toList()) {
            val selfEndpoint: BlockPos
            val peerEndpoint: BlockPos
            if (oldPeer == bc.bePositions.getSecond()) {
                selfEndpoint = bc.bePositions.getFirst()
                peerEndpoint = bc.bePositions.getSecond()
            } else if (bc.bePositions.getFirst() == selfPos) {
                selfEndpoint = bc.bePositions.getFirst()
                peerEndpoint = bc.bePositions.getSecond()
            } else {
                val first = bc.bePositions.getFirst()
                val second = bc.bePositions.getSecond()
                val firstDist = Vec3.atCenterOf(first).distanceToSqr(selfVec)
                val secondDist = Vec3.atCenterOf(second).distanceToSqr(selfVec)
                selfEndpoint = if (firstDist <= secondDist) first else second
                peerEndpoint = if (selfEndpoint == first) second else first
            }
            val selfEndpointIsFirst = selfEndpoint == bc.bePositions.getFirst()

            val oldDelta = Vec3.atLowerCornerOf(peerEndpoint)
                .subtract(Vec3.atLowerCornerOf(selfEndpoint))

            val selfLocal = transform.unapplyWithoutOffset(
                selfVec.subtract(Vec3.atLowerCornerOf(transform.offset))
            )
            val peerLocal = selfLocal.add(oldDelta)
            val peerGlobal = transform.apply(peerLocal)
            val newPeer = BlockPos.containing(peerGlobal)
            val newSelf = selfPos

            val endpointCenter = Vec3.atCenterOf(selfEndpoint)
            val newStarts = Couple.create(
                transform.applyWithoutOffsetUncentered(
                    bc.starts.getFirst().subtract(endpointCenter)
                ).add(endpointCenter),
                transform.applyWithoutOffsetUncentered(
                    bc.starts.getSecond().subtract(endpointCenter)
                ).add(endpointCenter)
            )
            val newAxes = Couple.create(
                transform.applyWithoutOffsetUncentered(bc.axes.getFirst()),
                transform.applyWithoutOffsetUncentered(bc.axes.getSecond())
            )
            val newNormals = Couple.create(
                transform.applyWithoutOffsetUncentered(bc.normals.getFirst()),
                transform.applyWithoutOffsetUncentered(bc.normals.getSecond())
            )

            val newPositions = if (selfEndpointIsFirst) {
                Couple.create(newSelf, newPeer)
            } else {
                Couple.create(newPeer, newSelf)
            }

            val rebuilt = BezierConnection(
                newPositions, newStarts, newAxes, newNormals,
                bc.primary, bc.hasGirder, bc.getMaterial()
            )
            if (bc.smoothing != null) {
                rebuilt.smoothing = bc.smoothing
            }

            // Translation was handled when the BE loaded. Here a quarter turn
            // or reflection can exchange the canonical low and high endpoints.
            CoasterPeerCurveHandleLengths.getCanonicalLengths(bc)?.let { lengths ->
                val inverted = (selfEndpoint.asLong() < peerEndpoint.asLong()) != (newSelf.asLong() < newPeer.asLong())
                val ordered = if (inverted) lengths.swap() else lengths
                CoasterPeerCurveHandleLengths.putCanonical(rebuilt, ordered.first, ordered.second)
            }
            newCurves[newPeer.immutable()] = rebuilt
            keyRemap[oldPeer] = newPeer
        }

        access.`waterparked$anchorPeerCurves`().clear()
        access.`waterparked$anchorPeerCurves`().putAll(newCurves)
        remapKeys(access.`waterparked$railRgb`(), keyRemap)
        remapKeys(access.`waterparked$beamRgb`(), keyRemap)

        remapSectorConfigs(keyRemap)
        remapKeys(curveProfiles,keyRemap)
        remapWateredCurves(keyRemap)
        remapGhostBlocks(keyRemap, transform)

        CreateWaterparked.LOGGER.debug(
            "Anchor {} contraption transform: {} curve(s) remapped",
            selfPos, keyRemap.size
        )
        setChanged()
    }

    private fun <V> remapKeys(target: MutableMap<BlockPos, V>, keyRemap: Map<BlockPos, BlockPos>) {
        if (target.isEmpty()) return
        val remapped = HashMap<BlockPos, V>(target.size)
        for ((oldKey, value) in target) {
            val newKey = keyRemap[oldKey]
            if (newKey != null) remapped[newKey.immutable()] = value
        }
        target.clear()
        target.putAll(remapped)
    }

    private fun remapSectorConfigs(keyRemap: Map<BlockPos, BlockPos>) {
        if (sectorConfigs.isEmpty()) return
        val remapped = HashMap<BlockPos, WaterslideSectorConfig>(sectorConfigs.size)
        for ((oldPeer, config) in sectorConfigs) {
            val newPeer = keyRemap[oldPeer]
            if (newPeer != null) {
                remapped[newPeer.immutable()] = config
            } else {
                CreateWaterparked.LOGGER.debug(
                    "Anchor {}: dropping sector config for unmatched peer {}", blockPos, oldPeer
                )
            }
        }
        sectorConfigs.clear()
        sectorConfigs.putAll(remapped)
    }

    private fun remapWateredCurves(keyRemap: Map<BlockPos, BlockPos>) {
        if (wateredCurves.isEmpty()) return
        val remapped = HashMap<BlockPos, Boolean>(wateredCurves.size)
        for ((oldPeer, watered) in wateredCurves) {
            val newPeer = keyRemap[oldPeer]
            if (newPeer != null) {
                remapped[newPeer.immutable()] = watered
            } else {
                CreateWaterparked.LOGGER.debug(
                    "Anchor {}: dropping watered flag for unmatched peer {}", blockPos, oldPeer
                )
            }
        }
        wateredCurves.clear()
        wateredCurves.putAll(remapped)
    }

    private fun remapGhostBlocks(keyRemap: Map<BlockPos, BlockPos>, transform: StructureTransform) {
        if (ghostBlocks.isEmpty()) return
        val remapped = HashMap<BlockPos, MutableList<GhostBlockEntry>>(ghostBlocks.size)
        for ((oldPeer, entries) in ghostBlocks) {
            val newPeer = keyRemap[oldPeer]
            if (newPeer != null) {
                // read() moved both the anchor and each absolute cell by the
                // same offset. Rotate the remaining delta about the new host.
                for (i in entries.indices) {
                    val entry = entries[i]
                    if (!entry.fixedCell) continue
                    val rotated = transform.applyWithoutOffset(entry.cell.subtract(blockPos))
                    entries[i] = entry.copy(cell = blockPos.offset(rotated), state = transform.apply(entry.state))
                }
                remapped[newPeer.immutable()] = entries
            } else {
                CreateWaterparked.LOGGER.debug(
                    "Anchor {}: dropping {} fake block(s) for unmatched peer {}",
                    blockPos, entries.size, oldPeer
                )
            }
        }
        ghostBlocks.clear()
        ghostBlocks.putAll(remapped)
    }

    override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean =
        containedFluidTooltip(tooltip, isPlayerSneaking, waterHandler)

    companion object {
        private const val TANK_AMOUNT = "SlideTankAmountOnly"
        private val peerLists = arrayOf("AnchorPeerCurveTints", "SectorConfigs", "CurveProfiles", "GhostBlocks", "WateredCurves")

        /**
         * Create captures relative Bezier positions but CCS indexes them by absolute Peer.
         * Sable also changes x/y/z before load. Reconstruct the original address from
         * the opposite endpoint, leaving both the captured data and local handles intact.
         * The saved BE still uses absolute keys in whichever space now owns it.
         */
        @JvmStatic
        fun relocatedAnchorTag(tag: CompoundTag, pos: BlockPos): CompoundTag {
            val curves = tag.getList("AnchorPeerCurves", 10)
            var result: CompoundTag? = null
            val remap = HashMap<Long, Long>()
            for (i in curves.indices) {
                val curve = curves.getCompound(i)
                if (!curve.contains("Peer", 4)) continue
                val ends = curve.getCompound("Bezier").getList("Positions", 10)
                if (ends.size != 2) continue
                val a = NbtUtils.readBlockPos(ends.getCompound(0), "Pos").orElse(null) ?: continue
                val b = NbtUtils.readBlockPos(ends.getCompound(1), "Pos").orElse(null) ?: continue
                val delta = when {
                    a == BlockPos.ZERO && b != BlockPos.ZERO -> b
                    b == BlockPos.ZERO && a != BlockPos.ZERO -> a
                    else -> continue
                }
                val oldPeer = curve.getLong("Peer")
                val newPeer = pos.offset(delta).asLong()
                if (newPeer == oldPeer) continue
                val copy = result ?: tag.copy().also { result = it }
                val moved = copy.getList("AnchorPeerCurves", 10).getCompound(i)
                moved.putLong("Peer", newPeer)
                remap[oldPeer] = newPeer
                val oldSelf = BlockPos.of(oldPeer).subtract(delta)
                if ((oldSelf.asLong() < oldPeer) != (pos.asLong() < newPeer) &&
                    curve.contains("HLo", 6) && curve.contains("HHi", 6)) {
                    moved.putDouble("HLo", curve.getDouble("HHi"))
                    moved.putDouble("HHi", curve.getDouble("HLo"))
                }
            }
            val copy = result ?: return tag
            for (key in peerLists) {
                for (entry in copy.getList(key, 10)) {
                    if (entry !is CompoundTag || !entry.contains("Peer", 4)) continue
                    val oldPeer = entry.getLong("Peer")
                    val peer = remap[oldPeer] ?: continue
                    if (key == "GhostBlocks" && entry.getBoolean("FixedCell") && entry.contains("Cell", 4)) {
                        val delta = BlockPos.of(peer).subtract(BlockPos.of(oldPeer))
                        entry.putLong("Cell", BlockPos.of(entry.getLong("Cell")).offset(delta).asLong())
                    }
                    entry.putLong("Peer", peer)
                }
            }
            return copy
        }

        @JvmStatic
        fun registerCapabilities(event: RegisterCapabilitiesEvent) {
            event.registerBlockEntity(
                Capabilities.FluidHandler.BLOCK,
                ModBlockEntities.WATERSLIDE_ANCHOR_BE
            ) { be, _ -> be.waterHandler }
        }

        @JvmStatic
        fun commitSectorConfig(level: ServerLevel, curve: com.simibubi.create.content.trains.track.BezierConnection, config: WaterslideSectorConfig): Boolean {
            val primary = if (curve.isPrimary) curve else curve.secondary()
            val a = primary.bePositions.getFirst()
            val b = primary.bePositions.getSecond()
            if (!level.hasChunkAt(a) || !level.hasChunkAt(b)) return false
            val first = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return false
            val second = level.getBlockEntity(b) as? WaterslideAnchorBlockEntity ?: return false
            if (first.isRemoved || second.isRemoved || b !in first.anchorPeerCurvesView || a !in second.anchorPeerCurvesView) return false
            // Both sides must be visible before either notification can rebuild the tube or its water.
            first.sectorConfigs[b.immutable()] = config
            second.sectorConfigs[a.immutable()] = config
            first.sectorChanged()
            second.sectorChanged()
            return true
        }

        @JvmStatic
        fun commitGhostBlock(
            level: ServerLevel,
            curve: com.simibubi.create.content.trains.track.BezierConnection,
            entry: GhostBlockEntry
        ): Boolean {
            val primary = if (curve.isPrimary) curve else curve.secondary()
            val a = primary.bePositions.getFirst()
            val b = primary.bePositions.getSecond()
            val beA = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return false
            val beB = level.getBlockEntity(b) as? WaterslideAnchorBlockEntity ?: return false
            val okA = beA.addGhostBlock(b, entry)
            val okB = beB.addGhostBlock(a, entry)
            return okA || okB
        }

        @JvmStatic
        fun commitGhostBlockRemoval(
            level: ServerLevel,
            curveA: BlockPos,
            curveB: BlockPos,
            cell: BlockPos
        ): Boolean {
            val beA = level.getBlockEntity(curveA) as? WaterslideAnchorBlockEntity ?: return false
            val beB = level.getBlockEntity(curveB) as? WaterslideAnchorBlockEntity ?: return false
            val okA = beA.removeGhostBlock(curveB, cell)
            val okB = beB.removeGhostBlock(curveA, cell)
            return okA || okB
        }

        private val pendingType = ThreadLocal<BlockEntityType<*>?>()

        @JvmStatic
        fun pendingType(): BlockEntityType<*>? = pendingType.get()

        @JvmStatic
        fun withPendingType(type: BlockEntityType<*>, action: Runnable) {
            pendingType.set(type)
            try {
                action.run()
            } finally {
                pendingType.remove()
            }
        }

        @JvmStatic
        fun tick(level: Level, pos: BlockPos, state: BlockState, be: WaterslideAnchorBlockEntity) {
            CoasterAnchorpointBlockEntity.serverTick(level, pos, state, be)
            if (level is ServerLevel) be.syncTankAmount(level)
        }
    }

}

/** The first change schedules a sample. Later changes share its deadline, including the final drain. */
internal class AnchorAmountSync {
    private var remaining = 0
    fun changed() { if (remaining == 0) remaining = 4 }
    fun reset() { remaining = 0 }
    fun tick(): Boolean = remaining > 0 && --remaining == 0
}
