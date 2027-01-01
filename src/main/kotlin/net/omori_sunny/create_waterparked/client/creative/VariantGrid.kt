package net.omori_sunny.create_waterparked.client.creative

/** Coordinates relative to the inventory. The last pixel of the tray directly borders the slot's first pixel. */
class VariantGrid(val sourceX: Int, val sourceY: Int, top: Int, private val size: Int) {
    init { require(size in 2..CAPACITY) }

    val columns = minOf(size, 8)
    val rows = (size + columns - 1) / columns
    // At the minimum 320 × 180 resolution row one has just 39 px above it.
    private val padding = ((sourceY + top - rows * CELL) / 2).coerceIn(1, 3)
    val width = columns * CELL + padding * 2
    val height = rows * CELL + padding * 2
    val x = (sourceX + CELL / 2 - width / 2).coerceIn(8, 8 + 9 * CELL - width)
    val y = sourceY - height

    fun cellX(index: Int) = x + padding + index % columns * CELL
    fun cellY(index: Int) = y + padding + index / columns * CELL
    fun covers(mx: Int, my: Int) = mx in x until x + width && my in y until sourceY
    fun onSource(mx: Int, my: Int) = mx in sourceX until sourceX + CELL && my in sourceY until sourceY + CELL

    fun indexAt(mx: Int, my: Int): Int {
        if (!covers(mx, my)) return -1
        val col = (mx - x - padding).coerceIn(0, CELL * columns - 1) / CELL
        val row = (my - y - padding).coerceIn(0, CELL * rows - 1) / CELL
        return (row * columns + col).takeIf { it < size } ?: -1
    }

    companion object {
        const val CELL = 18
        const val CAPACITY = 16
    }
}
