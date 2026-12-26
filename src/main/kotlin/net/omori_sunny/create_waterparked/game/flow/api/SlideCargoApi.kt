package net.omori_sunny.create_waterparked.game.flow.api

import net.minecraft.world.item.ItemStack

/** Local, versioned port identity. host is a packed BlockPos. No BE or inventory in a snapshot. */
data class CargoPort(
    val edge: SlideEdgeKey, val s: Double, val host: Long, val geometryRev: Long, val bindingRev: Long
) {
    init { require(edge.space is FlowSpaceKey.World && s.isFinite() && s >= 0.0) }
}

data class ExtractorTap(val port: CargoPort, val bypassWhenFull: Boolean = false)

/** B owns the filter and output buffer. Null = filter mismatch (pass); unchanged = blocked.
 * Return a detached remainder. Never mutate the argument; simulate must have no side effects. */
fun interface CargoReceiver {
    fun accept(stack: ItemStack, simulate: Boolean): ItemStack?
}

/** C installs this server-thread service. Revalidate binding, ownership and capacity on execution.
 * Simulations never reserve an id, advance a cooldown or emit FX. Locks cover both owners. */
interface SlideCargoApi {
    /** Returns the unaccepted remainder. B debits only the actual accepted amount. */
    fun inject(port: CargoPort, stack: ItemStack, simulate: Boolean): ItemStack

    /** Register until rebind/unload. The handle must unregister only this binding. */
    fun registerExtractor(tap: ExtractorTap, receiver: CargoReceiver): AutoCloseable

    /** Offer a crossing parcel to its registered tap. Return only the count accepted by B. */
    fun extract(tap: ExtractorTap, parcelId: Long, simulate: Boolean): Int

    /** Only recover orphaned cargo owned by this source. Return accepted count; retain all remainder. */
    fun recover(source: CargoPort, parcelId: Long, receiver: CargoReceiver, simulate: Boolean): Int

    companion object {
        private val slot = ServiceSlot<SlideCargoApi>()
        @JvmStatic val current: SlideCargoApi? get() = slot.current
        @JvmStatic fun register(api: SlideCargoApi): AutoCloseable = slot.register(api)
    }
}
