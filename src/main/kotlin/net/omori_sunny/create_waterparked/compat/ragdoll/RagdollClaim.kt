package net.omori_sunny.create_waterparked.compat.ragdoll

import java.util.UUID

internal enum class Mount { PENDING, SEATED, LOST }

private const val MOUNT_WINDOW = 10

/** The public active lookup is empty until flush. Keep each Start's final cancellation independent. */
internal class LaunchReservations {
    private class Start(val tick: Int, val cancelled: () -> Boolean)
    private val starts = HashMap<UUID, MutableList<Start>>()

    fun observe(player: UUID, tick: Int, cancelled: () -> Boolean) {
        starts.getOrPut(player) { ArrayList() }.add(Start(tick, cancelled))
    }

    fun blocks(player: UUID, tick: Int) = starts[player]?.any {
        tick - it.tick in 0..MOUNT_WINDOW && !it.cancelled()
    } == true

    fun prune(tick: Int) {
        starts.values.removeIf { events ->
            events.removeIf { tick - it.tick !in 0..MOUNT_WINDOW || it.cancelled() }
            events.isEmpty()
        }
    }
}

internal inline fun permitsLaunch(inSlide: Boolean, ragdolls: Boolean, creative: Boolean,
                                  reactions: () -> Boolean, affectCreative: () -> Boolean) =
    ragdolls && (inSlide || reactions() && (!creative || affectCreative()))

internal fun ordinaryAfterRefusal(enabled: Boolean, cancelled: Boolean, occupied: Boolean, uncertain: Boolean) =
    !uncertain && !occupied && (!enabled || cancelled)

/** 0.7.5 sets the player and marked flag only when the physics queue flushes. */
internal fun registryMount(root: Any, id: UUID, player: UUID, active: Any?, owner: UUID?, linked: UUID?,
                           marked: Boolean, expiring: Boolean, torso: Boolean): Mount = when {
    !torso || linked != id || expiring -> Mount.LOST
    !marked && active == null && owner == null -> Mount.PENDING
    marked && active === root && owner == player -> Mount.SEATED
    else -> Mount.LOST
}

/** A pending launch consumes a slot, not permission to steer or release. Never adopt a replacement. */
internal class RagdollClaim<R : Any, S : Any>(val root: R, val id: UUID, private val launched: Int) {
    private var state = Mount.PENDING
    private var closed = false
    var seat: S? = null
        private set

    // A timeout loses steering permission, but can still retire our own untouched queue entry once.
    fun mayAbandon(found: Any?, rootId: UUID, registered: Mount, occupied: Boolean) = !closed && seat == null &&
        found === root && rootId == id && registered == Mount.PENDING && !occupied

    fun update(now: Int, found: Any?, rootId: UUID, vehicle: S?, registered: Mount, matches: (S) -> Boolean): Mount {
        state = when {
            state == Mount.LOST || found !== root || rootId != id || registered == Mount.LOST -> Mount.LOST
            state == Mount.PENDING && now - launched !in 0..MOUNT_WINDOW -> Mount.LOST
            seat != null && vehicle !== seat || vehicle != null && !matches(vehicle) -> Mount.LOST
            registered == Mount.SEATED && vehicle != null -> Mount.SEATED
            registered == Mount.SEATED || state == Mount.SEATED -> Mount.LOST
            else -> Mount.PENDING
        }
        if (state != Mount.LOST && vehicle != null) seat = vehicle
        return state
    }

    fun close(release: () -> Unit = {}) {
        val owned = state == Mount.SEATED
        closed = true
        state = Mount.LOST // upstream may synchronously dismount and post End
        if (owned) release()
    }
}
