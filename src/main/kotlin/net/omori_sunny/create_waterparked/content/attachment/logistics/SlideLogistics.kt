package net.omori_sunny.create_waterparked.content.attachment.logistics

import com.simibubi.create.api.registry.CreateRegistries
import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour
import com.simibubi.create.content.kinetics.mechanicalArm.*
import com.simibubi.create.foundation.blockEntity.behaviour.*
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour
import net.createmod.catnip.lang.LangBuilder
import net.createmod.catnip.math.VecHelper
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.RotatedPillarBlock
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.registries.DeferredRegister
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.*

object SlideLogistics {
    private val arms = DeferredRegister.create(CreateRegistries.ARM_INTERACTION_POINT_TYPE, CreateWaterparked.ID)
    private class PortPoint : ArmInteractionPointType() {
        override fun canCreatePoint(level: Level, pos: BlockPos, state: BlockState) =
            (state.block as? SlideAttachmentBlock)?.type()?.let(::isPort) == true
        override fun createPoint(level: Level, pos: BlockPos, state: BlockState) =
            AllArmInteractionPointTypes.TopFaceArmInteractionPoint(this, level, pos, state)
    }

    fun register(bus: IEventBus) {
        arms.register("slide_port", ::PortPoint)
        arms.register(bus)
        bus.addListener(::capabilities)
    }

    private fun capabilities(event: RegisterCapabilitiesEvent) {
        for (type in listOf(ModSlideAttachments.SLIDE_INJECTOR, ModSlideAttachments.SLIDE_EXTRACTOR)) {
            event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, type.blockEntityType.get()) { be, _ ->
                be.getBehaviour(PortInventory.TYPE)?.external
            }
        }
    }

    fun isPort(type: SlideAttachmentType) = type === ModSlideAttachments.SLIDE_INJECTOR || type === ModSlideAttachments.SLIDE_EXTRACTOR
    fun panel(state: BlockState) = if (state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Z) Direction.EAST else Direction.SOUTH

    private class FilterSlot : CenteredSideValueBoxTransform({ state, side -> side == panel(state) }) {
        override fun getSouthLocation() = VecHelper.voxelSpace(8.0, 8.0, SlideAttachmentBlock.HUB_MAX_VOXEL)
    }

    fun behaviours(be: SlideAttachmentBlockEntity, input: Boolean): List<BlockEntityBehaviour> {
        val inventory = PortInventory(be, input)
        val filter = FilteringBehaviour(be, FilterSlot()).withCallback { inventory.wake() }
        return if (!input) listOf(inventory, filter) else listOf(inventory, filter,
            DirectBeltInputBehaviour(be).allowingBeltFunnels().setInsertionHandler { transported, _, simulate ->
                inventory.receive(transported.stack, simulate) ?: transported.stack.copy()
            })
    }
}

class PortAttachment(type: SlideAttachmentType, entry: SlideAttachmentEntry) : SlideAttachment(type, entry), IHaveSlideAttachmentEditor {
    override fun slideEditorKey() = PortEditor.EDITOR_KEY
    override fun addToGoggleTooltip(sab: SlideAttachmentBlockEntity, tooltip: MutableList<Component>, isPlayerSneaking: Boolean) {
        val inventory = sab.getBehaviour(PortInventory.TYPE) ?: return
        LangBuilder(CreateWaterparked.ID).translate("port.buffer",
            Component.literal(inventory.total.toString()).withStyle(ChatFormatting.GOLD),
            Component.translatable("create_waterparked.port." + inventory.status).withStyle(ChatFormatting.AQUA))
            .style(ChatFormatting.GRAY).forGoggles(tooltip, 1)
        val filter = sab.getBehaviour(FilteringBehaviour.TYPE)?.filter
        if (filter != null && !filter.isEmpty) LangBuilder(CreateWaterparked.ID)
            .translate("port.filter", filter.hoverName.copy().withStyle(ChatFormatting.GOLD))
            .style(ChatFormatting.GRAY).forGoggles(tooltip, 1)
        if (!inventory.input) LangBuilder(CreateWaterparked.ID).translate("port.output",
            Component.translatable("create_waterparked.port." + inventory.outputName()).withStyle(ChatFormatting.GOLD))
            .style(ChatFormatting.GRAY).forGoggles(tooltip, 1)
    }
}
