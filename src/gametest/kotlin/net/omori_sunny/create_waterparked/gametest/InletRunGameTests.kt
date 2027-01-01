package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import com.simibubi.create.AllBlocks
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.minecraft.commands.arguments.EntityAnchorArgument
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.Connection
import net.minecraft.network.protocol.PacketFlow
import net.minecraft.server.level.ClientInformation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.CommonListenerCookie
import net.minecraft.server.network.ServerGamePacketListenerImpl
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.ComparatorBlockEntity
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.current.BrassCurrentJetBlockEntity
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlockEntity
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.river.BrassRiverSprintTargetBlock.Companion.PHASE
import net.omori_sunny.create_waterparked.content.river.SprintPhase
import java.util.UUID
import kotlin.math.abs

/** Exercise the shipped schematic with its own deck, wall button, shaft line and launch inventory. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object InletRunGameTests {
    // Schematic layer zero is one block above the technical GameTest origin.
    private fun layer(x: Int, y: Int, z: Int) = BlockPos(x, y + 1, z)

    @JvmStatic
    @GameTest(template = "inlet_run", batch = "river_print")
    fun cannonBillAndWallSupports(test: GameTestHelper) {
        val world = test.level
        test.runAfterDelay(8) {
            var count = 0
            var water = 0
            var shafts = 0
            for (cell in BlockPos.betweenClosed(layer(0, 0, 0), layer(20, 7, 13))) {
                val real = test.absolutePos(cell)
                val state = world.getBlockState(real)
                if (state.isAir) continue
                if (state.`is`(Blocks.WATER)) {
                    check(state.fluidState.isSource) { "Flowing water at $cell" }
                    water++
                    continue
                }
                check(state.canSurvive(world, real)) { "Unsupported $state at $cell" }
                val be = if (state.hasBlockEntity()) world.getBlockEntity(real) else null
                val bill = ItemRequirement.of(state, be)
                check(!bill.isInvalid && !bill.isEmpty && bill.requiredItems.size == 1) { "Cannot print $state at $cell" }
                val item = bill.requiredItems.single().stack
                val expected = if (state.`is`(AllBlocks.ANDESITE_ENCASED_SHAFT.get())) {
                    shafts++
                    AllBlocks.SHAFT.get()
                } else state.block
                check(item.count == 1 && item.`is`(expected.asItem())) { "Incorrect cost $item at $cell" }
                count++
            }
            check(count == 507 && water == 85 && shafts == 2) { "Found $count items, $water water sources and $shafts shafts" }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "inlet_run", batch = "river_paddle", timeoutTicks = 180)
    fun paddleAndChargeBothShotsAlone(test: GameTestHelper) {
        val world = test.level
        val dock = test.getBlockEntity<BrassRaftDockBlockEntity>(layer(1, 2, 7))
        val jet = test.getBlockEntity<BrassCurrentJetBlockEntity>(layer(1, 1, 7))
        val marker = layer(9, 2, 4)
        val front = Vec3.atCenterOf(test.absolutePos(marker)).relative(Direction.SOUTH, .5)
        val operator = test.makeMockPlayer(GameType.SURVIVAL)
        operator.setPos(Vec3.atBottomCenterOf(test.absolutePos(layer(0, 2, 7))))
        check(dock.stow(ItemStack(ModItems.INFLATABLE_BOAT_1X2), operator) && dock.launch(operator))
        val launch = test.absolutePos(layer(4, 1, 7))
        val boat = world.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, AABB(launch)).single()

        // Steering reads the first ServerPlayer. Keep this one off the real player list and
        // advance the use/cooldown tick normally supplied by its packet listener.
        val profile = GameProfile(UUID.randomUUID(), "RiverCrew")
        val pilot = ServerPlayer(world.server, world, profile, ClientInformation.createDefault())
        pilot.connection = ServerGamePacketListenerImpl(world.server, Connection(PacketFlow.SERVERBOUND),
            pilot, CommonListenerCookie.createInitial(profile, false))
        pilot.setGameMode(GameType.ADVENTURE)
        check(!pilot.mayBuild() && !pilot.isCreative)
        pilot.setPos(boat.position())
        check(pilot.startRiding(boat))
        val gun = ModItems.BRASS_WATER_BLASTER
        val stack = ItemStack(gun).apply { set(ModDataComponents.BLASTER_WATER, 50) }
        pilot.setItemInHand(MAIN_HAND, stack)
        fun release() {
            check(pilot.ticksUsingItem >= WaterBlasterItem.FULL_PRESSURE)
            RiverSprintGameTests.aim(pilot, front)
            pilot.releaseUsingItem()
        }

        for (tick in 1..150) test.runAfterDelay(tick.toLong()) {
            check(jet.speed == 0f && pilot.vehicle === boat)
            pilot.doTick()
            if (tick == 5 || tick == 37) {
                check(!pilot.cooldowns.isOnCooldown(gun))
                check(gun.use(world, pilot, MAIN_HAND).result.consumesAction())
            }
            if (tick == 27) {
                release()
                check(WaterBlasterItem.water(stack) == WaterBlasterItem.SHOT)
                test.assertBlockProperty(marker, PHASE, SprintPhase.TO_RIGHT)
            }
            if (tick >= 27) pilot.setPlayerInput(0f, 1f, false, false)
            if (test.getBlockState(marker).getValue(PHASE).ready) {
                release()
                check(test.getBlockState(marker).getValue(PHASE).won)
                check(WaterBlasterItem.water(stack) == 0)
                pilot.stopRiding()
                test.succeed()
            }
            check(tick < 150) { "No second shot from ${boat.position()}" }
        }
    }

    @JvmStatic
    @GameTest(template = "inlet_run", batch = "river_example", timeoutTicks = 250)
    fun handCrankedRiverFromRefillToRecovery(test: GameTestHelper) {
        val level = test.level
        fun at(x: Int, y: Int, z: Int) = test.absolutePos(layer(x, y, z))
        val target = at(9, 2, 4)
        val front = Vec3.atCenterOf(target).relative(Direction.SOUTH, .5)
        val comparator = level.getBlockEntity(target.north()) as ComparatorBlockEntity
        val head = at(4, 4, 11)
        val crank = at(1, 1, 4)
        val operator = test.makeMockPlayer(GameType.SURVIVAL)
        val pilot = test.makeMockPlayer(GameType.ADVENTURE).apply { abilities.mayBuild = false }
        val partner = test.makeMockPlayer(GameType.ADVENTURE).apply { abilities.mayBuild = false }
        val pipe = checkNotNull(level.getCapability(Capabilities.FluidHandler.BLOCK, head, Direction.UP)) {
            "No rinse inlet on ${level.getBlockState(head)}"
        }
        val dock = test.getBlockEntity<BrassRaftDockBlockEntity>(layer(1, 2, 7))
        val jet = test.getBlockEntity<BrassCurrentJetBlockEntity>(layer(1, 1, 7))
        lateinit var boat: InflatableBoat1x2Entity
        var finished = -1

        fun shotFromBay(): ItemStack {
            val blaster = ItemStack(ModItems.BRASS_WATER_BLASTER)
            val guest = test.makeMockPlayer(GameType.ADVENTURE).apply {
                abilities.mayBuild = false
                setItemInHand(OFF_HAND, blaster)
                isShiftKeyDown = true
                setPos(Vec3.atBottomCenterOf(head.below(2)))
            }
            check(level.addFreshEntity(guest))
            try {
                val tap = head.east()
                operator.setPos(Vec3.atBottomCenterOf(tap.below(2).north()))
                val hit = BlockHitResult(Vec3.atCenterOf(tap), Direction.NORTH, tap, false)
                check(level.getBlockState(tap).useWithoutItem(level, operator, hit).consumesAction())
                check(WaterBlasterItem.water(blaster) == WaterBlasterItem.SHOT) { "Dry spray at ${level.getBlockState(head)}" }
                guest.setItemInHand(OFF_HAND, ItemStack.EMPTY)
                return blaster
            } finally {
                guest.discard()
            }
        }

        test.runAfterDelay(4) {
            check(pipe.fill(FluidStack(Fluids.WATER, 1000), EXECUTE) == 1000)
            pilot.setItemInHand(MAIN_HAND, shotFromBay())
        }
        test.runAfterDelay(50) {
            partner.setItemInHand(OFF_HAND, shotFromBay())
            check(pipe.getFluidInTank(0).amount == 500)
            operator.setPos(Vec3.atBottomCenterOf(at(0, 2, 7)))
            check(dock.stow(ItemStack(ModItems.INFLATABLE_BOAT_1X2), operator))
            check(dock.launch(operator)) { "Dock could not deploy in the printed basin" }
            boat = level.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, AABB(at(4, 1, 7))).single()
            check(pilot.startRiding(boat) && partner.startRiding(boat))
            RiverSprintGameTests.fire(pilot, front, MAIN_HAND)
            check(level.getBlockState(target).getValue(PHASE) == SprintPhase.TO_RIGHT)
            operator.setPos(Vec3.atBottomCenterOf(crank.north(2)))
        }
        for (tick in 51..155) test.runAfterDelay(tick.toLong()) {
            if (tick % 4 == 3) {
                val hit = BlockHitResult(Vec3.atCenterOf(crank), Direction.NORTH, crank, false)
                check(level.getBlockState(crank).useItemOn(ItemStack.EMPTY, level, operator, MAIN_HAND, hit).consumesAction())
            }
            if (tick == 58) check(comparator.outputSignal == 3) { "No start signal at the rear comparator" }
            if (finished >= 0 && tick == finished + 4)
                check(comparator.outputSignal == level.getBlockState(target).getValue(PHASE).progress)
            if (tick == 70) check(abs(jet.speed) == 32f) { "Crank delivered ${jet.speed} RPM" }
            if (finished < 0 && level.getBlockState(target).getValue(PHASE).ready) {
                RiverSprintGameTests.fire(partner, front, OFF_HAND)
                val phase = level.getBlockState(target).getValue(PHASE)
                check(phase.won) { "Second shot at ${boat.position()} did not score" }
                check(level.getBlockState(target.above()).getValue(POWER) == phase.progress)
                check(level.getBlockState(target.east()).getValue(LIT))
                check(level.getBlockState(target.west()).getValue(LIT))
                finished = tick
            }
        }
        test.runAfterDelay(208) {
            check(finished in 76..155 && boat.x > at(15, 1, 7).x) { "Crew stalled at ${boat.position()}, finish $finished" }
            check(level.getBlockState(target).getValue(PHASE) == SprintPhase.IDLE && comparator.outputSignal == 0)
            check(!level.getBlockState(target.east()).getValue(LIT))
            check(!level.getBlockState(target.west()).getValue(LIT))
            check(WaterBlasterItem.water(pilot.mainHandItem) == 0 && WaterBlasterItem.water(partner.offhandItem) == 0)
            pilot.stopRiding()
            partner.stopRiding()
            operator.setPos(Vec3.atBottomCenterOf(at(18, 2, 10)))
            val hook = ModItems.BRASS_BOAT_HOOK
            operator.setItemInHand(MAIN_HAND, ItemStack(hook))
            operator.lookAt(EntityAnchorArgument.Anchor.EYES, boat.boundingBox.center)
            check(hook.use(level, operator, MAIN_HAND).result.consumesAction() && !boat.isAlive) {
                "Recovery hook could not reach ${boat.position()}"
            }
            for (x in 2..18) for (z in 5..9) {
                val water = level.getBlockState(at(x, 1, z))
                check(water.`is`(Blocks.WATER) && water.fluidState.isSource)
            }
            test.succeed()
        }
    }
}
