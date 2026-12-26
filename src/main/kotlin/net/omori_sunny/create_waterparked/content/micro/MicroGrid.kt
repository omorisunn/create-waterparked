package net.omori_sunny.create_waterparked.content.micro

class MicroGrid {
    private val slots = arrayOfNulls<MicroCell>(27)
    var occupied = 0
        private set
    operator fun get(index: Int) = slots.getOrNull(index)
    fun put(index: Int, word: Int): Boolean {
        if (index !in slots.indices || slots[index] != null || MicroPartDef.fromWord(word) == null) return false
        slots[index] = MicroCell(word)
        occupied = occupied or (1 shl index)
        return true
    }
    fun remove(index: Int): MicroCell? {
        val old = get(index) ?: return null
        slots[index] = null
        occupied = occupied and (1 shl index).inv()
        return old
    }
    inline fun each(action: (Int,MicroCell) -> Unit) {
        var mask = occupied
        while (mask != 0) {
            val i = mask.countTrailingZeroBits()
            action(i, get(i)!!)
            mask = mask and (mask - 1)
        }
    }
    fun parts() = slots.mapNotNull { it?.word }.toIntArray()
    fun water() = slots.mapNotNull { it?.water }.toIntArray()
    fun aux() = slots.filterNotNull().flatMap { listOf(it.phase.ordinal,it.remaining,it.speed,it.manual) }.toIntArray()

    companion object {
        fun restore(mask: Int, parts: IntArray, water: IntArray, aux: IntArray): MicroGrid? {
            val n = mask.countOneBits()
            if (mask ushr 27 != 0 || parts.size != n || water.size != n || aux.size != n*4) return null
            val grid = MicroGrid()
            var k = 0
            for (i in 0..26) {
                if (mask and (1 shl i) == 0) continue
                if (!grid.put(i,parts[k])) return null
                val c = grid[i]!!
                val phase = BucketPhase.entries.getOrNull(aux[4*k]) ?: return null
                if (water[k] !in 0..c.part.capacity || (c.part == MicroPartDef.CREATIVE_PUMP && water[k] != 0) ||
                    aux[4*k+1] !in 0..phase.duration ||
                    aux[4*k+2] !in -36000..0 || aux[4*k+3] !in 0..200 ||
                    (phase != BucketPhase.FILL && c.part != MicroPartDef.TIPPING_BUCKET) ||
                    (aux[4*k+2] != 0 && c.part != MicroPartDef.SPLASH_WHEEL) ||
                    (aux[4*k+3] != 0 && c.part != MicroPartDef.BRASS_PUMP)) return null
                c.water = water[k]; c.phase = phase; c.remaining = aux[4*k+1]
                c.speed = aux[4*k+2]; c.manual = aux[4*k+3]
                k++
            }
            return grid
        }
    }
}
