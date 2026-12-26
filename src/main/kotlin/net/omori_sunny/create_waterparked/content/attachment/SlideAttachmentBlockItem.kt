package net.omori_sunny.create_waterparked.content.attachment

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.neoforged.neoforge.registries.DeferredBlock
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity

// two-phase placement: the stack stores the slide position, the block binds it
class SlideAttachmentBlockItem(
    private val blockRef: DeferredBlock<out SlideAttachmentBlock>,
    private val typeRef: () -> SlideAttachmentType,
    properties: Properties
) : BlockItem(blockRef.get(), properties) {

    fun type(): SlideAttachmentType = typeRef()

    override fun isFoil(stack: ItemStack): Boolean = stack.has(ModDataComponents.SLIDE_ATTACHMENT_POS)

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level
        val stack = context.itemInHand
        val pos = stack.get(ModDataComponents.SLIDE_ATTACHMENT_POS)
        if (pos == null) {
            if (!level.isClientSide) {
                context.player?.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable(
                        "create_waterparked.attachment.need_position"
                    ), true
                )
            }
            return InteractionResult.FAIL
        }
        if (level.isClientSide) return InteractionResult.SUCCESS

        val type = type()
        val player = context.player as? net.minecraft.server.level.ServerPlayer ?: return InteractionResult.FAIL
        val target = BlockPlaceContext(context).clickedPos.immutable()
        val error = if (AttachmentAccess.valid(player, context.hand, pos, type, target)) null else "create_waterparked.attachment.wrong_site"
        if (error != null) {
            context.player?.displayClientMessage(
                net.minecraft.network.chat.Component.translatable(error), true
            )
            return InteractionResult.FAIL
        }
        if (level.getBlockEntity(target) != null) return InteractionResult.FAIL
        val before = level.getBlockState(target)
        val count = stack.count
        val result = super.useOn(context)
        if (!result.consumesAction()) return result
        val placed = level.getBlockEntity(target) as? SlideAttachmentBlockEntity
        if (placed == null || placed.type() !== type || placed.entry != null) {
            if (level.getBlockState(target).block === blockRef.get()) level.setBlockAndUpdate(target, before)
            stack.count = count
            return InteractionResult.FAIL
        } else {
            placed.bind(
                SlideAttachmentEntry(
                    type.id.toString(),
                    pos.curveA, pos.curveB, pos.site, pos.t, pos.angle
                )
            )
            (level as? net.minecraft.server.level.ServerLevel)?.sendParticles(
                net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                placed.blockPos.x + 0.5, placed.blockPos.y + 1.0, placed.blockPos.z + 0.5,
                10, 0.3, 0.3, 0.3, 0.1
            )
            context.player?.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("create_waterparked.attachment.placed"), true
            )
            AttachmentAccess.forget(player)
        }
        return result
    }

    internal fun validatePlacement(
        level: net.minecraft.world.level.Level,
        clicked: BlockPos,
        type: SlideAttachmentType,
        pos: SlideAttachmentPos
    ): String? {
        return if (AttachmentAccess.resolve(level,type,pos,clicked) != null) null else "create_waterparked.attachment.wrong_site"
    }

    companion object {
        val POSITION_CODEC: Codec<SlideAttachmentPos> = RecordCodecBuilder.create { i ->
            i.group(
                BlockPos.CODEC.fieldOf("a").forGetter { it.curveA },
                BlockPos.CODEC.fieldOf("b").forGetter { it.curveB },
                Codec.STRING.fieldOf("site").forGetter { it.site.name },
                Codec.FLOAT.fieldOf("t").forGetter { it.t },
                Codec.FLOAT.fieldOf("angle").forGetter { it.angle }
            ).apply(i) { a, b, site, t, angle ->
                parsed(a,b,site,t,angle)
            }
        }

        val POSITION_STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideAttachmentPos> =
            StreamCodec.composite(
                BlockPos.STREAM_CODEC, { it.curveA },
                BlockPos.STREAM_CODEC, { it.curveB },
                ByteBufCodecs.STRING_UTF8, { it.site.name },
                ByteBufCodecs.FLOAT, { it.t },
                ByteBufCodecs.FLOAT, { it.angle },
                { a, b, site, t, angle ->
                    parsed(a,b,site,t,angle)
                }
            )

        private fun parsed(a: BlockPos,b: BlockPos,site: String,t: Float,angle: Float): SlideAttachmentPos {
            val kind = SlideAttachmentSite.entries.firstOrNull { it.name == site }
            return if (kind != null && t in 0f..1f && angle.isFinite()) SlideAttachmentPos(a,b,kind,t,angle)
            else SlideAttachmentPos(a,a,SlideAttachmentSite.INTERIOR,0f,0f)
        }
    }
}
