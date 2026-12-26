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
    class Assembly(val count: Int) {
        init { require(count in 1..MAX_PAGES) }
        private val parts = arrayOfNulls<ByteArray>(count)
        private var received = 0
        var bytes = 0
            private set
        fun accept(index: Int, data: ByteArray): ByteArray? {
            require(index in parts.indices && data.size in 1..MAX_BYTES && (index == parts.lastIndex || data.size == MAX_BYTES))
            val previous = parts[index]
            if (previous != null) { require(previous.contentEquals(data)); return null }
            parts[index] = data
            bytes += data.size
            if (++received < count) return null
            return ByteArray(bytes).also { result -> parts.forEachIndexed { i, part -> part!!.copyInto(result, i * MAX_BYTES) } }
        }
    }
}
