package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.gametest.framework.GameTestServer
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object ColdRestartGameTests {
    @JvmStatic
    @GameTest(template = "pool_test", timeoutTicks = 1800)
    fun rollerAndRivetRestart(test: GameTestHelper) {
        check(test.level.server is GameTestServer)
        RestartFixture(test).start()
    }
}

private class RestartFixture(private val test: GameTestHelper) {
    private val world = test.level
    private val bodies = checkNotNull(SubLevelContainer.getContainer(world))
    // Sable removes bodies inside a completed test structure. Keep this flat-world fixture
    // outside that area, far from spawn, and straddle a chunk and region boundary.
    private val head = BlockPos(4095, -58, 4090)
    private val blocked = head.south(2)
    private val host = head.offset(6, 0, -5)
    private val peer = host.east(4)
    private val chunks = listOf(ChunkPos(head), ChunkPos(head.east()))
    private val added = mutableListOf<ChunkPos>()
    private val ids = Path.of("cold-restart.ids")
    private val verified = Path.of("cold-restart.verified")

    fun start() = guarded {
        check(!Files.exists(verified)) { "Use a new cold restart test name" }
        check(!test.bounds.inflate(32.0).intersects(AABB(head)))
        for (chunk in chunks) {
            if (world.setChunkForced(chunk.x, chunk.z, true)) added.add(chunk)
            world.getChunk(chunk.x, chunk.z)
        }
        if (Files.exists(ids)) {
            // Vanilla confirms entity-ticking status after the two overlapping 5x5
            // neighborhoods are full. Complete just that footprint on the server thread.
            for (x in chunks.first().x - 2..chunks.last().x + 2) {
                for (z in chunks.first().z - 2..chunks.first().z + 2) world.getChunk(x, z)
            }
            val saved = Files.readAllLines(ids).map(UUID::fromString)
            check(saved.size == 3 && saved.distinct().size == 3)
            awaitChunks(saved)
        } else {
            // Deliberately finish in the placement tick, before any Sable update can supply bounds.
            val placed = listOf(assemble(head), assemble(blocked), placeRivet())
            check(placed.distinct().size == 3)
            Files.write(ids, placed.map { it.toString() }, CREATE_NEW)
            finish()
        }
    }

    private fun guarded(action: () -> Unit) {
        try {
            action()
        } catch (failure: Throwable) {
            release()
            throw failure
        }
    }

    private fun release() {
        for (chunk in added) world.setChunkForced(chunk.x, chunk.z, false)
        added.clear()
    }

    private fun finish() {
        release()
        test.succeed()
    }

