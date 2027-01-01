package net.omori_sunny.create_waterparked.client

import com.mojang.logging.LogUtils
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.neoforged.fml.ModList
import java.io.InputStream

/**
 * Optional client-side bridge to ReForgedPlay. Use its public recorder and
 * sender and replay file. A saved packet is local to the .mcpr and never sent to a peer.
 * Resolving lazily keeps normal clients independent of the replay JAR.
 */
object ReplayBridge {
    private val logger = LogUtils.getLogger()
    private class Api {
        val recording = Class.forName("com.replaymod.recording.ReplayModRecording").getField("instance")
        val connection = recording.type.getMethod("getConnectionEventHandler")
        val listener = connection.returnType.getMethod("getPacketListener")
        val save = listener.returnType.getMethod("save", Packet::class.java)
        val duration = listener.returnType.getMethod("getCurrentDuration")
        val replay = Class.forName("com.replaymod.replay.ReplayModReplay").getField("instance")
        val handler = replay.type.getMethod("getReplayHandler")
        val sender = handler.returnType.getMethod("getReplaySender")
        val time = sender.returnType.getMethod("currentTimeStamp")
    }

    private var failed = false
    private var api: Api? = null
    private val installed by lazy {
        val mods = ModList.get()
        mods.isLoaded("reforgedplaymod") || mods.isLoaded("replaymod")
    }

    private fun unavailable(e: Throwable) {
        failed = true
        logger.warn("Waterparked cannot access the optional replay recorder. Normal play remains available.", e)
    }

    private inline fun <T> access(call: (Api) -> T?): T? {
        if (failed || !installed) return null
        return try {
            call(api ?: Api().also { api = it })
        } catch (e: Exception) {
            unavailable(e)
            null
        } catch (e: LinkageError) {
            unavailable(e)
            null
        }
    }

    /** An opaque token. A new recording, even in the same world, gets a new token. */
    @JvmStatic fun recorder(): Any? = access { a ->
        val recording = a.recording.get(null) ?: return@access null
        val handler = a.connection.invoke(recording) ?: return@access null
        a.listener.invoke(handler)
    }

    @JvmStatic fun duration(recorder: Any): Int = access { a ->
        (a.duration.invoke(recorder) as Number).toInt()
    } ?: -1

    @JvmStatic fun save(recorder: Any, payload: CustomPacketPayload) {
        access { a -> a.save.invoke(recorder, ClientboundCustomPayloadPacket(payload)) }
    }

    internal fun playback(): Any? = access { a ->
        val replay = a.replay.get(null) ?: return@access null
        a.handler.invoke(replay)
    }

    /** The open replay supplies its own stream. Never reopen the user's path or
     * seek the sender's stream. Older bridges can still deliver live packets. */
    internal fun openRecording(handler: Any): InputStream? = try {
        val file = handler.javaClass.getMethod("getReplayFile")
        val get = file.returnType.getMethod("get", String::class.java)
        val entry = get.invoke(file.invoke(handler), "recording.tmcpr")
        get.returnType.getMethod("orNull").invoke(entry) as? InputStream
    } catch (e: ReflectiveOperationException) {
        logger.debug("Replay file API unavailable, using streamed camera packets", e)
        null
    } catch (_: LinkageError) {
        null
    }

    /** Includes seeks, paused preview frames and fixed-time video exports. */
    @JvmStatic fun timestamp(): Int = playback()?.let { timestamp(it) } ?: -1

    internal fun timestamp(handler: Any): Int = access { a ->
        val sender = a.sender.invoke(handler) ?: return@access null
        (a.time.invoke(sender) as Number).toInt()
    } ?: -1
}
