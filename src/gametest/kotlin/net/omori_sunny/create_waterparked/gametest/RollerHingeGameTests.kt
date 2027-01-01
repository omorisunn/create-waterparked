package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.content.equipment.wrench.IWrenchable
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.NbtUtils
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*
import org.joml.Quaterniond
import java.util.UUID
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerHingeGameTests {
    private val head = BlockPos(1, 2, 2)
    private val roller get() = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
        .setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.EAST)

    private fun load(offset: Float, stack: ItemStack) = TransportedItemStack(stack).apply {
        beltPosition = offset
        prevBeltPosition = offset
    }

    private fun assemble(test: GameTestHelper, pivotIndex: Int): ServerSubLevel {
        val level = test.level
        repeat(3) { test.setBlock(head.east(it), roller) }
        val source = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val pivot = head.east(pivotIndex)
        val id = test.absolutePos(pivot)
        val fee = ItemStack(AllBlocks.SHAFT.get().asItem())
        check(RollerHinge.install(level, id, roller, test.makeMockPlayer(GameType.SURVIVAL), fee, Direction.NORTH))
        source.inventory!!.addItem(load(.375f, ItemStack(Items.IRON_INGOT, 3)))
        RollerHingeTilt.tryAssemble(level, source)
        val shaft = test.getBlockEntity(pivot) as? RollerWorldShaftBlockEntity ?: error("Failed to assemble at $pivot")
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        val sub = container.getSubLevel(checkNotNull(shaft.runId)) as ServerSubLevel
        val controller = sub.plot.centerBlock.west(pivotIndex)
        val plotDeck = level.getBlockEntity(controller) as RollerConveyorBlockEntity
        val inventory = checkNotNull(plotDeck.inventory)
        check(inventory.transportedItems.single().stack.count == 3) { "Assembly failed to preserve cargo" }
        inventory.addItem(load(1.375f, ItemStack(Items.GOLD_INGOT, 2)).apply {
            (this as RollerMomentumAccess).`waterparked$setDeckLane`(1)
        })
        val removed = load(2.125f, ItemStack(Items.COAL))
        inventory.transportedItems.add(removed)
        inventory.removeItem(removed)
        check(drops(test).isEmpty()) { "Assembling ejected cargo" }
        return sub
    }

    private fun drops(test: GameTestHelper) = test.level.getEntitiesOfClass(ItemEntity::class.java, test.bounds)
        .map { it.item }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerCopiedShaft(test: GameTestHelper) {
        val level = test.level
        val sub = assemble(test, 1)
        val deck = level.getBlockEntity(sub.plot.centerBlock.west()) as RollerConveyorBlockEntity
        val shaft = test.getBlockEntity(head.east()) as RollerWorldShaftBlockEntity
        val stray = head.south(2)
        test.setBlock(stray, shaft.blockState)
        val copy = test.getBlockEntity(stray) as RollerWorldShaftBlockEntity
        val registry = level.registryAccess()
        copy.loadWithComponents(shaft.saveWithFullMetadata(registry), registry)
        check(copy.runId == sub.uniqueId && copy.blockPos != shaft.blockPos)
        check(!RollerHingeTilt.toggleLockAtShaft(level, copy.blockPos) && deck.hingeLocked)
        copy.setSpeed(40f)
        copy.`sable$tick`(sub)
        check(deck.hingeAngle == 0f && deck.getTheoreticalSpeed() == 0f)
        val record = checkNotNull(sub.userDataTag).getCompound("waterparked_hinge")
        record.put("WorldPivot", NbtUtils.writeBlockPos(copy.blockPos))
        check(!RollerHingeTilt.toggleLockAtShaft(level, copy.blockPos) && deck.hingeLocked)
        test.setBlock(stray, Blocks.AIR)
        check(!sub.isRemoved && shaft.runId == sub.uniqueId)
        record.put("WorldPivot", NbtUtils.writeBlockPos(shaft.blockPos))

        check(RollerHingeTilt.toggleLockAtShaft(level, shaft.blockPos) && !deck.hingeLocked)
        shaft.`sable$tick`(sub)
        val latch = RollerHingeTilt.latchOf(sub)
        check(!latch.first && !shaft.runLocked)
        val other = checkNotNull(level.server.getLevel(net.minecraft.world.level.Level.NETHER))
        check(!RollerHingeTilt.dismantleRun(other, shaft.blockPos, sub.uniqueId))
        check(RollerHingeTilt.latchOf(sub) == latch)
        check(RollerHingeTilt.toggleLockAtShaft(level, shaft.blockPos) && deck.hingeLocked)
        RollerHingeTilt.driveFromShaft(level, sub, 40f, shaft)
        check(shaft.runLocked && abs(deck.hingeAngle - 12f) < .001f)
        test.setBlock(head.east(), Blocks.AIR)
        check(sub.isRemoved)
        checkRestored(test, moved = true)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerShaftAtController(test: GameTestHelper) {
        val sub = assemble(test, 0)
        val shaft = test.getBlockEntity(head) as RollerWorldShaftBlockEntity
        val level = test.level
        val spare = sub.plot.centerBlock.south(2)
        check(level.setBlockAndUpdate(spare, roller))
        val offer = ItemStack(AllBlocks.SHAFT.get().asItem())
        check(!RollerHinge.install(level, spare, roller, test.makeMockPlayer(GameType.SURVIVAL), offer, Direction.NORTH))
        check(offer.count == 1 && level.getBlockState(spare).getValue(RollerConveyorBlock.HINGE) == RollerHinge.Side.NONE)
        level.setBlockAndUpdate(spare, Blocks.AIR.defaultBlockState())
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        val record = checkNotNull(sub.userDataTag).getCompound("waterparked_hinge")
        val far = shaft.blockPos.east(4096)
        check(!container.inBounds(ChunkPos(far)) && !level.isLoaded(far))
        record.put("WorldPivot", NbtUtils.writeBlockPos(far))
        check(RollerHingeTilt.checkLegacyRun(level, sub) == Adoption.RETRY && !level.isLoaded(far))
        val stray = head.south()
        test.setBlock(stray, ModBlocks.ROLLER_HINGE_SHAFT.defaultBlockState())
        val unrelated = test.getBlockEntity(stray) as RollerWorldShaftBlockEntity
        record.put("WorldPivot", NbtUtils.writeBlockPos(unrelated.blockPos))
        check(RollerHingeTilt.checkLegacyRun(level, sub) == Adoption.SKIP && unrelated.runId == null)
        record.put("WorldPivot", NbtUtils.writeBlockPos(shaft.blockPos))
        test.setBlock(stray, Blocks.AIR)
        check(RollerHingeTilt.checkLegacyRun(level, sub) == Adoption.SKIP)
        shaft.runId = null
        check(RollerHingeTilt.checkLegacyRun(level, sub) == Adoption.ADOPTED)
        check(shaft.runId == sub.uniqueId)
        test.setBlock(head, Blocks.AIR)
        check(sub.isRemoved)
        checkRestored(test)
        RollerHingeTilt.forgetRun(sub.uniqueId)
        check(!RollerHingeTilt.dismantleRun(level, shaft.blockPos))
        test.succeed()
    }

    private fun checkRestored(test: GameTestHelper, moved: Boolean = false, looseShaft: Boolean = false) {
        val restored = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val inventory = checkNotNull(restored.inventory)
        inventory.write(test.level.registryAccess())
        check(restored.deckLength == 3 && !restored.hingeAssembled() && restored.hingeSide == RollerHinge.Side.NONE)
        check(inventory.transportedItems.size == 2)
        val upper = inventory.transportedItems.single { inventory.faceOf(it) == RollerDeckFace.UPPER }
        check(upper.stack.count == 3 && upper.stack.`is`(Items.IRON_INGOT) && (moved || upper.beltPosition == .375f))
        check(inventory.transportedItems.any { it.stack.count == 2 && it.stack.`is`(Items.GOLD_INGOT) && inventory.faceOf(it) == RollerDeckFace.LOWER })
        val loose = drops(test)
        if (looseShaft) {
            check(loose.size == 1 && loose.single().`is`(AllBlocks.SHAFT.get().asItem()) && loose.single().count == 1)
        } else check(loose.isEmpty()) { "The old shaft destroyed the restored controller" }
    }

    private fun wrenchPlayer(test: GameTestHelper, mode: GameType = GameType.SURVIVAL) = test.makeMockPlayer(mode).apply {
        isShiftKeyDown = true
        setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack())
        setPos(Vec3.atCenterOf(test.absolutePos(head.east())))
    }

    private fun fullWrenchPlayer(test: GameTestHelper) = wrenchPlayer(test).apply {
        for (slot in 1 until inventory.items.size) inventory.setItem(slot, ItemStack(Items.STONE, 64))
        check(inventory.freeSlot == -1)
    }

    private fun wrenchShaft(test: GameTestHelper, player: Player) {
        val pos = test.absolutePos(head.east())
        val state = test.level.getBlockState(pos)
        val hit = BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)
        val context = UseOnContext(player, InteractionHand.MAIN_HAND, hit)
        check((state.block as IWrenchable).onSneakWrenched(state, context).consumesAction())
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPaidWrench(test: GameTestHelper) {
        val level = test.level
        val sub = assemble(test, 1)
        val player = wrenchPlayer(test)
        val item = AllBlocks.SHAFT.get().asItem()
        val shaft = test.getBlockEntity(head.east()) as RollerWorldShaftBlockEntity
        val pos = shaft.blockPos
        val record = checkNotNull(sub.userDataTag).getCompound("waterparked_hinge")
        fun preview() = Block.getDrops(shaft.blockState, level, pos, shaft, player, player.mainHandItem)
        record.putBoolean("ReturnPending", true)
        check(preview().isEmpty())
        record.remove("ReturnPending")
        record.remove("WorldShaftInstalled")
        check(preview().isEmpty())
        record.putBoolean("WorldShaftInstalled", true)
        record.putString("UUID", "unrelated")
        check(preview().isEmpty())
        record.putString("UUID", sub.uniqueId.toString())
        record.put("WorldPivot", NbtUtils.writeBlockPos(pos.north()))
        check(preview().isEmpty())
        record.put("WorldPivot", NbtUtils.writeBlockPos(pos))
        record.put("Controller", NbtUtils.writeBlockPos(sub.plot.centerBlock))
        check(preview().isEmpty())
        record.put("Controller", NbtUtils.writeBlockPos(sub.plot.centerBlock.west()))
        check(preview().single().`is`(item) && player.inventory.countItem(item) == 0)
        wrenchShaft(test, player)
        check(sub.isRemoved && player.inventory.countItem(item) == 1 && preview().isEmpty())
        checkRestored(test)

        val fee = player.inventory.items.single { it.`is`(item) }
        val source = test.getBlockEntity(head) as RollerConveyorBlockEntity
        check(RollerHinge.install(level, pos, level.getBlockState(pos), player, fee, Direction.NORTH))
        check(fee.isEmpty && player.inventory.countItem(item) == 0)
        RollerHingeTilt.tryAssemble(level, source)
        wrenchShaft(test, player)
        check(player.inventory.countItem(item) == 1)
        checkRestored(test)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "roller_reload")
    fun rollerFullWrenchAfterReload(test: GameTestHelper) {
        val level = test.level
        val sub = assemble(test, 1)
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        val saved = SubLevelSerializer.toData(sub, emptyList())
        container.removeSubLevel(sub, SubLevelRemovalReason.UNLOADED)
        test.runAfterDelay(2) {
            val loaded = checkNotNull(SubLevelSerializer.fullyLoad(level, saved))
            val player = fullWrenchPlayer(test)
            wrenchShaft(test, player)
            check(loaded.isRemoved && player.inventory.countItem(AllBlocks.SHAFT.get().asItem()) == 0)
            checkRestored(test, looseShaft = true)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerFreeWrench(test: GameTestHelper) {
        val level = test.level
        val pivot = head.east()
        val pos = test.absolutePos(pivot)
        val player = wrenchPlayer(test)
        val creative = wrenchPlayer(test, GameType.CREATIVE)
        val cost = ItemStack(AllBlocks.SHAFT.get().asItem())
        repeat(3) { test.setBlock(head.east(it), roller) }
        fun install() = RollerHinge.install(level, pos, roller, creative, cost, Direction.NORTH)
        check(install() && cost.count == 1)
        check(RollerHinge.uninstall(level, pos, player) && player.inventory.countItem(cost.item) == 0)
        check(install() && cost.count == 1)
        RollerHingeTilt.tryAssemble(level, test.getBlockEntity(head) as RollerConveyorBlockEntity)
        wrenchShaft(test, player)
        check(player.inventory.countItem(cost.item) == 0 && drops(test).isEmpty())

        val paid = cost.copy()
        check(RollerHinge.install(level, pos, level.getBlockState(pos), player, paid, Direction.NORTH))
        check(paid.isEmpty)
        RollerHingeTilt.tryAssemble(level, test.getBlockEntity(head) as RollerConveyorBlockEntity)
        wrenchShaft(test, creative)
        check(creative.inventory.countItem(cost.item) == 0 && drops(test).isEmpty())

        val drive = AllBlocks.SHAFT.get()
        test.setBlock(pivot.north(), drive.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z))
        val controller = test.getBlockEntity(head) as RollerConveyorBlockEntity
        if (controller.hingeSide == RollerHinge.Side.NONE) check(RollerHinge.adoptShaft(level, pos, level.getBlockState(pos)))
        check(!controller.hingeOwned)
        RollerHingeTilt.tryAssemble(level, controller)
        wrenchShaft(test, player)
        check(test.getBlockState(pivot.north()).`is`(drive) && test.getBlockState(pivot).`is`(roller.block))
        check(player.inventory.countItem(cost.item) == 0 && drops(test).isEmpty())
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerAwaitingShaft(test: GameTestHelper) {
        val sub = assemble(test, 1)
        val pivot = head.east()
        val shaft = test.getBlockEntity(pivot) as RollerWorldShaftBlockEntity
        val height = sub.logicalPose().position().y()
        // Simulate the delay between plot physics starting and the world shaft becoming
        // tickable. A non-null placeholder prevents migration from reconnecting it early.
        val deferred = UUID(0L, 0L)
        shaft.runId = deferred
        test.runAfterDelay(15) {
            val before = abs(sub.logicalPose().position().y() - height)
            check(shaft.runId == deferred)
            shaft.runId = sub.uniqueId
            test.runAfterDelay(5) {
                val after = abs(sub.logicalPose().position().y() - height)
                test.setBlock(pivot, Blocks.AIR)
                check(sub.isRemoved)
                checkRestored(test)
                check(before < .1 && after < .1) { "Vertical drift before and after first drive: $before, $after" }
                test.succeed()
            }
        }
    }

    private fun checkDisplaced(test: GameTestHelper, sub: ServerSubLevel, displaced: Int = 1, looseShaft: Boolean = false) {
        check(sub.isRemoved)
        val items = drops(test)
        val shafts = if (looseShaft) 1 else 0
        check(items.sumOf { it.count } == displaced + 5 + shafts &&
            items.filter { it.`is`(AllBlocks.SHAFT.get().asItem()) }.sumOf { it.count } == shafts &&
            items.filter { it.`is`(ModBlocks.ROLLER_CONVEYOR.asItem()) }.sumOf { it.count } == displaced &&
            items.single { it.`is`(Items.IRON_INGOT) }.count == 3 &&
            items.single { it.`is`(Items.GOLD_INGOT) }.count == 2) { "Lost or duplicated cargo at a gap: $items" }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerWrenchBlockedEnds(test: GameTestHelper) {
        val sub = assemble(test, 1)
        val player = fullWrenchPlayer(test)
        val ends = listOf(head, head.east(2))
        for (pos in ends) test.setBlock(pos, Blocks.STONE)
        wrenchShaft(test, player)
        check(player.inventory.countItem(AllBlocks.SHAFT.get().asItem()) == 0)
        checkDisplaced(test, sub, displaced = 2, looseShaft = true)
        for (pos in ends) check(test.getBlockState(pos).`is`(Blocks.STONE))
        val centre = test.getBlockEntity(head.east()) as RollerConveyorBlockEntity
        check(centre.isController && centre.deckLength == 1)
        val inventory = checkNotNull(centre.inventory)
        inventory.write(test.level.registryAccess())
        check(inventory.transportedItems.isEmpty()) { "Ejected cargo remained in the middle roller" }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerWrenchWaterSources(test: GameTestHelper) {
        val sub = assemble(test, 1)
        val player = wrenchPlayer(test)
        val ends = listOf(head, head.east(2))
        for (pos in ends) test.setBlock(pos, Blocks.WATER)
        wrenchShaft(test, player)
        check(sub.isRemoved && player.inventory.countItem(AllBlocks.SHAFT.get().asItem()) == 1)
        for (pos in ends) check(test.getBlockState(pos).getValue(BlockStateProperties.WATERLOGGED))
        checkRestored(test)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerBlockedHead(test: GameTestHelper) {
        val sub = assemble(test, 2)
        test.setBlock(head, Blocks.STONE)
        test.setBlock(head.east(), Blocks.WATER)
        test.setBlock(head.east(2), Blocks.AIR)
        checkDisplaced(test, sub)
        check(test.getBlockState(head).`is`(Blocks.STONE))
        check(test.getBlockState(head.east()).getValue(BlockStateProperties.WATERLOGGED))
        check((test.getBlockEntity(head.east()) as RollerConveyorBlockEntity).deckLength == 2)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerOccupiedController(test: GameTestHelper) {
        val sub = assemble(test, 1)
        test.setBlock(head, roller.setValue(RollerConveyorBlock.HORIZONTAL_FACING, Direction.NORTH))
        val old = test.getBlockEntity(head) as RollerConveyorBlockEntity
        val cargo = checkNotNull(old.inventory)
        cargo.addItem(load(.5f, ItemStack(Items.DIAMOND, 4)))
        test.setBlock(head.east(), Blocks.AIR)
        check(test.getBlockEntity<RollerConveyorBlockEntity>(head) === old && old.deckFacing == Direction.NORTH && old.deckLength == 1)
        cargo.write(test.level.registryAccess())
        val untouched = cargo.transportedItems.single().stack
        check(untouched.`is`(Items.DIAMOND) && untouched.count == 4)
        checkDisplaced(test, sub)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerBlockedInterior(test: GameTestHelper) {
        val sub = assemble(test, 2)
        test.setBlock(head.east(), Blocks.STONE)
        test.setBlock(head.east(2), Blocks.AIR)
        checkDisplaced(test, sub)
        check(test.getBlockState(head.east()).`is`(Blocks.STONE))
        for (pos in listOf(head, head.east(2))) {
            val deck = test.getBlockEntity(pos) as RollerConveyorBlockEntity
            check(deck.isController && deck.deckLength == 1)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerNoReturnSpace(test: GameTestHelper) {
        val sub = assemble(test, 1)
        repeat(3) { test.setBlock(head.east(it).above(), Blocks.STONE) }
        for (x in listOf(0, 2, 1)) test.setBlock(head.east(x), Blocks.STONE)
        check(!sub.isRemoved && drops(test).isEmpty())
        val waiting = checkNotNull(sub.userDataTag).getCompound("waterparked_hinge")
        check(waiting.getBoolean("ReturnPending"))
        check(RollerHingeTilt.checkLegacyRun(test.level, sub) == Adoption.RETRY)
        check(!sub.isRemoved && drops(test).isEmpty())
        // Leave the footprint occupied, but open a safe drop cell above it. No shaft remains to tick.
        test.setBlock(head.east().above(), Blocks.AIR)
        test.runAfterDelay(23) {
            checkDisplaced(test, sub, displaced = 3)
            check(test.getBlockState(head.east()).`is`(Blocks.STONE))
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "roller_reload")
    fun rollerReloadRising(test: GameTestHelper) = resumeAngle(test, 40f)

    @JvmStatic
    @GameTest(template = "pool_test", batch = "roller_reload")
    fun rollerReloadFalling(test: GameTestHelper) = resumeAngle(test, -40f)

    private fun resumeAngle(test: GameTestHelper, rpm: Float) {
        val level = test.level
        val sub = assemble(test, 0)
        val shaft = test.getBlockEntity(head) as RollerWorldShaftBlockEntity
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        val flatY = sub.logicalPose().position().y()
        RollerHingeTilt.driveFromShaft(level, sub, rpm)
        test.runAfterDelay(2) {
            val savedY = sub.logicalPose().position().y()
            val rotation = Quaterniond(sub.logicalPose().orientation())
            val saved = SubLevelSerializer.toData(sub, emptyList())
            container.removeSubLevel(sub, SubLevelRemovalReason.UNLOADED)
            val deferred = UUID(0L, 0L)
            shaft.runId = deferred
            test.runAfterDelay(2) {
                val loaded = checkNotNull(SubLevelSerializer.fullyLoad(level, saved))
                val deck = level.getBlockEntity(loaded.plot.centerBlock) as RollerConveyorBlockEntity
                test.runAfterDelay(15) {
                    check(shaft.runId == deferred)
                    check(abs(deck.hingeAngle - rpm * .3f) < .001f)
                    check(abs(loaded.logicalPose().position().y() - savedY) < .01)
                    check(abs(loaded.logicalPose().orientation().dot(rotation)) > .9999)
                    shaft.runId = loaded.uniqueId
                    RollerHingeTilt.driveFromShaft(level, loaded, -rpm)
                    test.runAfterDelay(3) {
                        check(abs(deck.hingeAngle) < .001f && abs(loaded.logicalPose().orientation().w()) > .9999)
                        check(abs(loaded.logicalPose().position().y() - flatY) < .01)
                        test.setBlock(head, Blocks.AIR)
                        check(loaded.isRemoved)
                        checkRestored(test, moved = true)
                        test.succeed()
                    }
                }
            }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "roller_reload")
    fun rollerUnloadAndReload(test: GameTestHelper) = reload(test, false)

    @JvmStatic
    @GameTest(template = "pool_test", batch = "roller_reload")
    fun rollerShaftLostWhileUnloaded(test: GameTestHelper) = reload(test, true)

    @JvmStatic
    @GameTest(template = "pool_test", batch = "roller_reload")
    fun rollerRepairHingeRecord(test: GameTestHelper) {
        val level = test.level
        val sub = assemble(test, 1)
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        val saved = SubLevelSerializer.toData(sub, emptyList())
        container.removeSubLevel(sub, SubLevelRemovalReason.UNLOADED)
        test.runAfterDelay(2) {
            val loaded = checkNotNull(SubLevelSerializer.fullyLoad(level, saved))
            val plot = level.getBlockEntity(loaded.plot.centerBlock.west()) as RollerConveyorBlockEntity
            val registry = level.registryAccess()
            val data = plot.saveWithFullMetadata(registry)
            val damaged = listOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)
            for (facing in Direction.values()) {
                val copy = ModBlocks.ROLLER_CONVEYOR.newBlockEntity(plot.blockPos, plot.blockState) as RollerConveyorBlockEntity
                copy.setLevel(level)
                copy.loadWithComponents(data.copy().apply {
                    putString("HingeFacing", facing.name)
                    putFloat("HingeAngle", damaged[facing.ordinal % damaged.size])
                    putFloat("HingeSwing", damaged[facing.ordinal % damaged.size])
                }, registry)
                check(copy.hingeFacing == facing.takeIf { it.axis.isHorizontal })
                check(copy.hingeAngle == 0f && copy.swingSpeed == 0f)
            }
            // The shaft reads a separate record. Invalid directions should be rebuilt from
            // the plot. A good controller angle must survive a damaged record and a reversal.
            fun record() = checkNotNull(loaded.userDataTag).getCompound("waterparked_hinge")
            for (name in listOf("up", "DOWN", "unknown")) {
                record().putString("Facing", name)
                RollerHingeTilt.driveFromShaft(level, loaded, 0f)
                check(record().getString("Facing") == plot.deckFacing.serializedName)
            }
            record().putString("Facing", "EaSt")
            RollerHingeTilt.driveFromShaft(level, loaded, 40f)
            check(abs(plot.hingeAngle - 12f) < .001f && record().getString("Facing") == "EaSt")
            // Missing or wrongly typed fields also read as zero through CompoundTag.getFloat.
            // A real zero must remain distinguishable from a damaged tag.
            for (value in damaged + listOf(null, "invalid")) {
                when (value) {
                    null -> record().remove("Angle")
                    is Float -> record().putFloat("Angle", value)
                    else -> record().putString("Angle", "invalid")
                }
                RollerHingeTilt.driveFromShaft(level, loaded, 0f)
                check(abs(plot.hingeAngle - 12f) < .001f && record().getFloat("Angle") == plot.hingeAngle)
                check(loaded.logicalPose().orientation().isFinite && loaded.logicalPose().position().isFinite)
            }
            RollerHingeTilt.driveFromShaft(level, loaded, -40f)
            check(abs(plot.hingeAngle) < .001f && abs(loaded.logicalPose().orientation().w()) > .9999)
            test.setBlock(head.east(), Blocks.AIR)
            check(loaded.isRemoved)
            checkRestored(test, moved = true)
            test.succeed()
        }
    }

    private fun reload(test: GameTestHelper, breakShaft: Boolean) {
        val level = test.level
        val sub = assemble(test, 1)
        val container = checkNotNull(SubLevelContainer.getContainer(level))
        val height = sub.logicalPose().position().y()
        val saved = SubLevelSerializer.toData(sub, emptyList())
        // fullyLoad accepts data directly and bypasses Sable's chunk checks on the saved bounds.
        val start = test.absolutePos(head)
        val bounds = saved.bounds()
        check(start.x + .5 in bounds.minX()..bounds.maxX() && start.x + 2.5 in bounds.minX()..bounds.maxX() &&
            start.y + .5 in bounds.minY()..bounds.maxY() && start.z + .5 in bounds.minZ()..bounds.maxZ()
        ) { "Saved bounds $bounds missed the newly assembled deck at $start" }
        val pivot = head.east()
        container.removeSubLevel(sub, SubLevelRemovalReason.UNLOADED)
        check(container.getSubLevel(sub.uniqueId) == null)
        if (breakShaft) test.setBlock(pivot, Blocks.AIR)
        test.runAfterDelay(2) {
            val loaded = checkNotNull(SubLevelSerializer.fullyLoad(level, saved))
            check(loaded !== sub && loaded.uniqueId == sub.uniqueId)
            val plot = level.getBlockEntity(loaded.plot.centerBlock.west()) as RollerConveyorBlockEntity
            // A vertical facing in a malformed controller copy must not throw before
            // the real controller and shaft have resumed their own run.
            val registry = level.registryAccess()
            val data = plot.saveWithFullMetadata(registry)
            for (vertical in listOf(Direction.UP, Direction.DOWN)) {
                val copy = ModBlocks.ROLLER_CONVEYOR.newBlockEntity(plot.blockPos, plot.blockState) as RollerConveyorBlockEntity
                copy.setLevel(level)
                copy.loadWithComponents(data.copy().apply { putString("HingeFacing", vertical.serializedName) }, registry)
                check(copy.hingeSub == plot.hingeSub && copy.hingeSide != RollerHinge.Side.NONE)
                RollerHingeTilt.pinRun(loaded, copy)
            }
            val stored = checkNotNull(plot.inventory)
            stored.write(level.registryAccess())
            check(stored.transportedItems.size == 2) { "Plot cargo missing after deserialization" }
            val record = checkNotNull(loaded.userDataTag).getCompound("waterparked_hinge")
            check(record.getBoolean("WorldShaftInstalled"))
            if (breakShaft) {
                // Neither an old plot without a world shaft nor another run can authorize a return.
                record.remove("WorldShaftInstalled")
                check(RollerHingeTilt.checkLegacyRun(level, loaded) == Adoption.SKIP && !loaded.isRemoved)
                record.putBoolean("WorldShaftInstalled", true)
                record.putString("UUID", "different")
                check(RollerHingeTilt.checkLegacyRun(level, loaded) == Adoption.SKIP && !loaded.isRemoved)
                record.putString("UUID", loaded.uniqueId.toString())
                record.put("Controller", NbtUtils.writeBlockPos(plot.blockPos.above(512)))
                check(RollerHingeTilt.checkLegacyRun(level, loaded) == Adoption.SKIP && !loaded.isRemoved)
                record.put("Controller", NbtUtils.writeBlockPos(plot.blockPos))
            } else {
                val shaft = test.getBlockEntity(pivot) as RollerWorldShaftBlockEntity
                val foreign = java.util.UUID(1L, 2L)
                shaft.runId = foreign
                check(RollerHingeTilt.checkLegacyRun(level, loaded) == Adoption.SKIP && shaft.runId == foreign)
                shaft.runId = loaded.uniqueId
            }
            test.runAfterDelay(23) {
                if (!breakShaft) {
                    check(!loaded.isRemoved && (test.getBlockEntity(pivot) as RollerWorldShaftBlockEntity).runId == loaded.uniqueId)
                    check(abs(loaded.logicalPose().position().y() - height) < .01) { "A reload shifted the locked deck" }
                    test.setBlock(pivot, Blocks.AIR)
                }
                check(loaded.isRemoved) { "A shaft lost during unload left its plot stranded" }
                val restored = test.getBlockEntity(head) as RollerConveyorBlockEntity
                val cargo = checkNotNull(restored.inventory)
                cargo.write(level.registryAccess())
                check(cargo.transportedItems.size == 2)
                check(cargo.transportedItems.any { it.stack.`is`(Items.IRON_INGOT) && it.stack.count == 3 })
                check(cargo.transportedItems.any { it.stack.`is`(Items.GOLD_INGOT) && it.stack.count == 2 &&
                    cargo.faceOf(it) == RollerDeckFace.LOWER })
                check(drops(test).isEmpty())
                test.succeed()
            }
        }
    }
}
