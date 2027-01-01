package net.omori_sunny.create_waterparked.content.parkwork

// The micro version spans five cells. The others are measured in blocks.
internal fun raftReach(span: Int) = if (span == 0) 5 else 2*span+3

/** Transient valve state. Check an empty channel at most five times a
 * second and keep the water on for a short wake behind the last boat.
 * A turn, unload or reload must not reuse a detection from another lane. */
internal class RaftGate {
    private var heading = -1
    private var probeAt = 0L
    private var closeAt = 0L

    fun reset() { heading = -1 }

    inline fun open(now: Long, face: Int, occupied: () -> Boolean): Boolean {
        if (face != heading) {
            heading = face
            probeAt = now
            closeAt = now
        }
        if (now >= probeAt) {
            if (occupied()) {
                closeAt = now+20
                probeAt = now+10
            } else probeAt = now+4
        }
        return now < closeAt
    }
}