    private fun assemble(pos: BlockPos): UUID {
        val roller = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)
        repeat(3) { check(world.setBlockAndUpdate(pos.east(it), roller)) }
        val owner = world.getBlockEntity(pos) as RollerConveyorBlockEntity
        val fee = ItemStack(AllBlocks.SHAFT.get().asItem())
        check(RollerHinge.install(world, pos.east(), roller, test.makeMockPlayer(GameType.SURVIVAL), fee, Direction.NORTH))
        val upper = if (pos == head) ItemStack(Items.DIAMOND, 5) else ItemStack(Items.IRON_INGOT, 3)
        checkNotNull(owner.inventory).addItem(TransportedItemStack(upper).apply {
            beltPosition = .375f
            prevBeltPosition = beltPosition
        })
        RollerHingeTilt.tryAssemble(world, owner)
        val shaft = world.getBlockEntity(pos.east()) as RollerWorldShaftBlockEntity
        val id = checkNotNull(shaft.runId)
        val deck = controller(id)
        val lower = if (pos == head) Items.EMERALD else Items.GOLD_INGOT
        checkNotNull(deck.inventory).addItem(TransportedItemStack(ItemStack(lower, 2)).apply {
            beltPosition = 1.375f
            prevBeltPosition = beltPosition
            (this as RollerMomentumAccess).`waterparked$setDeckLane`(1)
        })
        deck.notifyUpdate()
        if (pos == blocked) {
            repeat(3) { world.setBlockAndUpdate(pos.east(it).above(), Blocks.STONE.defaultBlockState()) }
            for (i in listOf(0, 2, 1)) world.setBlockAndUpdate(pos.east(i), Blocks.STONE.defaultBlockState())
            check(body(id).userDataTag!!.getCompound("waterparked_hinge").getBoolean("ReturnPending"))
        }
        return id
    }

    private fun placeRivet(): UUID {
        val start = Vec3.atCenterOf(host).add(0.0, 1.5, 0.0)
        val end = Vec3.atCenterOf(peer).add(0.0, 1.5, 0.0)
        val up = Vec3(0.0, 1.0, 0.0)
        val axis = Vec3(1.0, 0.0, 0.0)
        val curve = BezierConnection(Couple.create(host, peer), Couple.create(start, end),
            Couple.create(axis, axis.reverse()), Couple.create(up, up), true, false, WaterslideTrackMaterials.WATERSLIDE)
        for (pos in listOf(host, peer)) {
            world.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState())
            world.setBlockAndUpdate(pos, ModBlocks.WATERSLIDE_ANCHOR.defaultBlockState())
        }
        fun connect(pos: BlockPos, other: BlockPos, edge: BezierConnection) {
            val anchor = checkNotNull(world.getBlockEntity(pos))
            val access = AnchorPeerCurveDataAccess::class.java.cast(anchor)
            access.`waterparked$anchorPeerCurves`()[other] = edge
            anchor.setChanged()
        }
        connect(host, peer, curve)
        connect(peer, host, curve.secondary())
        return checkNotNull(WaterslideRivetSpawner.tryPlaceOnWall(
            world, curve, .5f, 45f, 90, FakePlayerFactory.getMinecraft(world)
        )).uniqueId
    }

    // Fast GameTest ticks can outrun chunk promotion. Wait for Sable to see each saved
    // ID, including waiting records, then require all three to become live within 35 ticks.
    private fun awaitChunks(saved: List<UUID>) {
        val waiting = saved.filter {
            bodies.getSubLevel(it) == null && bodies.holdingChunkMap.getHoldingSubLevel(it) == null
        }
        if (waiting.isEmpty()) {
            test.runAfterDelay(35) { guarded { verify(saved) } }
        } else {
            check(test.tick < 1600) { "Sable did not find saved IDs $waiting in $chunks" }
            test.runAfterDelay(4) { guarded { awaitChunks(saved) } }
        }
    }

    private fun body(id: UUID) = bodies.getSubLevel(id) as? ServerSubLevel
        ?: error("Sable body $id unavailable in the loaded test area")

    private fun controller(id: UUID) =
        world.getBlockEntity(body(id).plot.centerBlock.west()) as RollerConveyorBlockEntity

    private fun verifyCargo(deck: RollerConveyorBlockEntity, pending: Boolean) {
        val inv = checkNotNull(deck.inventory)
        inv.write(world.registryAccess())
        check(inv.transportedItems.size == 2)
        val upper = inv.transportedItems.single { inv.faceOf(it) == RollerDeckFace.UPPER }
        val lower = inv.transportedItems.single { inv.faceOf(it) == RollerDeckFace.LOWER }
        check(upper.stack.`is`(if (pending) Items.IRON_INGOT else Items.DIAMOND))
        check(upper.stack.count == (if (pending) 3 else 5) && upper.beltPosition == .375f)
        check(lower.stack.`is`(if (pending) Items.GOLD_INGOT else Items.EMERALD))
        check(lower.stack.count == 2 && lower.beltPosition == 1.375f)
    }

    private fun drops() = world.getEntitiesOfClass(ItemEntity::class.java, AABB(blocked).inflate(5.0)).map { it.item }

    private fun verify(saved: List<UUID>) {
        for (x in -1..0) for (z in -1..0) {
            check(!PhysicsChunkTicketManager.isChunkLoadedEnough(world, x, z)) { "Origin chunk $x,$z is active" }
        }
        val (live, pending, rivet) = saved
        check((world.getBlockEntity(head.east()) as RollerWorldShaftBlockEntity).runId == live)
        verifyCargo(controller(live), false)
        verifyCargo(controller(pending), true)
        check(body(pending).userDataTag!!.getCompound("waterparked_hinge").getBoolean("ReturnPending"))
        check(drops().isEmpty())
        val sub = body(rivet)
        val be = sub.plot.embeddedLevelAccessor.getBlockEntity(BlockPos.ZERO) as WaterslideRivetBlockEntity
        check(be.hostPos() == host && be.curvePeer == peer && be.curveT == .5f)
        check(be.wallAngle == 45f && be.yRotationDegrees() == 90)
        check(peer in (world.getBlockEntity(host) as WaterslideAnchorBlockEntity).anchorPeerCurvesView)
        check(WaterslideRivetSpawner.hold(world, sub))
        bodies.removeSubLevel(sub, SubLevelRemovalReason.REMOVED)
        WaterslideRivetSpawner.rivetSubIds.remove(rivet)
        check(world.setBlockAndUpdate(blocked.above(), Blocks.AIR.defaultBlockState()))
        test.runAfterDelay(25) {
            guarded {
                val items = drops()
                check(items.sumOf { it.count } == 8)
                check(items.filter { it.`is`(ModBlocks.ROLLER_CONVEYOR.asItem()) }.sumOf { it.count } == 3)
                check(items.single { it.`is`(Items.IRON_INGOT) }.count == 3)
                check(items.single { it.`is`(Items.GOLD_INGOT) }.count == 2)
                world.setBlockAndUpdate(head.east(), Blocks.AIR.defaultBlockState())
                check(listOf(live, pending, rivet).all { bodies.getSubLevel(it) == null })
                val restored = world.getBlockEntity(head) as RollerConveyorBlockEntity
                check(restored.isController && restored.deckLength == 3 && !restored.hingeAssembled())
                verifyCargo(restored, false)
                check(drops().sumOf { it.count } == 8)
                Files.createFile(verified)
                finish()
            }
        }
    }
}
