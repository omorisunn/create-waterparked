package net.omori_sunny.create_waterparked.compat.ragdoll

import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType

/** Only this exact overload with a non-null snapshot bypasses the asynchronous client request. */
internal class SynchronousLaunch(api: Class<*>, player: Class<*>, vec: Class<*>, options: Class<*>,
                                 pose: Class<*>, limbs: Class<*>, session: Class<*>) {
    private val snapshot = MethodHandles.publicLookup().findConstructor(pose,
        MethodType.methodType(Void.TYPE, limbs, Float::class.javaPrimitiveType!!))
    private val launch = MethodHandles.publicLookup().findStatic(api, "launch",
        MethodType.methodType(session, player, vec, options, pose))

    fun call(player: Any, velocity: Any, options: Any, yaw: Float): Any? {
        val pose = checkNotNull(snapshot.invoke(null as Any?, yaw))
        return launch.invoke(player, velocity, options, pose)
    }
}
