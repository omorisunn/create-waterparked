package net.omori_sunny.create_waterparked.content.roller

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver
import dev.ryanhcode.sable.platform.SableEventPlatform
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.SubLevel
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.omori_sunny.create_waterparked.CreateWaterparked
import java.util.UUID
import java.util.WeakHashMap

// Each dimension ticks and removes only its own sub-levels.
object RollerLegacyAdoption {
    // Queues contain only IDs and deadlines, never a reference back to their container.
    private val queues = WeakHashMap<ServerSubLevelContainer, RollerAdoptionQueue>()

    internal fun retry(container: ServerSubLevelContainer, id: UUID) {
        queues[container]?.add(id)
    }

    @JvmStatic
    fun register() {
        SableEventPlatform.INSTANCE.onSubLevelContainerReady { _, container ->
            if (container is ServerSubLevelContainer) {
                val queue = RollerAdoptionQueue()
                queues[container] = queue
                container.addObserver(Observer(queue))
            }
        }
    }

    private class Observer(private val pending: RollerAdoptionQueue) : SubLevelObserver {
        override fun onSubLevelAdded(subLevel: SubLevel) {
            if (subLevel is ServerSubLevel) pending.add(subLevel.uniqueId)
        }

        override fun onSubLevelRemoved(subLevel: SubLevel, reason: SubLevelRemovalReason) {
            pending.cancel(subLevel.uniqueId)
            // The shaft can unload with its run. Release its bearing before Sable disposes the scene.
            RollerHingeTilt.forgetRun(subLevel.uniqueId)
        }

        override fun tick(subLevels: SubLevelContainer) {
            if (subLevels !is ServerSubLevelContainer || pending.isEmpty) return
            pending.tick inspect@{ id ->
                val sub = subLevels.getSubLevel(id) as? ServerSubLevel ?: return@inspect Adoption.SKIP
                runCatching { RollerHingeTilt.checkLegacyRun(subLevels.level, sub) }
                    .onFailure { CreateWaterparked.LOGGER.warn("[roller hinge] could not adopt the run {}", id, it) }
                    .getOrDefault(Adoption.SKIP)
            }
        }
    }
}

internal enum class Adoption { SKIP, RETRY, ADOPTED }

// Tags arrive after the add event. Queue only IDs, and bound work per tick instead of dropping arrivals.
internal class RollerAdoptionQueue {
    private val pending = LinkedHashMap<UUID, Long>()
    private var tick = 0L
    val isEmpty: Boolean get() = pending.isEmpty()

    fun add(id: UUID) {
        if (!RollerSubLevelScope.active()) pending.putIfAbsent(id, tick + DELAY)
    }

    fun cancel(id: UUID) {
        pending.remove(id)
    }

    fun tick(check: (UUID) -> Adoption) {
        if (isEmpty || RollerSubLevelScope.active()) return
        val now = tick++
        repeat(CHECKS_PER_TICK) {
            val (id, due) = pending.entries.firstOrNull() ?: return
            if (due > now) return // Every new deadline is appended in order.
            val retry = check(id) == Adoption.RETRY
            // A callback can remove or even reload this ID. Only reschedule the original entry.
            if (pending.remove(id, due) && retry) add(id)
        }
    }

    private companion object {
        const val DELAY = 20L
        const val CHECKS_PER_TICK = 64
    }
}
