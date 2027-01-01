package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.PushReaction
import net.neoforged.bus.api.IEventBus
import net.neoforged.bus.api.EventPriority
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import net.omori_sunny.create_waterparked.CreateWaterparked

object ParkworkRegistry {
    private val blocks = DeferredRegister.create(Registries.BLOCK,CreateWaterparked.ID)
    private val types = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,CreateWaterparked.ID)
    private val items = DeferredRegister.create(Registries.ITEM,CreateWaterparked.ID)
    private fun properties() = BlockBehaviour.Properties.of().sound(SoundType.COPPER).strength(1.5f)
        .noOcclusion().pushReaction(PushReaction.BLOCK).isSuffocating { _,_,_ -> false }.isViewBlocking { _,_,_ -> false }

    val proxy: DeferredHolder<Block,ParkworkProxyBlock> = blocks.register("parkwork_proxy") { ->
        ParkworkProxyBlock(properties().noLootTable())
    }
    internal val fixtureFrame: DeferredHolder<Block,ParkworkProxyBlock> = blocks.register("fixture_frame") { ->
        FixtureFrame(properties().noLootTable())
    }
    val cell: DeferredHolder<Block,SpillwayCell> = blocks.register("spillway_cell") { ->
        SpillwayCell(properties().dynamicShape().noLootTable())
    }
    val flumeCell: DeferredHolder<Block,SpillwayCell> = blocks.register("flume_cell") { ->
        SpillwayCell(properties().dynamicShape().noLootTable(),WorkKind.FLUME)
    }
    val drainCell: DeferredHolder<Block,SpillwayCell> = blocks.register("return_drain_cell") { ->
        SpillwayCell(properties().dynamicShape().noLootTable(),WorkKind.RETURN_DRAIN)
    }
    val cellEntity: DeferredHolder<BlockEntityType<*>,BlockEntityType<SpillwayCellEntity>> = types.register("spillway_cell") { ->
        BlockEntityType.Builder.of(::SpillwayCellEntity,cell.get(),flumeCell.get(),drainCell.get()).build(null)
    }
    val facilities = WorkSpec.all.associateWith { spec ->
        blocks.register(spec.id) { -> when {
            spec.isWheel -> WheelBlock(spec,properties())
            spec.kind == WorkKind.LIFT_PLATFORM -> FixtureBlock(spec,properties().dynamicShape().forceSolidOn())
            spec.kind.fixture != null -> FixtureBlock(spec,properties())
            spec.kind == WorkKind.FOUNTAIN_NOZZLE -> FountainBlock(spec,properties())
            spec.flume -> FlumeBlock(spec,properties().dynamicShape().noLootTable())
            spec.basin -> BasinBlock(spec,properties().dynamicShape().noLootTable())
            spec.spillway -> ParkworkBlock(spec,properties().noLootTable())
            else -> ParkworkBlock(spec,properties())
        } }
    }
    val itemsBySpec = facilities.mapValues { (spec,block) ->
        items.register(spec.id) { -> if (spec.expandable) SpillwayItem(block.get()) else BlockItem(block.get(),Item.Properties()) }
    }
    private fun hosts(wheel: Boolean) = facilities.filterKeys { it.isWheel == wheel }.values.map { it.get() }.toTypedArray()
    val machine: DeferredHolder<BlockEntityType<*>,BlockEntityType<ParkworkBlockEntity>> = types.register("parkwork") { ->
        BlockEntityType.Builder.of(::ParkworkBlockEntity,*hosts(false)).build(null)
    }
    val wheel: DeferredHolder<BlockEntityType<*>,BlockEntityType<WheelEntity>> = types.register("parkwork_wheel") { ->
        BlockEntityType.Builder.of(::WheelEntity,*hosts(true)).build(null)
    }

    fun orderedCreativeItems(): List<Item> = itemsBySpec.values.map { it.get() }
    fun register(modBus: IEventBus, gameBus: IEventBus) {
        blocks.register(modBus); items.register(modBus); types.register(modBus)
        modBus.addListener(::capabilities)
        gameBus.addListener(EventPriority.LOWEST,FlumeNetwork::tick)
        gameBus.addListener(DivingPlatform::tick)
        gameBus.addListener(DivingPlatform::logout)
        gameBus.addListener(DivingPlatform::beginTracking)
    }
    private fun capabilities(event: RegisterCapabilitiesEvent) {
        fun port(host: WorkHost, side: Direction?) = host.work.let {
            when {
                it.spec.expandable -> it.spill?.inlet(side)
                side == null || side == it.port -> it
                else -> null
            }
        }
        event.registerBlock(Capabilities.FluidHandler.BLOCK, { level,pos,state,_,side ->
            level.flumeAt(pos,state)?.takeIf { it.open(side) }
        },proxy.get())
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,cellEntity.get()) { cell,side -> cell.data.inlet(side) }
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,machine.get(),::port)
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,wheel.get(),::port)
    }
}

/** Report a failed footprint write to vanilla before it consumes the item or awards the placement. */
private class SpillwayItem(block: Block) : BlockItem(block,Properties()) {
    override fun placeBlock(context: BlockPlaceContext,state: BlockState): Boolean {
        val world=context.level as? ServerLevel ?: return super.placeBlock(context,state)
        return SpillwayTransaction.place(world,context.clickedPos) { super.placeBlock(context,state) }
    }
}
