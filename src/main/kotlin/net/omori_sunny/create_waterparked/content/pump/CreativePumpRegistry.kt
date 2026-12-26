package net.omori_sunny.create_waterparked.content.pump

import net.minecraft.core.registries.Registries
import net.minecraft.world.item.BlockItem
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
import net.omori_sunny.create_waterparked.game.fluids.CreativePipePressure

object CreativePumpRegistry {
    private const val ID = "creative_pump"
    private val blocks = DeferredRegister.create(Registries.BLOCK,CreateWaterparked.ID)
    private val items = DeferredRegister.create(Registries.ITEM,CreateWaterparked.ID)
    private val types = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,CreateWaterparked.ID)
    val block: DeferredHolder<Block,CreativePumpBlock> = blocks.register(ID) { ->
        CreativePumpBlock(BlockBehaviour.Properties.of().sound(SoundType.COPPER).strength(2f)
            .noOcclusion().pushReaction(PushReaction.BLOCK))
    }
    val item: DeferredHolder<Item,BlockItem> = items.register(ID) { -> BlockItem(block.get(),Item.Properties()) }
    val blockEntity: DeferredHolder<BlockEntityType<*>,BlockEntityType<CreativePumpBlockEntity>> = types.register(ID) { ->
        BlockEntityType.Builder.of(::CreativePumpBlockEntity,block.get()).build(null)
    }
    fun register(modBus: IEventBus) {
        blocks.register(modBus); items.register(modBus); types.register(modBus)
        modBus.addListener(::registerCapabilities)
        NeoForge.EVENT_BUS.addListener(CreativePipePressure::tick)
        NeoForge.EVENT_BUS.addListener(CreativePipePressure::unload)
    }
    fun registerCapabilities(event: RegisterCapabilitiesEvent) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,blockEntity.get(),CreativePumpBlockEntity::output)
    }
}
