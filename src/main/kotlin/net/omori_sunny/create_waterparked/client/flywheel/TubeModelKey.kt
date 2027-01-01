package net.omori_sunny.create_waterparked.client.flywheel

import it.unimi.dsi.fastutil.ints.IntArrayList
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideProfile

/**
 * Retain the 1/512 profile bins used by SlideProfile.contentSignature. Capture the
 * bins, never the editable float array. Hash collisions still compare every bin.
 */
internal class TubeProfileKey(profile: FloatArray) {
    private val bins = IntArray(profile.size) { (profile[it] * 512f).toInt() }
    private val hash = bins.contentHashCode()

    fun matches(profile: FloatArray): Boolean {
        if (profile.size != bins.size) return false
        for (i in profile.indices) if (bins[i] != (profile[i] * 512f).toInt()) return false
        return true
    }

    override fun hashCode() = hash
    override fun equals(other: Any?) = this === other ||
        other is TubeProfileKey && hash == other.hash && bins.contentEquals(other.bins)
}

/** The ordered sector list is mutable on the editor. Its individual elements are immutable. */
internal data class TubeModelKey(
    val scale: Float,
    val connected: Boolean,
    val thickness: Float,
    val border: Int,
    val radius: Float,
    val startAngle: Float,
    val sectors: List<WaterslideSector>,
    val profile: TubeProfileKey?,
    val wall: TubeWallProfile? = null,
    val caps: List<TubeRims.Cut>? = null
) {
    constructor(
        config: WaterslideSectorConfig, radius: Float, profile: FloatArray?,
        scale: Float, connected: Boolean, thickness: Float, border: Int, wall: TubeWallProfile? = null
    ) : this(scale, connected, thickness, border, radius, config.startAngle,
        java.util.List.copyOf(config.sectors), profile?.let(::TubeProfileKey), wall)
}

/** An interpolated tube needs both end rings. Two opposite tapers can have
 * identical midpoints, and quantising a shared end independently opens cracks.
 * Keep exact immutable endpoints for positions, separate from the UV key. */
internal class TubeWallProfile private constructor(a: FloatArray, b: FloatArray) {
    private val start = a.copyOf()
    private val end = if (a === b || a.contentEquals(b)) start else b.copyOf()
    private val hash = 31*start.contentHashCode()+end.contentHashCode()

    fun multiplier(angle: Float, t: Float) = if (start === end) SlideProfile.multiplierAt(start,angle)
        else SlideProfile.blendedMultiplierAt(start,end,t,angle)

    fun matches(a: FloatArray?, b: FloatArray?) =
        start.contentEquals(a ?: b) && end.contentEquals(b ?: a)

    override fun hashCode() = hash
    override fun equals(other: Any?) = this === other ||
        other is TubeWallProfile && hash == other.hash && matches(other.start,other.end)

    companion object {
        fun of(a: FloatArray?, b: FloatArray?): TubeWallProfile? {
            val start = a ?: b ?: return null
            return TubeWallProfile(start,b ?: start)
        }
    }
}

/** Both static and moving slides batch equal sweeps in first-seen order. */
internal fun tubeShapeGroups(frames: List<WaterslideTubeMesh.TubeSegmentFrame>): Map<TubeWallProfile?, IntArrayList> {
    val groups = LinkedHashMap<TubeWallProfile?, IntArrayList>()
    var previous: TubeWallProfile? = null
    var current: IntArrayList? = null
    for (i in frames.indices) {
        val a = frames[i].prevProfile
        val b = frames[i].currProfile
        if (current == null || !(previous?.matches(a,b) ?: (a == null && b == null))) {
            previous = TubeWallProfile.of(a,b)
            current = groups.getOrPut(previous) { IntArrayList() }
        }
        current.add(i)
    }
    return groups
}
