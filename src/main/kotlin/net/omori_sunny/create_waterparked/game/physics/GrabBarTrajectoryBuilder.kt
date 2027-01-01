package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.grab_bar.GrabBarAttachment
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

// single worker warming the grab bar trajectory build off the server thread
object GrabBarTrajectoryBuilder {

    private const val RUNNING_TIMEOUT_NANOS = 5_000_000_000L

    private val trajectoryExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Create-Waterparked-GrabBarTraj").apply { isDaemon = true }
    }
    private val trajectoryRunning = ConcurrentHashMap<String, Long>()
    fun clear() = trajectoryRunning.clear()

    internal fun unload(level: ServerLevel) {
        val prefix = level.dimension().location().toString() + "|"
        trajectoryRunning.keys.removeIf { it.startsWith(prefix) }
    }

    private fun keyOf(level: ServerLevel, sabPos: BlockPos): String =
        level.dimension().location().toString() + "|" + sabPos.asLong()

    // the caller prepares the immutable input on the server thread and passes the pure step
    fun request(
        level: ServerLevel,
        sabPos: BlockPos,
        signature: String,
        step: () -> SlideTrajectory?
    ): Boolean {
        val key = keyOf(level, sabPos)
        val host = level.getBlockEntity(sabPos) as? SlideAttachmentBlockEntity ?: return false
        val rev = host.bindingRev
        val started = System.nanoTime()
        if (!acquire(key, started)) return false
        fun finish(result: SlideTrajectory?) {
            if (trajectoryRunning[key] != started || level.server.getLevel(level.dimension()) !== level ||
                !level.isLoaded(sabPos) || host.isRemoved ||
                level.getBlockEntity(sabPos) !== host || host.bindingRev != rev) return
            val bar = host.attachment() as? GrabBarAttachment ?: return
            bar.workerFinished(level, host, signature, result?.takeIf { System.nanoTime() - started < RUNNING_TIMEOUT_NANOS })
        }

        trajectoryExecutor.execute {
            try {
                val trajectory = step()
                val calcMs = (System.nanoTime() - started) / 1_000_000.0
                CreateWaterparked.LOGGER.debug(
                    "[GrabBarPerf] warmUpSamples={} trajMs={}", trajectory?.samples?.size ?: 0, calcMs
                )
                level.server.execute {
                    try {
                        finish(trajectory)
                    } catch (e: Exception) {
                        CreateWaterparked.LOGGER.error("Grab bar warm up failed at {}", sabPos, e)
                    } finally {
                        trajectoryRunning.remove(key, started)
                    }
                }
            } catch (e: Exception) {
                CreateWaterparked.LOGGER.error("Grab bar trajectory worker failed at {}", sabPos, e)
                level.server.execute {
                    try {
                        finish(null)
                    } finally {
                        trajectoryRunning.remove(key, started)
                    }
                }
            }
        }
        return true
    }

    // a run whose apply task never executes must not reserve the bar forever
    private fun acquire(key: String, started: Long): Boolean {
        while (true) {
            val previous = trajectoryRunning[key]
            if (previous == null) {
                if (trajectoryRunning.putIfAbsent(key, started) == null) return true
                continue
            }
            if (started - previous < RUNNING_TIMEOUT_NANOS) return false
            if (trajectoryRunning.replace(key, previous, started)) return true
        }
    }

}
