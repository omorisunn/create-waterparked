package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs

/** Exercise the adapter with the player API alone and with Reactions. */
object RagdollCompatTest {
    class Pose(val limbs: String?, val yaw: Float)
    class Session
    object AsyncOnly {
        @JvmStatic fun launch(p: String, v: Double, options: Boolean): Session = error("async: $p $v $options")
    }
    object Api {
        var calls = 0
        @JvmStatic fun launch(p: String, v: Double, options: Boolean, pose: Pose): Session? {
            calls++
            check(v == 20.0 && options && pose.limbs == null && pose.yaw == 17f)
            return when (p) { "cancel" -> null; "throw" -> error("rejected"); else -> Session() }
        }
    }

    private fun reservations() {
        val a = UUID(0, 1)
        val b = UUID(0, 2)
        val slots = LaunchReservations()
        var cancelled = false
        slots.observe(a, 70) { cancelled }
        check(slots.blocks(a, 70) && !slots.blocks(b, 70))
        cancelled = true // cancel at a later event priority
        check(!slots.blocks(a, 70))
        slots.observe(a, 70) { false }
        slots.observe(a, 71) { true } // a nested cancellation cannot undo a previous launch
        slots.prune(80)
        check(slots.blocks(a, 80))
        slots.prune(81)
        check(!slots.blocks(a, 81))
        slots.observe(a, 82) { true }
        slots.observe(b, 82) { false }
        slots.prune(82)
        check(!slots.blocks(a, 82) && slots.blocks(b, 82)) // interrupt only the externally claimed player
        for (bits in 0..15) {
            val reactions = bits and 1 != 0
            val ragdolls = bits and 2 != 0
            val creative = bits and 4 != 0
            val affectCreative = bits and 8 != 0
            check(permitsLaunch(false, ragdolls, creative, { reactions }, { affectCreative }) == (bits in listOf(3, 11, 15)))
            check(permitsLaunch(true, ragdolls, creative, { error("reaction policy") }, { error("automatic creative policy") }) == ragdolls)
        }
        for (enabled in listOf(true, false)) for (cancel in listOf(true, false)) {
            check(ordinaryAfterRefusal(enabled, cancel, false, false) == (!enabled || cancel))
            check(!ordinaryAfterRefusal(enabled, cancel, true, false)) // external reservation, even on cooldown
            check(!ordinaryAfterRefusal(enabled, cancel, false, true)) // uncertain exception
        }
    }

    private fun launchSpeed() {
        for (carrier in listOf(-3.0, .0, 3.0)) {
            val world = Vec3(carrier + 3.0, .0, .0)
            val input = LaunchAdapter.DEFERRED_075.input(world)
            check(abs(input.x * .4 - carrier - 3.0) < 1e-8)
            check(LaunchAdapter.TAGGED_081.input(world) == input)
            check(LaunchAdapter.TAGGED.input(world) == world)
        }
        val limit = Vec3(45.0, 60.0, .0)
        check(LaunchAdapter.DEFERRED_075.allowed(limit, 30.0))
        check(!LaunchAdapter.DEFERRED_075.allowed(limit, 29.9))
        check(LaunchAdapter.TAGGED_081.allowed(limit, 30.0))
        check(!LaunchAdapter.TAGGED_081.allowed(limit, 29.9))
        check(!LaunchAdapter.TAGGED.allowed(limit, 30.0))
        check(!LaunchAdapter.DEFERRED_075.allowed(Vec3(Double.NaN, .0, .0), 30.0))
    }

