package net.omori_sunny.create_waterparked.client

import com.mojang.logging.LogUtils
import io.netty.buffer.Unpooled
import net.minecraft.Util
import net.minecraft.core.RegistryAccess
import net.minecraft.network.RegistryFriendlyByteBuf
import net.neoforged.neoforge.network.connection.ConnectionType
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.network.ReplayCarrier
import net.omori_sunny.create_waterparked.network.SlideReplayFrame
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlin.math.abs

/** A trim changes the packet envelope's time but leaves the payload's clock
 * untouched. In particular, the editor can put an entire earlier ride at 0.
 * Use the envelope to seek, and the original clock only to detect cuts. */
internal class ReplayEyeTimeline private constructor(private val keys: List<Key>, private val through: Int) {
    private class Key(val time: Int, val frame: SlideReplayFrame)

    // Null inside the index can mean a release, preroll or a different rider.
    // Only fall back to live packets when the file itself was not indexed.
    fun covers(time: Int) = keys.isNotEmpty() && time in 0..through

    fun sample(id: UUID, time: Int, portals: (() -> List<PortalTransform>)? = null): SlideReplayFrame? {
        val result = keys.binarySearchBy(time) { it.time }
        val i = if (result >= 0) result else -result - 2
        val key = keys.getOrNull(i) ?: return null
        val a = key.frame
        if (!a.active || a.rider != id) return null
        val age = time - key.time
        if (age == 0) return a
        val next = keys.getOrNull(i + 1)
        if (next == null) return a.takeIf { age <= 300 }
        val b = next.frame
        val span = next.time - key.time
        val cut = abs((b.ms - a.ms).toLong() - span) > 50
        // Collect portal frames on the render thread only for a possible discontinuity.
        val distance = a.eye.distanceToSqr(b.eye)
        val limit = .45 + .085 * span
        if (portals != null && !cut && b.active && b.rider == id && span <= 150 &&
            distance >= minOf(64.0, limit * limit)) {
            ReplayPortal.sample(a, b, span, age, portals())?.let { return it }
        }
        // Never pan through a portal, an edit, a release or a long pause.
        // A slow rendering client can still provide two useful neighbours.
        if (cut || span > 300 || !b.active || b.rider != id ||
            distance >= maxOf(64.0, .08 * span * .08 * span)) {
            val hold = if (!cut && a.fov > 0f && span <= 4000) span else 300
            return a.takeIf { age <= hold }
        }
        return interpolateReplayEye(a, b, age.toFloat() / span)
    }

    companion object {
        // 1.21.1 clientbound play CustomPayload. The channel and exact wire
        // lengths must match too. All other packet bodies are skipped.
        private const val PAYLOAD = 0x19
        private val channel = SlideReplayFrame.TYPE.id.toString().toByteArray(Charsets.US_ASCII)
        private val sizes = (2 + channel.size + 16 + 1 + 36)..(2 + channel.size + 16 + 5 + 41)
        private const val MAX_BYTES = 2L shl 30
        private const val MAX_KEYS = 100_000

        fun read(stream: InputStream, cancelled: () -> Boolean = { false }): ReplayEyeTimeline {
            val input = DataInputStream(stream.buffered(64 * 1024))
            val keys = ArrayList<Key>()
            val bytes = ByteArray(sizes.last + ReplayCarrier.BYTES)
            val packet = RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(bytes), RegistryAccess.EMPTY, ConnectionType.NEOFORGE)
            var remaining = MAX_BYTES
            var through = -1
            try {
                while (remaining >= 8 && keys.size < MAX_KEYS && !cancelled()) {
                    val time = try { input.readInt() } catch (_: EOFException) {
                        through = Int.MAX_VALUE
                        break
                    }
                    val size = input.readInt()
                    remaining -= 8L + size
                    if (time == -1 && size == -1) {
                        through = Int.MAX_VALUE
                        break
                    }
                    if (time < 0 || size !in 1..(8 shl 20) || remaining < 0) break
                    through = time
                    if (size !in sizes && size - ReplayCarrier.BYTES !in sizes) {
                        input.skipNBytes(size.toLong())
                        continue
                    }
                    input.readFully(bytes, 0, size)
                    if (bytes[0].toInt() != PAYLOAD || bytes[1].toInt() != channel.size ||
                        !channel.indices.all { bytes[it + 2] == channel[it] }) continue
                    packet.setIndex(2 + channel.size, size)
                    val frame = try {
                        SlideReplayFrame.CODEC.decode(packet)
                    } catch (_: RuntimeException) {
                        continue
                    }
                    if (packet.isReadable || !frame.valid()) continue
                    val previous = keys.lastOrNull()
                    if (previous != null && time < previous.time) continue
                    // Last write wins, including a stop packet at the trim point.
                    if (previous?.time == time) keys.removeLast()
                    keys.add(Key(time, frame))
                }
            } finally {
                packet.release()
            }
            return ReplayEyeTimeline(keys, through)
        }
    }
}

/** One independent, cancellable read for the current local replay. Rewinds
 * recreate the client level, but keep the same replay handler. */
internal class ReplayEyeReader(val owner: Any) {
    @Volatile private var cancelled = false
    @Volatile var timeline: ReplayEyeTimeline? = null
        private set

    init {
        ReplayBridge.openRecording(owner)?.let { input ->
            Util.nonCriticalIoPool().execute {
                try {
                    input.use { timeline = ReplayEyeTimeline.read(it) { cancelled } }
                } catch (e: IOException) {
                    if (!cancelled) LogUtils.getLogger().debug("Replay eye stream closed", e)
                }
            }
        }
    }

    fun cancel() { cancelled = true }
}
