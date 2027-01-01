package net.omori_sunny.create_waterparked.content.attachment.portal

import com.simibubi.create.AllItems
import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionHand
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.BlockHitResult
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlock
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentType

internal enum class PortalConnection(private val key: String) : StringRepresentable {
    UNPAIRED("unpaired"), FORWARD("forward"), REVERSE("reverse");

    override fun getSerializedName() = key
}

/** The base displays the relative direction of the two slides. Keep the extra
 * property off all other kinetic attachments. The reciprocal faces in the
 * block entities remain authoritative across saves and contraption assembly. */
internal class PortalAttachmentBlock(properties: Properties, type: () -> SlideAttachmentType) :
    SlideAttachmentBlock(properties,type) {
    init {
        registerDefaultState(defaultBlockState().setValue(CONNECTION,PortalConnection.UNPAIRED))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(CONNECTION)
    }

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hitResult: BlockHitResult): ItemInteractionResult {
        if (!player.isShiftKeyDown && AllItems.WRENCH.isIn(stack)) {
            val host = level.getBlockEntity(pos) as? SlideAttachmentBlockEntity
            val other = host?.let { modePeer(it,hitResult.direction) }
            if (host != null && other != null) {
                if (!player.isAlive || player.isSpectator || !player.mayBuild() ||
                    !level.mayInteract(player,pos) || !level.mayInteract(player,other.blockPos))
                    return ItemInteractionResult.FAIL
                if (level is ServerLevel) {
                    (host.attachment() as SlidePortal).cycleAccess(level,host,other)
                    IWrenchable.playRotateSound(level,pos)
                }
                return ItemInteractionResult.SUCCESS
            }
        }
        return super.useItemOn(stack,state,level,pos,player,hand,hitResult)
    }

    companion object {
        val CONNECTION = EnumProperty.create("connection",PortalConnection::class.java)

        // Leave all four sides to the position editor and Shift to Create.
        fun modePeer(host: SlideAttachmentBlockEntity, side: Direction): SlideAttachmentBlockEntity? =
            if (host.blockState.block is PortalAttachmentBlock && host.blockState.getValue(AXIS) == side.axis)
                SlidePortal.peer(host) else null
    }
}
