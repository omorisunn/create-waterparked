package net.omori_sunny.create_waterparked.content.attachment.station

import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.attachment.BandLighting
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.SlideBandProvider
import kotlin.math.PI
import kotlin.math.roundToInt

/** Inlaid strip follows the actual tube, including the edges of open and profiled sectors. */
internal class InstrumentBand(private val kind: Instrument) : SlideBandProvider() {
    private val stripe = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "textures/block/instrument/${kind.id}_band.png")

    override fun backDistance(data: CompoundTag) = kind.halfWidth(SlideInstrument.setting(kind, data))
    override fun frontDistance(data: CompoundTag) = backDistance(data)
    override fun signatureExtra(ctx: SlideAttachmentModelContext) = kind.id

    override fun extraParts(ctx: SlideAttachmentModelContext, stations: List<Station>, spans: List<Span>): List<Part> {
        if (stations.size < 2 || spans.isEmpty()) return emptyList()
        // A whole number of motifs closes the seam even when the radius changes mid-curve.
        val rings = (2 * PI * ctx.baseRadius).roundToInt().coerceAtLeast(1)
        // Each 16-texel tile is one block long. Clip end bands without stretching the dial.
        val run = FloatArray(stations.size)
        for (i in 1..stations.lastIndex)
            run[i] = run[i - 1] + distance(stations[i - 1], stations[i]).toFloat()
        val offset = .5f - run.last() * .5f
        for (i in run.indices) run[i] += offset
        val result = ArrayList<Quad>(spans.size * stations.lastIndex)
        for (span in spans) {
            val a = Math.toRadians(span.a0)
            val b = Math.toRadians(span.a1)
            val va = ((span.a0 - 90) * rings / 360).toFloat()
            val vb = ((span.a1 - 90) * rings / 360).toFloat()
            var start = inset(stations.first(), a)
            var end = inset(stations.first(), b)
            for (i in 1..stations.lastIndex) {
                val nextStart = inset(stations[i], a)
                val nextEnd = inset(stations[i], b)
                result.add(quad(start, nextStart, nextEnd, end,
                    run[i - 1], va, run[i], va, run[i], vb, run[i - 1], vb,
                    BandLighting.rows(i - 1, i, i, i - 1)))
                start = nextStart
                end = nextEnd
            }
        }
        return listOf(TiledPart(result, stripe))
    }

    private fun inset(s: Station, angle: Double) =
        ring(s, angle, (shapedR(s, angle, FRAME) - .006).coerceAtLeast(.005))
}
