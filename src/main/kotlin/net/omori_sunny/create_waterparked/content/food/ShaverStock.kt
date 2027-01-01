package net.omori_sunny.create_waterparked.content.food

/** The machine accepts plain ingredients only. The slot positions are also its hopper slot order. */
internal enum class Flavour(val key: String) {
    BERRY("berry"), GLOW("glow"), MELON("melon")
}

internal enum class ShaverSlot { SNOW, PAPER, FRUIT, OUTPUT }

/** Four turns per serving. Stock remains in the input slots until a whole serving fits. */
internal class ShaverStock {
    private val counts = IntArray(ShaverSlot.entries.size)
    var fruit: Flavour? = null
        private set
    var cone: Flavour? = null
        private set
    var progress = 0.0
        private set

    operator fun get(slot: ShaverSlot) = counts[slot.ordinal]
    val ready get() = this[ShaverSlot.OUTPUT]
    val signal get() = if (ready == 0) 0 else 1 + 14 * ready / LIMIT
    val empty get() = counts.all { it == 0 }
    val complete get() = this[ShaverSlot.SNOW] != 0 && this[ShaverSlot.PAPER] != 0 && fruit != null
    val canWork get() = complete && ready < LIMIT && (cone == null || fruit == cone)

    fun flavour(slot: ShaverSlot) = when (slot) {
        ShaverSlot.FRUIT -> fruit
        ShaverSlot.OUTPUT -> cone
        else -> null
    }

    /** Returns the accepted count. A simulated transfer never binds the fruit slot. */
    fun insert(slot: ShaverSlot, kind: Flavour?, requested: Int, simulate: Boolean): Int {
        if (requested <= 0 || slot == ShaverSlot.OUTPUT) return 0
        if (slot == ShaverSlot.FRUIT) {
            if (kind == null || fruit != null && kind != fruit) return 0
        } else if (kind != null) return 0
        val moved = minOf(requested, LIMIT - this[slot])
        if (!simulate && moved > 0) {
            counts[slot.ordinal] += moved
            if (slot == ShaverSlot.FRUIT) fruit = kind
        }
        return moved
    }

    fun remove(slot: ShaverSlot, requested: Int, simulate: Boolean): Int {
        if (requested <= 0) return 0
        val moved = minOf(requested, this[slot])
        if (!simulate && moved > 0) {
            counts[slot.ordinal] -= moved
            if (this[slot] == 0) {
                if (slot == ShaverSlot.FRUIT) fruit = null
                if (slot == ShaverSlot.OUTPUT) cone = null else progress = 0.0
            }
        }
        return moved
    }

    /** Return true only on a completed serving. A reversed shaft shaves at exactly the same rate. */
    fun advance(rpm: Float): Boolean {
        if (rpm == 0f || !rpm.isFinite() || !canWork) return false
        progress += kotlin.math.abs(rpm.toDouble()).coerceAtMost(CYCLE)
        if (progress < CYCLE) return false
        progress -= CYCLE
        counts[ShaverSlot.SNOW.ordinal]--
        counts[ShaverSlot.PAPER.ordinal]--
        counts[ShaverSlot.FRUIT.ordinal]--
        counts[ShaverSlot.OUTPUT.ordinal]++
        cone = fruit
        if (this[ShaverSlot.FRUIT] == 0) fruit = null
        if (!canWork) progress = 0.0
        return true
    }

    fun restore(snow: Int, paper: Int, pieces: Int, kind: Flavour?, cones: Int, flavour: Flavour?, work: Double) {
        counts[ShaverSlot.SNOW.ordinal] = snow.coerceIn(0, LIMIT)
        counts[ShaverSlot.PAPER.ordinal] = paper.coerceIn(0, LIMIT)
        counts[ShaverSlot.FRUIT.ordinal] = if (kind == null) 0 else pieces.coerceIn(0, LIMIT)
        counts[ShaverSlot.OUTPUT.ordinal] = if (flavour == null) 0 else cones.coerceIn(0, LIMIT)
        fruit = kind.takeIf { this[ShaverSlot.FRUIT] > 0 }
        cone = flavour.takeIf { ready > 0 }
        progress = if (canWork && work >= 0.0 && work < CYCLE) work else 0.0
    }

    companion object {
        const val LIMIT = 16
        const val CYCLE = 4.0 * 60.0 * 20.0
    }
}
