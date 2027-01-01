package net.omori_sunny.create_waterparked.content.micro

import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.PushReaction
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.game.water.micro.MicroExternalFluidAdapter
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld

object MicroRegistry {
    private val blocks = DeferredRegister.create(Registries.BLOCK,CreateWaterparked.ID)
    private val types = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,CreateWaterparked.ID)
    private val items = DeferredRegister.create(Registries.ITEM,CreateWaterparked.ID)
    val block: DeferredHolder<Block, MicroWaterparkBlock> = blocks.register("micro_waterpark") { ->
        MicroWaterparkBlock(BlockBehaviour.Properties.of().sound(SoundType.COPPER).strength(.6f)
            // Dynamic collision shapes have no vanilla solidity cache. Flowing water
            // must not replace a populated host when the pool reaches its side.
            .dynamicShape().forceSolidOn().noOcclusion().noLootTable().pushReaction(PushReaction.BLOCK)
            .isSuffocating { _,_,_ -> false }.isViewBlocking { _,_,_ -> false })
    }
    val blockEntity: DeferredHolder<BlockEntityType<*>,BlockEntityType<MicroWaterparkBlockEntity>> =
        types.register("micro_waterpark") { ->
            BlockEntityType.Builder.of(::MicroWaterparkBlockEntity,block.get()).build(null)
        }
    val itemsByPart = MicroPartDef.entries.associateWith { part ->
        items.register(part.itemId) { -> MicroPartItem(part) }
    }
    fun orderedCreativeItems(): List<Item> = itemsByPart.values.map { it.get() }

    fun register(modBus: IEventBus) {
        blocks.register(modBus); types.register(modBus); items.register(modBus)
        modBus.addListener(::registerCapabilities)
        registerEvents()
    }
    fun registerCapabilities(event: RegisterCapabilitiesEvent) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,blockEntity.get(),MicroExternalFluidAdapter::port)
    }
    fun registerEvents() {
        NeoForge.EVENT_BUS.addListener(MicroWaterWorld::tick)
        NeoForge.EVENT_BUS.addListener(MicroWaterWorld::unload)
    }
}

private val directions = arrayOf(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST,Direction.UP,Direction.DOWN)
val MicroFace.direction get() = directions[ordinal]
val Direction.micro get() = MicroFace.entries[directions.indexOf(this)]
