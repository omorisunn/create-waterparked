package net.omori_sunny.create_waterparked.content.attachment.detector

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.common.Tags
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.SlideBandProvider
import net.omori_sunny.create_waterparked.content.waterslide.PlacedSector
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial

// wall hugging band spanning the detection range
class DetectorProvider : SlideBandProvider() {

    override fun backDistance(data: CompoundTag): Double = DetectorAttachment.distL(data).toDouble()

    override fun frontDistance(data: CompoundTag): Double = DetectorAttachment.distR(data).toDouble()

    private fun skin(ctx: SlideAttachmentModelContext): ResourceLocation? {
        if ((ctx.sectorConfig?.sectors?.size ?: 0) < 2) return null
        val be = ctx.level.getBlockEntity(ctx.sabPos) as? SlideAttachmentBlockEntity ?: return null
        return if (be.hasCustomMaterial()) BuiltInRegistries.BLOCK.getKey(be.attachmentMaterial.block) else null
    }

    override fun signatureExtra(ctx: SlideAttachmentModelContext) = skin(ctx)?.toString().orEmpty()

    override fun wallSectors(ctx: SlideAttachmentModelContext, sectors: List<PlacedSector>) =
        detectorWalls(sectors, skin(ctx)) { id ->
            // Clear vanilla glass uses the cutout pass.
            BuiltInRegistries.BLOCK.get(id).defaultBlockState().`is`(Tags.Blocks.GLASS_BLOCKS) ||
                WaterslideTubeMesh.isTranslucent(id)
        }
}

/** The cover must match a solid sector. Leave the angular gaps for the band's existing rim caps. */
internal inline fun detectorWalls(
    sectors: List<PlacedSector>, skin: ResourceLocation?, transparent: (ResourceLocation) -> Boolean
): List<PlacedSector> {
    if (skin == null || sectors.none { it.sector.material == SectorMaterial.BLOCK &&
            it.sector.blockId == skin && it.endAngle > it.startAngle } || transparent(skin)) return sectors
    return sectors.filterNot {
        val id = it.sector.blockId
        id != null && it.sector.material == SectorMaterial.BLOCK && transparent(id)
    }
}
