package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock.Companion.POINTS
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.parkwork.machine
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlock.Companion.RINSES
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.gametest.FixturePrintGameTests.build
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object WaterPoloGameTests {
    /** Print the distributed dry court. Both guests start with empty guns.
     * Nothing sets a ball position, gun level, score or velocity for them. */
    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 1160,skyAccess = true)
    fun printWaterPolo(test: GameTestHelper) {
        val level = test.level
        test.build("water_polo.nbt",513,51)
        fun at(x: Int,y: Int,z: Int) = test.absolutePos(BlockPos(x,y+1,z))
        val bounds = AABB.encapsulatingFullBlocks(at(0,0,0),at(14,6,18))
        val centre = Vec3.atBottomCenterOf(at(7,1,9))
        // Serve one texture pixel off axis. Both guests aim at the ball
        // from the arrow centres on subsequent shots.
        val opening = centre.add(1.0/16,.0,.0)
        val staff = test.makeMockPlayer(GameType.SURVIVAL)
        val original = ItemStack(ModItems.BEACH_BALL).apply {
            set(DataComponents.DYED_COLOR,DyedItemColor(0xfdb339,true))
            set(DataComponents.CUSTOM_NAME,Component.literal("Sunrise"))
        }
        lateinit var ball: BeachBallEntity
        fun balls() = level.getEntitiesOfClass(BeachBallEntity::class.java,bounds)
        fun aim(player: Player, block: BlockPos) = level.clip(ClipContext(player.eyePosition,Vec3.atCenterOf(block),
            ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player)).also {
            check(it.type == HitResult.Type.BLOCK && it.blockPos == block &&
                player.eyePosition.distanceTo(it.location) <= 4.5) { "Cannot use $block from ${player.position()}" }
        }

        class End(val side: Int) {
            val root = at(7,2,9-side*4)
            val counter = root.west(side)
            val light = root.east(2*side)
            val shower = at(7-5*side,4,9)
            val machine = checkNotNull(level.machine(root))
            val shooter = test.makeMockPlayer(GameType.ADVENTURE).apply {
                abilities.mayBuild = false
                setItemInHand(OFF_HAND,ItemStack(ModItems.BRASS_WATER_BLASTER))
            }
            val gun get() = WaterBlasterItem.water(shooter.offhandItem)
            val points get() = level.getBlockState(counter).getValue(POINTS)
            val lit get() = level.getBlockState(light).getValue(LIT)
            val stored get() = machine.cycle.water+FixtureSupply.stored(level,root.above())

            fun open() {
                check(points == 0 && !lit && stored == 0)
                FixtureSupply.fill(test,root.above(),root.north(2*side))

                staff.setPos(Vec3.atBottomCenterOf(shower.below(2).east(side)))
                staff.setItemInHand(MAIN_HAND,ItemStack(Items.WATER_BUCKET))
                val hit = aim(staff,shower)
                check(level.getBlockState(shower).useItemOn(staff.mainHandItem,level,staff,MAIN_HAND,hit).consumesAction())
                check(staff.mainHandItem.`is`(Items.BUCKET) && level.getBlockState(shower).getValue(RINSES) == 4)
                shooter.setPos(Vec3.atBottomCenterOf(shower.below(2)))
                check(level.noCollision(shooter) && level.addFreshEntity(shooter))
                check(level.getBlockState(shower).useWithoutItem(level,shooter,aim(shooter,shower)).consumesAction())
                shooter.isShiftKeyDown = true
            }

            fun verify(count: Int) {
                check(points == count && stored == 1000-250*count && lit == (count < 4)) {
                    "End $side after $count scores has $points, $stored mB, light $lit, comparator ${machine.analog}"
                }
            }

            fun position(arrow: Vec3 = centre) {
                shooter.isShiftKeyDown = false
                shooter.setPos(arrow.add(.0,.0,side*2.0))
                check(!shooter.mayBuild() && level.noCollision(shooter))
            }
        }

        val north = End(1)
        val south = End(-1)
        fun clean() {
            north.shooter.discard()
            south.shooter.discard()
        }
        fun after(delay: Long, action: () -> Unit) = test.runAfterDelay(delay) {
            try { action() } catch (failure: Throwable) { clean(); throw failure }
        }
        fun owned() {
            check(balls().singleOrNull() === ball && ball.isAlive && ItemStack.matches(ball.ballStack,original))
        }

        fun fire(n: Int, shootAgain: () -> Unit) {
            owned()
            north.verify((n+1)/2)
            south.verify(n/2)
            val end = if (n%2 == 0) north else south
            val guest = end.shooter
            val z = ball.z-centre.z
            val lane = if (n == 0) opening.x else centre.x
            check(abs(ball.x-lane) < .003 && abs(z-(if (n == 0) 0 else -end.side)) < .35) {
                "Shot $n missed the mark by x=${ball.x-centre.x}, z=$z, v=${ball.deltaMovement}"
            }
            val before = end.gun
            check(guest.ticksUsingItem >= WaterBlasterItem.FULL_PRESSURE) { "Shot $n charged for ${guest.ticksUsingItem} ticks" }
            RiverSprintGameTests.aim(guest,ball.boundingBox.center)
            guest.releaseUsingItem()
            check(end.gun == before-WaterBlasterItem.SHOT)
            if (n == 0) north.position()
            check(ball.deltaMovement.z*end.side < -.36) { "Player failed to strike the ball on shot $n" }
            if (n < 8) {
                after(20) {
                    owned()
                    check(end.points == n/2+1 && ball.deltaMovement.z*end.side > .0) {
                        "Shot $n missed at x=${ball.x-centre.x}, z=${ball.z-centre.z}, v=${ball.deltaMovement}, points=${end.points}"
                    }
                }
                after(78,shootAgain)
                return
            }
            // Both buckets are empty. A ninth shot can hit the net but
            // cannot spend water, produce a pulse or create another ball.
            after(53) {
                owned()
                north.verify(4)
                south.verify(4)
                guest.setPos(Vec3(centre.x,centre.y,ball.z+1.0))
                guest.isShiftKeyDown = true
                check(ball.interact(guest,MAIN_HAND).consumesAction())
                check(balls().isEmpty() && guest.inventory.countItem(ModItems.BEACH_BALL) == 1)
                val found = (0 until guest.inventory.containerSize).map { guest.inventory.getItem(it) }
                    .single { it.`is`(ModItems.BEACH_BALL) }
                check(ItemStack.matches(found,original))
                clean()
                test.succeed()
            }
        }

        fun shoot(n: Int) {
            val guest = if (n%2 == 0) north.shooter else south.shooter
            RiverSprintGameTests.aim(guest,ball.boundingBox.center)
            check(ModItems.BRASS_WATER_BLASTER.use(level,guest,OFF_HAND).result.consumesAction())
            after(WaterBlasterItem.FULL_PRESSURE.toLong()) { fire(n) { shoot(n+1) } }
        }

        after(6) {
            north.open()
            south.open()
            after(43) {
                for (end in listOf(north,south)) {
                    end.verify(0)
                    check(end.gun == 175 && level.getBlockState(end.shower).getValue(RINSES) == 3) {
                        "End ${end.side} caught ${end.gun} mB from a single paid rinse"
                    }
                    end.position()
                }
                val guest = north.shooter
                guest.setPos(opening)
                guest.xRot = 90f
                guest.setItemInHand(MAIN_HAND,original.copy())
                check(ModItems.BEACH_BALL.use(level,guest,MAIN_HAND).result.consumesAction())
                check(guest.mainHandItem.isEmpty)
                ball = balls().single()
                north.position(opening)
                after(70) { shoot(0) }
            }
        }
    }
}
