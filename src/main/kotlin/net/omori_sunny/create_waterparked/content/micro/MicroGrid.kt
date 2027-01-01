package net.omori_sunny.create_waterparked.content.micro

import net.omori_sunny.create_waterparked.content.parkwork.SweeperJet
import net.omori_sunny.create_waterparked.content.parkwork.CurtainControl
import net.omori_sunny.create_waterparked.content.parkwork.LiftPlatform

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

    // Save in increasing slot order, matching restore() even in sparse grids.
    private inline fun values(read: (MicroCell) -> Int): IntArray {
        val out = IntArray(occupied.countOneBits())
        var k = 0
        each { _,c -> out[k++] = read(c) }
        return out
    }

    fun parts() = values { it.word }
    fun water() = values { it.water }
    fun aux(): IntArray {
        val out = IntArray(4*occupied.countOneBits())
        var k = 0
        each { _,c ->
            out[k++] = c.phase.ordinal
            out[k++] = c.remaining
            out[k++] = c.speed
            // Part-specific control state. Only the pump owns a manual timer.
            out[k++] = if (c.part == MicroPartDef.BRASS_PUMP) c.manual else c.control
        }
        return out
    }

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
                    (phase != BucketPhase.FILL && c.part != MicroPartDef.TIPPING_BUCKET &&
                        !(c.part.fixture?.metered == true && c.wave == null && phase == BucketPhase.DUMP &&
                            water[k] > 0 && aux[4*k+1] in 1..phase.duration)) ||
                    (aux[4*k+2] != 0 && c.part != MicroPartDef.SPLASH_WHEEL)) return null
                c.water = water[k]; c.phase = phase; c.remaining = aux[4*k+1]
                c.speed = aux[4*k+2]
                val control = aux[4*k+3]
                when (c.part) {
                    MicroPartDef.BRASS_PUMP -> c.manual = control
                    MicroPartDef.ROCKING_TROUGH -> if (control <= 1) c.control = control else return null
                    MicroPartDef.LIFT_PLATFORM -> {
                        if (control >= LiftPlatform.RELEASE || control % 2 != 0 ||
                            (phase == BucketPhase.DUMP && (control != c.remaining ||
                                c.water*LiftPlatform.TRAVEL != control*c.part.capacity)) ||
                            (phase == BucketPhase.FILL && (c.remaining != 0 ||
                                control != 0 && c.water != c.part.capacity))) return null
                        c.control = control
                    }
                    MicroPartDef.WATER_CANNON -> {
                        if (control > 1 || phase == BucketPhase.FILL && control != 0) return null
                        if (phase == BucketPhase.DUMP && (c.remaining%2 != 0 ||
                            c.water*phase.duration != c.remaining*c.part.capacity)) return null
                        c.control = control
                    }
                    MicroPartDef.SWEEPER_JET -> {
                        if (control >= SweeperJet.TURN || control % 2 != 0 || c.remaining != 0) return null
                        c.control = control
                    }
                    MicroPartDef.TIMED_CURTAIN -> {
                        if (control > CurtainControl.LIMIT+1 ||
                            control != 0 && (c.water != c.part.capacity || c.phase != BucketPhase.FILL)) return null
                        c.control = control
                    }
                    else -> if (control != 0) return null
                }
                k++
            }
            return grid
        }
    }
}
