package net.omori_sunny.create_waterparked.client.flywheel

import java.lang.ref.WeakReference
import net.createmod.catnip.data.Couple
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideProfile

/**
 * Exact comparison against the last bake, with reusable storage. Write lengths before
 * variable-size groups, and only retain immutable values. In particular, never retain a
 * block entity, a world, or the mutable sector list inside a weak-keyed render cache.
 */
internal class RenderInputs {
    private var numbers = LongArray(32)
    private var values = arrayOfNulls<Any>(16)
    private var numberCount = 0
    private var valueCount = 0
    private var changed = false
    private var valid = false
    private var revision = 0L
    internal class Handles(owner: Any) {
        val source = WeakReference(owner)
        var stamp: Long? = null
        var first = 0L
        var second = 0L
    }
    private val handles = ArrayList<Handles>(2)
    private var handleCount = 0

    inline fun record(read: RenderInputs.() -> Unit): Long {
        val beforeNumbers = numberCount
        val beforeValues = valueCount
        numberCount = 0
        handleCount = 0
        valueCount = 0
        changed = !valid
        valid = false
        read()
        while (handles.size > handleCount) handles.removeAt(handles.lastIndex)
        if (valueCount < beforeValues) values.fill(null, valueCount, beforeValues)
        if (changed || numberCount != beforeNumbers || valueCount != beforeValues) revision++
        valid = true
        return revision
    }

    fun add(value: Long) {
        if (numberCount == numbers.size) numbers = numbers.copyOf(numbers.size * 2)
        if (numbers[numberCount] != value) changed = true
        numbers[numberCount++] = value
    }

    fun add(value: Int) = add(value.toLong())
    fun add(value: Float) = add(value.toRawBits())
    fun add(value: Boolean) = add(if (value) 1L else 0L)

    fun token(value: Any?) {
        if (valueCount == values.size) values = values.copyOf(values.size * 2)
        if (values[valueCount] != value) changed = true
        values[valueCount++] = value
    }

    // The Coasters revision is shared across dimensions. Recheck changed stamps, but
    // advance our own geometry revision only when this connection's lengths change.
    inline fun handleLengths(owner: Any, stamp: Long, read: () -> Couple<Double>?) {
        val index = handleCount++
        if (index == handles.size) handles += Handles(owner)
        var entry = handles[index]
        if (entry.source.get() !== owner) {
            entry = Handles(owner)
            handles[index] = entry
        }
        if (entry.stamp != stamp) {
            val lengths = read()
            entry.first = lengths?.first?.toRawBits() ?: Double.NaN.toRawBits()
            entry.second = lengths?.second?.toRawBits() ?: Double.NaN.toRawBits()
            entry.stamp = stamp
        }
        add(entry.first)
        add(entry.second)
    }

    fun sectors(config: WaterslideSectorConfig?) {
        add(config?.sectors?.size ?: -1)
        if (config == null) return
        add(config.startAngle)
        for (sector in config.sectors) token(sector)
    }

    fun profile(profile: SlideProfile?) {
        if (profile == null) {
            add(-1)
            return
        }
        add(profile.anchors.size)
        add(profile.transition)
        for (v in profile.anchors) add(v)
        for (v in profile.handles) add(v)
        val inward = profile.inHandles
        add(inward?.size ?: -1)
        if (inward != null) for (v in inward) add(v)
        val modes = profile.modes
        add(modes?.size ?: -1)
        if (modes != null) for (v in modes) add(v.toInt())
    }
}
