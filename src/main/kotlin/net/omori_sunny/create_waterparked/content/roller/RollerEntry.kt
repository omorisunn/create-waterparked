package net.omori_sunny.create_waterparked.content.roller

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import java.util.WeakHashMap

/** Keep the first landing speed while a load is being centred. */
object RollerEntry {
    private const val TTL = 20L
    internal class Entry(val speed: Float, var touchedAt: Long, val owner: BlockPos?, val facing: Direction?)

    private val entries = WeakHashMap<Entity, Entry>()
    private var sweptAt = Long.MIN_VALUE

    @JvmStatic
    fun speedFor(entity: Entity, current: Float, gameTime: Long): Float =
        speedFor(entity, gameTime) { current }

    internal inline fun speedFor(entity: Entity, gameTime: Long, owner: BlockPos? = null,
                                 facing: Direction? = null, measure: () -> Float): Float {
        var speed = 0f
        tryTake(entity, gameTime, owner, facing, measure) { speed = it; false }
        return speed
    }

    // Most drops fit on the first contact. Keep a weak key and sample only when
    // centring, a blocked slot or a partial stack makes a retry necessary.
    internal inline fun tryTake(entity: Entity, gameTime: Long, owner: BlockPos?, facing: Direction?,
                                measure: () -> Float, receive: (Float) -> Boolean): Boolean {
        val known = entries[entity]
        val current = known?.takeIf {
            gameTime - it.touchedAt in 0L..TTL &&
                (owner == null || it.owner == owner && it.facing == facing)
        }
        val speed = current?.speed ?: measure()
        if (receive(speed)) {
            if (known != null) entries.remove(entity)
            return true
        }
        if (current == null) entries[entity] = Entry(speed, gameTime, owner?.immutable(), facing)
        else current.touchedAt = gameTime
        return false
    }

    @JvmStatic
    fun forget(entity: Entity) {
        entries.remove(entity)
    }

    // Every controller calls this, but they share the same contact map.
    @JvmStatic
    fun tick(gameTime: Long) {
        // Lookup enforces the exact expiry, so only sweep idle keys once per lifetime.
        if (gameTime - sweptAt in 0L until TTL) return
        sweptAt = gameTime
        if (entries.isEmpty()) return
        val iterator = entries.values.iterator()
        while (iterator.hasNext()) {
            if (gameTime - iterator.next().touchedAt > TTL) iterator.remove()
        }
    }
}
