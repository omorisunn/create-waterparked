package net.omori_sunny.create_waterparked.client.flywheel

/**
 * Flywheel workers can update or retire an anchor while the render thread
 * audits its geometry. One visual owns all the wall, water and support handles
 * it creates. Keep their replacement and release in the same critical section.
 * A previously captured ACTIVE entry must never recreate a retired visual.
 *
 * Scope each call to one anchor. Walk connected anchors outside the monitor.
 */
internal class TubeVisualLifetime {
    private var retired = false

    inline fun whileLive(action: () -> Unit) {
        synchronized(this) {
            if (!retired) action()
        }
    }

    @Synchronized
    fun retire(release: () -> Unit) {
        if (retired) return
        retired = true
        release()
    }
}
