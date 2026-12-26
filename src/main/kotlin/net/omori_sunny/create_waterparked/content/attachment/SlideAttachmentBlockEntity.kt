package net.omori_sunny.create_waterparked.content.attachment

import com.simibubi.create.AllBlocks
import net.createmod.catnip.lang.LangBuilder
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.state.BlockState
import net.omori_sunny.create_waterparked.CreateWaterparked

// holds the attachment entry; the client reads the same data for rendering
class SlideAttachmentBlockEntity(pos: BlockPos, state: BlockState) : KineticBlockEntity(
    (state.block as? SlideAttachmentBlock)?.type()?.blockEntityType?.get(), pos, state
) {

    var entry: SlideAttachmentEntry? = null
        private set

    private var behaviour: SlideAttachment? = null
    var bindingRev = java.util.concurrent.ThreadLocalRandom.current().nextLong()
        private set
    private var settled = false
    private var lastDoor = Float.NaN
    private var shownDoor = Float.NaN

    fun doorOpen(partial: Float, target: Float): Float = if (!lastDoor.isFinite()) target else Mth.lerp(partial, lastDoor, shownDoor)

    var attachmentMaterial: BlockState = AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        private set
    private var attachmentMaterialItem: ItemStack = ItemStack.EMPTY

    fun type(): SlideAttachmentType? = (blockState.block as? SlideAttachmentBlock)?.type()

    fun attachment(): SlideAttachment? {
        if (behaviour != null) return behaviour
        val e = entry ?: return null
        val t = SlideAttachmentTypes.byTypeIdString(e.typeId) ?: return null
        behaviour = t.attachmentFactory(t, e)
        return behaviour
    }

    override fun addBehaviours(behaviours: MutableList<BlockEntityBehaviour>) {
        super.addBehaviours(behaviours)
        type()?.extraBehaviours?.invoke(this)?.let { behaviours.addAll(it) }
    }

    fun bind(entry: SlideAttachmentEntry) {
        require(entry.typeId == type()?.id.toString() && entry.site == type()?.site)
        if (level is ServerLevel) SlideAttachmentManager.unregister(this)
        bindingRev++
        invalidateCapabilities()
        this.entry = entry
        this.behaviour = null
        if (level != null && !level!!.isClientSide) {
            SlideAttachmentManager.register(this)
        }
        notifyBlockUpdated()
    }

    fun setAttachmentMaterial(material: BlockState, consumed: ItemStack): ItemStack {
        val previous = attachmentMaterialItem
        attachmentMaterial = material
        attachmentMaterialItem = consumed.copyWithCount(1)
        setChanged()
        notifyBlockUpdated()
        return previous
    }

    fun resetAttachmentMaterial(): ItemStack {
        val returned = attachmentMaterialItem
        attachmentMaterial = AllBlocks.COPYCAT_BASE.get().defaultBlockState()
        attachmentMaterialItem = ItemStack.EMPTY
        setChanged()
        notifyBlockUpdated()
        return returned
    }

    fun hasCustomMaterial(): Boolean =
        !AllBlocks.COPYCAT_BASE.has(attachmentMaterial)

    override fun tick() {
        super.tick()
        val here = level
        if (here is ServerLevel) {
            if (SlideAttachmentManager.connected(here, this)) attachment()?.serverTick(here, this)
            else {
                attachment()?.disconnected(this)
                if (blockState.getValue(SlideAttachmentBlock.POWERED))
                    here.setBlockAndUpdate(blockPos, blockState.setValue(SlideAttachmentBlock.POWERED, false))
            }
        } else if (type() === ModSlideAttachments.MECHANICAL_DOOR) {
            val target = entry?.data?.getFloat("DoorOpenF") ?: return
            lastDoor = if (shownDoor.isFinite()) shownDoor else target
            shownDoor = lastDoor + (target - lastDoor) * .5f
        }
    }

    override fun onLoad() {
        super.onLoad()
        if (level is ServerLevel) {
            SlideAttachmentManager.register(this)
        } else if (level != null && level!!.isClientSide) {
            net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentClientIndex.add(this)
        }
    }

    // Create IBE.onRemove calls destroy on replacement, never on a plain chunk unload.
    override fun destroy() {
        if (settled) return
        settled = true
        val here = level as? ServerLevel
        val skin = attachmentMaterialItem
        attachmentMaterialItem = ItemStack.EMPTY
        if (here != null && !skin.isEmpty) net.minecraft.world.level.block.Block.popResource(here, blockPos, skin)
        super.destroy()
    }

    override fun invalidate() {
        super.invalidate()
        if (level is ServerLevel) {
            SlideAttachmentManager.unregister(this)
        } else if (level != null && level!!.isClientSide) {
            net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentClientIndex.remove(this)
        }
    }

    // serves both disk and client sync
    override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        super.write(tag, registries, clientPacket)
        tag.putLong("BindingRev", bindingRev)
        entry?.let { it.write(tag) }
        if (hasCustomMaterial() || !attachmentMaterialItem.isEmpty) {
            tag.put("AttachmentMaterial", NbtUtils.writeBlockState(attachmentMaterial))
            if (!clientPacket && !attachmentMaterialItem.isEmpty) tag.put("AttachmentMaterialItem", attachmentMaterialItem.save(registries))
        }
    }

    override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        if (level is ServerLevel) SlideAttachmentManager.unregister(this)
        super.read(tag, registries, clientPacket)
        if (tag.contains("BindingRev")) {
            if (bindingRev != tag.getLong("BindingRev")) shownDoor = Float.NaN
            bindingRev = tag.getLong("BindingRev")
        }
        behaviour = null
        val loaded = runCatching { SlideAttachmentEntry.read(tag) }
            .onFailure { CreateWaterparked.LOGGER.warn("Failed to read slide attachment at {}", blockPos, it) }
            .getOrNull()
        entry = if (loaded != null && loaded.typeId == type()?.id.toString() && loaded.site == type()?.site) {
            loaded
        } else null
        if (level is ServerLevel && !isRemoved) SlideAttachmentManager.register(this)
        if (tag.contains("AttachmentMaterial")) {
            attachmentMaterial = NbtUtils.readBlockState(
                registries.lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK),
                tag.getCompound("AttachmentMaterial")
            )
            attachmentMaterialItem = if (!clientPacket && tag.contains("AttachmentMaterialItem"))
                ItemStack.parse(registries, tag.getCompound("AttachmentMaterialItem")).orElse(ItemStack.EMPTY).copyWithCount(1) else ItemStack.EMPTY
        } else {
            attachmentMaterial = AllBlocks.COPYCAT_BASE.get().defaultBlockState()
            attachmentMaterialItem = ItemStack.EMPTY
        }
        if (clientPacket && entry != null && level != null && level!!.isClientSide) {
            net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentClientIndex.add(this)
        }
    }

    // only called while Engineer's Goggles are worn
    override fun addToGoggleTooltip(
        tooltip: MutableList<Component>,
        isPlayerSneaking: Boolean
    ): Boolean {
        if (type()?.goggleInfo == false) return false
        LangBuilder(CreateWaterparked.ID).add(blockState.block.name).forGoggles(tooltip)
        attachment()?.addToGoggleTooltip(this, tooltip, isPlayerSneaking)
            ?: LangBuilder(CreateWaterparked.ID).translate("gui.goggles.unbound").style(ChatFormatting.GRAY).forGoggles(tooltip, 1)
        super.addToGoggleTooltip(tooltip, isPlayerSneaking)
        return true
    }

    fun notifyBlockUpdated() {
        if (level != null && !level!!.isClientSide) {
            setChanged()
            @Suppress("DEPRECATION")
            level!!.sendBlockUpdated(blockPos, blockState, blockState, 3)
        }
    }
}