    private fun delayedMount() {
        // Identity, not equals(): a reloaded plot or replacement seat can carry the same IDs.
        data class Ref(val id: UUID)
        val player = UUID(0, 1)
        val root = Ref(UUID(0, 2))
        val seat = Ref(UUID(0, 3))
        fun claim() = RagdollClaim<Ref, Ref>(root, root.id, 50)
        fun registration(active: Ref? = root, owner: UUID? = player, linked: UUID? = root.id,
                         marked: Boolean = true, expiring: Boolean = false, torso: Boolean = true) =
            registryMount(root, root.id, player, active, owner, linked, marked, expiring, torso)
        val waiting = registration(null, null, marked = false)
        check(waiting == Mount.PENDING)
        check(registration() == Mount.SEATED)
        check(registration(root.copy()) == Mount.LOST)
        check(registration(owner = seat.id) == Mount.LOST)
        check(registration(linked = seat.id) == Mount.LOST)
        check(registration(torso = false) == Mount.LOST)
        check(registration(expiring = true) == Mount.LOST)
        check(registration(marked = false) == Mount.LOST)
        check(registration(owner = null) == Mount.LOST)
        check(registration(active = null) == Mount.LOST)
        val queued = claim()
        check(queued.mayAbandon(root, root.id, waiting, false))
        check(!queued.mayAbandon(root, root.id, waiting, true)) // seat creation in progress
        check(!queued.mayAbandon(root.copy(), root.id, waiting, false))
        check(!queued.mayAbandon(root, player, waiting, false))
        check(!queued.mayAbandon(root, root.id, registration(), false))
        check(!queued.mayAbandon(root, root.id, registration(owner = seat.id), false))
        fun RagdollClaim<Ref, Ref>.observe(time: Int = 51, vehicle: Ref? = seat, registered: Mount = registration(),
                                          found: Ref? = root, id: UUID = root.id, valid: Boolean = true) =
            update(time, found, id, vehicle, registered) { valid }
        val delayed = claim()
        for (tick in 50..59) check(delayed.observe(tick, null, waiting) == Mount.PENDING)
        check(delayed.observe(60) == Mount.SEATED)
        check(delayed.observe(120) == Mount.SEATED) // deadline applies only to a pending seat
        check(delayed.observe(121, seat.copy()) == Mount.LOST)
        check(delayed.observe(122) == Mount.LOST)
        val timeout = claim()
        check(timeout.observe(61, null, waiting) == Mount.LOST)
        check(timeout.mayAbandon(root, root.id, waiting, false))
        timeout.close()
        check(!timeout.mayAbandon(root, root.id, waiting, false))
        val changedToBoat = claim()
        check(changedToBoat.observe(52, seat.copy(), waiting, valid = false) == Mount.LOST)
        check(changedToBoat.mayAbandon(root, root.id, waiting, false))
        check(!changedToBoat.mayAbandon(root, root.id, registration(active = root.copy()), false))
        check(claim().observe(61) == Mount.LOST)
        check(claim().observe(found = root.copy()) == Mount.LOST)
        check(claim().observe(id = player) == Mount.LOST)
        check(claim().observe(valid = false) == Mount.LOST)
        // Registration is last in flush(). An absent seat at that point is a failed mount, not a new reservation.
        val missed = claim()
        check(missed.observe(vehicle = null) == Mount.LOST)
        check(missed.observe(52, seat.copy()) == Mount.LOST)
        val unregistered = claim()
        check(unregistered.observe(51, seat, waiting) == Mount.PENDING)
        check(!unregistered.mayAbandon(root, root.id, waiting, false))
        check(unregistered.observe(52, seat.copy()) == Mount.LOST)
        val dismounted = claim()
        check(dismounted.observe() == Mount.SEATED)
        check(dismounted.observe(vehicle = null) == Mount.LOST)
        val replaced = claim()
        check(replaced.observe() == Mount.SEATED)
        check(replaced.observe(registered = registration(root.copy())) == Mount.LOST)
        val cancelled = claim()
        cancelled.close { error("unseated cancellation released a body") }
        check(cancelled.observe() == Mount.LOST)
        replaced.close { error("replacement released") }
        val owned = claim()
        check(owned.observe() == Mount.SEATED)
        var releases = 0
        owned.close {
            releases++
            owned.close { error("reentrant End released the body twice") }
        }
        check(releases == 1 && owned.observe() == Mount.LOST)
    }

