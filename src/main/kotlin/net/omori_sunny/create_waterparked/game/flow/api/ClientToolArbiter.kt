package net.omori_sunny.create_waterparked.game.flow.api

import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.Vec3

/** Pure input contract. The client router alone commits a winner and manages capture/release.
 * Skip cancelled, off-side, unfocused, menu, spectator, busy and motion-owned input BEFORE picking. */
fun interface ClientToolArbiter {
    enum class Button { USE, ATTACK }
    /** Highest first, for eligible hits at the SAME visible host/depth only. Never bypass an occluder. */
    enum class Priority { CAPTURED_HANDLE, UI_OR_MODE, DEDICATED_TOOL, VALID_COMBO, BUILDING_MATERIAL }

    data class Gesture(
        val seq: Long, val button: Button, val eventHand: InteractionHand, val slot: Int, val stackId: Long,
        val session: Long, val space: FlowSpaceKey.World, val eye: Vec3, val rayEnd: Vec3,
        val vanillaDepth: Double?, val shift: Boolean = false, val ctrl: Boolean = false, val alt: Boolean = false
    ) {
        init { require(eye.finite() && rayEnd.finite() && (vanillaDepth == null || vanillaDepth.isFinite() && vanillaDepth >= 0)) }
    }

    sealed interface Decision {
        data object Pass : Decision
        data class Claim(val action: String) : Decision
        data class Reject(val reason: String) : Decision
        data class Drag(val token: Long) : Decision
    }

    data class Candidate(val owner: String, val priority: Priority, val depth: Double, val decision: Decision) {
        init { require(depth.isFinite() && depth >= 0.0) }
    }

    /** Null means PASS. Preview and press share this resolver, but press uses a fresh ray and hand. */
    fun resolve(gesture: Gesture, candidates: List<Candidate>): Candidate?
}
