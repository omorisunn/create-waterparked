package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.sit.SlideSitEntity
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import net.omori_sunny.create_waterparked.game.physics.SlideEndReason
import net.omori_sunny.create_waterparked.game.physics.SlideSample
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import net.omori_sunny.create_waterparked.gametest.SweeperGameTests.registerGuest

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object GrabBarGameTests {
    @JvmStatic
    @GameTest(template = "current_basin", batch = "slide_editor")
    fun grabBarKeepsSeatUntilSlideEnds(test: GameTestHelper) {
        val level = test.level
        val access = MainSlideSpaceAccess(level)
        val mouth = BlockPos(5, 4, 5)
        val start = test.absolutePos(mouth).center
        val dir = Vec3(1.0, .0, .0)
        val first = SlideSample(.0, start, start, dir, Vec3(.0, 1.0, .0), 1.5f, 10.0)
        val last = first.copy(time = .1, center = start.add(dir), tubeCenter = start.add(dir))
        val path = SlideTrajectory(listOf(first, last), SlideEndReason.EXITED, false)
        val seat = SlideSitEntity(ModEntityTypes.SLIDE_SIT, level)
        val grip = start.subtract(dir)
        seat.setPos(grip)
        val player = test.registerGuest(grip)
        try {
            check(level.addFreshEntity(seat)) { "spawn bar seat" }
            check(player.startRiding(seat, true)) { "mount bar seat" }
            test.setBlock(mouth, Blocks.STONE)
            check(!PlayerSlideController.startSlideAt(level, player, access, start, path)) { "blocked mouth accepted" }
            check(player.vehicle === seat && !seat.isRemoved && seat.position() == grip) { "blocked launch moved passenger" }

            test.setBlock(mouth, Blocks.AIR)
            check(PlayerSlideController.startSlideAt(level, player, access, start, path)) { "open mouth rejected" }
            check(player.vehicle === seat && seat.passengers.singleOrNull() === player) { "replaced seat" }
            check(seat.position() == player.position() && seat.position() != grip) { "did not move with seat" }
            check(PlayerSlideController.isSliding(player)) { "slide session missing" }
            PlayerSlideController.onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent(player))
            check(!PlayerSlideController.isSliding(player) && !player.isPassenger && seat.isRemoved) { "seat leaked after logout" }
        } finally {
            if (PlayerSlideController.isSliding(player))
                PlayerSlideController.onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent(player))
            player.stopRiding()
            seat.discard()
            level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED)
        }
        test.succeed()
    }
}