    @JvmStatic fun main(args: Array<String>) {
        net.omori_sunny.create_waterparked.game.physics.SlideExitTest.main(args)
        val loader = javaClass.classLoader
        if (loader.getResource("dev/leo/sableplayerragdoll/physics/RagdollRegistry.class") != null) {
            val reactions = loader.getResource("dev/leo/ragdollreactions/physics/ReactionLauncher.class") != null
            val version = loader.loadClass("dev.leo.sableplayerragdoll.physics.RagdollRegistry").`package`.implementationVersion
            val standalone = RagdollBridge(version, false)
            if (reactions) check(RagdollBridge(version, true).adapter == standalone.adapter)
            if (loader.getResource("dev/leo/sableplayerragdoll/physics/RagdollOwnedBlock.class") != null) {
                check(standalone.adapter == if (version == "0.8.1") LaunchAdapter.TAGGED_081 else LaunchAdapter.TAGGED)
                check(RagdollBridge("unknown",reactions).adapter == LaunchAdapter.TAGGED)
            } else {
                check(standalone.adapter == LaunchAdapter.DEFERRED_075)
                check(runCatching { RagdollBridge("unknown",reactions) }.isFailure)
            }
            println("RagdollCompatTest: installed ragdoll ABI linked")
        }
        reservations()
        launchSpeed()
        delayedMount()
        for (bits in 0..15) {
            val ready = CompatRules.enabled(bits and 1 != 0,bits and 2 != 0,bits and 4 != 0,bits and 8 != 0)
            check(ready == (bits in listOf(5,7,13,14,15)))
        }
        fun link(type: Class<*>, result: Class<*> = Session::class.java) = SynchronousLaunch(
            type, String::class.java, Double::class.java, Boolean::class.java,
            Pose::class.java, String::class.java, result)
        check(runCatching { link(AsyncOnly::class.java) }.exceptionOrNull() is NoSuchMethodException)
        check(runCatching { link(Api::class.java, Any::class.java) }.exceptionOrNull() is NoSuchMethodException)
        val launch = link(Api::class.java)
        check(launch.call("ok", 20.0, true, 17f) is Session)
        check(launch.call("cancel", 20.0, true, 17f) == null)
        check(runCatching { launch.call("throw", 20.0, true, 17f) }.exceptionOrNull() is IllegalStateException)
        check(Api.calls == 3)
        val p = Any()
        val first = Any()
        val nested = Any()
        val scope = LaunchProtection(p)
        scope.bind(Any(), nested)
        check(!scope.matches(nested))
        scope.bind(p, first)
        scope.bind(p, nested)
        check(!scope.matches(nested))
        check(scope.matches(first))
        check(!scope.matches(first))
        check(!scope.approved)
        repeat(100) {
            val gate = LaunchProtection(p)
            gate.bind(p, first)
            if (gate.matches(first)) gate.approved = it % 2 == 0
            check(gate.approved == (it % 2 == 0))
        }
        for (y in 314..319) check(!CompatRules.assemblyClear(320) { it != y })
        val checked = mutableListOf<Int>()
        check(CompatRules.assemblyClear(320) { checked.add(it) } && checked == (319 downTo 314).toList())
        check(!CompatRules.retryWindow(0) && !CompatRules.retryWindow(21))
        val busy = LaunchBudget()
        check(busy.reserve(40,0,8) && !busy.available(40,1,8))
        check(CompatRules.retryWindow(1) && busy.reserve(41,1,8))
        check(CompatRules.retryWindow(20) && !busy.available(60,8,8))
        val budget = LaunchBudget()
        repeat(100) { tick ->
            check(!budget.reserve(tick, 8, 8))
            check(!budget.reserve(tick, 4, 4))
            check(budget.reserve(tick, 7, 8))
            check(!budget.reserve(tick, 0, 8))
        }
        check(CompatRules.wetDelta(-10.0, 2.0, 0.0, 4.0) == 0.0)
        check(CompatRules.wetDelta(-10.0, 2.0, 1.0, 4.0) == -1.0)
        check(CompatRules.contact(.7, -PI + .01, PI - .01, .1, .75) > 0.0)
        check(CompatRules.contact(.7, .0, PI, .1, .75) == .0)
        check(CompatRules.contact(.1, .0, .0, .1, .75) == .0)
        check(CompatRules.measuredSpan(1.4,.8))
        check(!CompatRules.measuredSpan(3.08,.824))
        check(!CompatRules.measuredSpan(2.83,1.059))
        val projection = Projection()
        fun project(p: Double, adjacent: Boolean = false): Boolean = projection.search(100, 40, adjacent) { i ->
            projection.segment(i, p - i, .2, .0, 1.0, .0, .0, i.toDouble(), 1.0)
        }
        check(project(42.3) && projection.segment == 42 && abs(projection.arc - 42.3) < 1e-8)
        check(projection.visits == 25)
        check(!project(80.0)) // exhausted window: do not attach to a distant loop
        check(!project(40.0, true) && projection.visits == 12)
        check(projection.search(100, 99, true) { i ->
            projection.segment(i, 97.3 - i, .0, .0, 1.0, .0, .0, i.toDouble(), 1.0)
        } && projection.visits == 12 && projection.segment == 97)
        check(!projection.search(1, 0, false) { projection.segment(it, Double.NaN, .0, .0, 1.0, .0, .0, .0, 1.0) })
        check(!projection.search(1, 0, false) { projection.segment(it, .0, .0, .0, .0, .0, .0, .0, .0) })
        println("RagdollCompatTest: sync/deferred launch, ownership, gate, ceiling, budgets, projection and impulses passed")
    }
}
