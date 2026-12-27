package net.omori_sunny.create_waterparked.client.parkwork

import net.omori_sunny.create_waterparked.client.parkwork.BasinGeometry.Side.*

/** North-facing, cell-local pixels. Edges and shut valves use the same local bits as SpillwayLayout. */
internal class BasinGeometry(val drain: Boolean, val root: Boolean, val x0: Int, val x1: Int, val z0: Int, val z1: Int,
                             val edges: Int, val caps: Int) {
    enum class Side(val bit: Int = 0) { DOWN, UP, WEST(1), EAST(2), NORTH(4), SOUTH(8) }

    // The 64 px enamel atlas is a 4x4 grid of 16 px islands. Each face samples one texel per pixel.
    enum class Paint {
        TILE, FLOW, SUMP, SOCKET,
        SIDE, SHUT, INNER, STOP,
        CASING, BASE, RIM, LATCH,
        GRATE, IRON, BRASS, BRONZE
    }

    data class Face(val side: Side, val paint: Paint, val x0: Int, val y0: Int, val z0: Int,
                    val x1: Int, val y1: Int, val z1: Int) {
        fun uv(): FloatArray {
            val u = 16 * (paint.ordinal % 4)
            val v = 16 * (paint.ordinal / 4)
            fun crop(l: Int, t: Int, r: Int, b: Int) = floatArrayOf((u+l)/4f, (v+t)/4f, (u+r)/4f, (v+b)/4f)
            return when (side) {
                UP -> crop(x0, z0, x1, z1)
                DOWN -> crop(x0, 16-z1, x1, 16-z0)
                NORTH -> crop(16-x1, 16-y1, 16-x0, 16-y0)
                SOUTH -> crop(x0, 16-y1, x1, 16-y0)
                WEST -> crop(z0, 16-y1, z1, 16-y0)
                EAST -> crop(16-z1, 16-y1, 16-z0, 16-y0)
            }
        }
    }

    fun faces(): List<Face> = buildList {
        fun edge(side: Side) = edges and side.bit != 0
        val left = x0 + if (edge(WEST)) 2 else 0
        val right = x1 - if (edge(EAST)) 2 else 0
        val front = z0 + if (edge(NORTH)) 2 else 0
        val back = z1 - if (edge(SOUTH)) 2 else 0
        val floor = when { !root -> Paint.TILE; drain -> Paint.SUMP; else -> Paint.FLOW }
        add(Face(UP, floor, left, 4, front, right, 4, back))
        add(Face(DOWN, if (drain && !root) Paint.BASE else Paint.SOCKET, x0, 0, z0, x1, 0, z1))

        // Bars repeat every half block, including the narrow slices of a two-block drain and its preview.
        val bars = if (!drain) emptyList() else buildList {
            for (x in x0 until x1 step 8) {
                if (x + 1 >= left) add(x+1 to x+2)
                add(x+3 to x+5)
                if (x + 7 <= right) add(x+6 to x+7)
            }
        }
        val brace = drain && z1-z0 == 16
        fun gaps(emit: (Int, Int) -> Unit) {
            var start = left
            for ((a, b) in bars) { emit(start, a); start = b }
            emit(start, right)
        }

        for (side in listOf(NORTH, SOUTH, WEST, EAST)) {
            if (!edge(side)) continue
            val shut = !drain && caps and side.bit != 0
            val outside = when { drain -> Paint.CASING; shut -> Paint.SHUT; else -> Paint.SIDE }
            val rim = if (shut) Paint.LATCH else Paint.RIM
            val inside = if (shut) Paint.STOP else Paint.INNER
            if (side == NORTH || side == SOUTH) {
                val outer = if (side == NORTH) z0 else z1
                val inner = if (side == NORTH) front else back
                add(Face(side, outside, x0, 0, outer, x1, 16, outer))
                add(Face(UP, rim, x0, 16, minOf(outer, inner), x1, 16, maxOf(outer, inner)))
                fun lining(a: Int, b: Int, y: Int, top: Int) =
                    add(Face(if (side == NORTH) SOUTH else NORTH, inside, a, y, inner, b, top, inner))
                lining(left, right, 4, if (drain) 13 else 16)
                if (drain) {
                    gaps { a, b -> lining(a, b, 13, 15) }
                    lining(left, right, 15, 16)
                }
            } else {
                val outer = if (side == WEST) x0 else x1
                val inner = if (side == WEST) left else right
                add(Face(side, outside, outer, 0, z0, outer, 16, z1))
                add(Face(UP, rim, minOf(outer, inner), 16, front, maxOf(outer, inner), 16, back))
                fun lining(a: Int, b: Int, y: Int, top: Int) =
                    add(Face(if (side == WEST) EAST else WEST, inside, inner, y, a, inner, top, b))
                lining(front, back, 4, if (brace) 12 else 16)
                if (brace) {
                    lining(front, 5, 12, 13); lining(7, back, 12, 13)
                    lining(front, back, 13, 16)
                }
            }
        }

        for ((a, b) in bars) {
            add(Face(UP, Paint.GRATE, a, 15, front, b, 15, back))
            add(Face(WEST, Paint.IRON, a, 13, front, a, 15, back))
            add(Face(EAST, Paint.IRON, b, 13, front, b, 15, back))
            add(Face(DOWN, Paint.IRON, a, 13, front, b, 13, if (brace) 5 else back))
            if (brace) add(Face(DOWN, Paint.IRON, a, 13, 7, b, 13, back))
        }
        if (brace) {
            gaps { a, b -> add(Face(UP, Paint.BRASS, a, 13, 5, b, 13, 7)) }
            add(Face(NORTH, Paint.BRONZE, left, 12, 5, right, 13, 5))
            add(Face(SOUTH, Paint.BRONZE, left, 12, 7, right, 13, 7))
            add(Face(DOWN, Paint.BRONZE, left, 12, 5, right, 12, 7))
        }
    }
}
