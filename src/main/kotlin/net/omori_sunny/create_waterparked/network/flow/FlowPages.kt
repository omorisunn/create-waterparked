package net.omori_sunny.create_waterparked.network.flow

/** Page the encoded bytes, not samples. Even a single component/edge can cross a page boundary. */
object FlowPages {
    const val MAX_BYTES = 47 * 1024
    const val MAX_PAGES = 384
    const val MAX_TOTAL = MAX_BYTES * MAX_PAGES
    fun split(data: ByteArray): List<ByteArray> {
        require(data.size in 1..MAX_TOTAL)
        return List((data.size - 1) / MAX_BYTES + 1) { i ->
            data.copyOfRange(i * MAX_BYTES, minOf(data.size, (i + 1) * MAX_BYTES))
        }
    }
    /** Append complete pages while encoding. Only the final call may leave a short page. */
    internal inline fun read(
        size: Int,
        pages: MutableList<ByteArray> = ArrayList(),
        fill: (ByteArray) -> Unit
    ): List<ByteArray> {
        require(pages.size < MAX_PAGES && (pages.isEmpty() || pages.last().size == MAX_BYTES))
        require(size in 1..(MAX_TOTAL - pages.size * MAX_BYTES))
        repeat((size - 1) / MAX_BYTES + 1) { i ->
            pages.add(ByteArray(minOf(MAX_BYTES, size - i * MAX_BYTES)).also(fill))
        }
        return pages
    }

    class Assembly(val count: Int) {
        init { require(count in 1..MAX_PAGES) }
        private val parts = arrayOfNulls<ByteArray>(count)
        private var received = 0
        var bytes = 0
            private set
        val complete: Boolean get() = received == count

        /** Take ownership of a page and charge only new bytes to the receiver's buffer budget. */
        internal fun offer(index: Int, data: ByteArray, remaining: Int = MAX_TOTAL): Boolean {
            require(index in parts.indices && data.size in 1..MAX_BYTES && (index == parts.lastIndex || data.size == MAX_BYTES))
            val previous = parts[index]
            if (previous != null) {
                require(previous.contentEquals(data))
                return false
            }
            require(data.size <= remaining)
            parts[index] = data
            bytes += data.size
            received++
            return complete
        }

        internal fun pages(): Array<ByteArray> {
            check(complete)
            return Array(count) { parts[it]!! }
        }

        fun accept(index: Int, data: ByteArray): ByteArray? {
            if (!offer(index, data)) return null
            return ByteArray(bytes).also { result -> parts.forEachIndexed { i, part -> part!!.copyInto(result, i * MAX_BYTES) } }
        }
    }
}
