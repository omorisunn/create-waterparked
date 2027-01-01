package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.game.ServerLevelResources
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex
import net.omori_sunny.create_waterparked.game.cargo.Parcel
import net.omori_sunny.create_waterparked.game.cargo.SlideCargoData
import net.omori_sunny.create_waterparked.game.cargo.SlideCargoServer
import net.omori_sunny.create_waterparked.game.flow.api.CargoPort
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.physics.BeltSlideFeeder
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Water

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object LevelUnloadGameTests {
    // Only touch the two spare GameTest dimensions, without loading chunks or posting a real unload.
    @JvmStatic
    @GameTest(template = "pool_test")
    fun unloadOneSlideDimension(test: GameTestHelper) {
        val server = test.level.server
        val first = checkNotNull(server.getLevel(Level.NETHER))
        val other = checkNotNull(server.getLevel(Level.END))
        val a = BlockPos(120, 48, 120)
        val b = a.east(6)
        fun space(level: ServerLevel) = FlowSpaceKey.Main(Water.epochFor(level), level.dimension().location())
        fun seed(level: ServerLevel): SlideAttachmentBlockEntity {
            SlideAnchorIndex.register(level, a)
            val type = ModSlideAttachments.CROSS_BLADE
            val host = SlideAttachmentBlockEntity(a.east(3), type.block.get().defaultBlockState())
            host.bind(SlideAttachmentEntry(type.id.toString(), a, b, type.site, .5f, 0f))
            host.setLevel(level)
            SlideAttachmentManager.register(host)
            BeltSlideFeeder.tick(level) { emptyList() }
            SlideCargoServer.tick(level)
            Water.fields(level)
            return host
        }
        fun retained(level: ServerLevel, host: SlideAttachmentBlockEntity, expected: Boolean) {
            check((a in SlideAnchorIndex.all(level)) == expected) { "Anchor lifetime" }
            check((host in SlideAttachmentManager.onEdge(level, b, a)) == expected) { "Attachment lifetime" }
            check((level in cache(SlideAttachmentManager, "routing")) == expected) { "Attachment index lifetime" }
            check((space(level) in cache(SlideCargoServer, "dimensions")) == expected) { "Cargo ledger lifetime" }
            check((level.dimension() in cache(BeltSlideFeeder, "mouths")) == expected) { "Feeder lifetime" }
            check((space(level).dimension in cache(Water, "dimensionFields")) == expected) { "Field lifetime" }
        }

        val key = space(first)
        val data = SlideCargoData.get(first, key)
        val edge = SlideEdgeKey(key, a, b)
        val port = CargoPort(edge, 1.0, a.asLong(), 1, 1)
        val parcel = Parcel(data.nextId, port, edge, 1.0, 0.0, ItemStack(Items.AMETHYST_SHARD, 7),
            Vec3.atCenterOf(a), isolated = true)
        check(data.parcels.putIfAbsent(parcel.id, parcel) == null)
        try {
            val host = seed(first)
            val neighbor = seed(other)
            retained(first, host, true)
            retained(other, neighbor, true)
            repeat(2) {
                ServerLevelResources.onUnload(LevelEvent.Unload(first))
                retained(first, host, false)
                retained(other, neighbor, true)
            }
            val replacement = seed(first)
            retained(first, replacement, true)
            check(host !in SlideAttachmentManager.allAttachments())
            check(SlideCargoData.get(first, key).parcels[parcel.id] === parcel && parcel.stack.count == 7)
            retained(other, neighbor, true)
        } finally {
            data.parcels.remove(parcel.id, parcel)
            ServerLevelResources.unload(first)
            ServerLevelResources.unload(other)
        }
        test.succeed()
    }

    // Inspect private caches without adding test APIs to the release jar.
    private fun cache(owner: Any, name: String): Map<*, *> =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner) as Map<*, *>
}
