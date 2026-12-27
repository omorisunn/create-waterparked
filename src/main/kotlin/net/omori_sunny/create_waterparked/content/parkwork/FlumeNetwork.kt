package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.neoforged.neoforge.event.tick.LevelTickEvent
import java.util.WeakHashMap

/** One settlement per level, not one per proxy. No chunk loads or durable references to machines. */
internal object FlumeNetwork {
    private val pending = WeakHashMap<ServerLevel,MutableSet<BlockPos>>()
    fun submit(world: ServerLevel, pos: BlockPos) { pending.getOrPut(world, ::linkedSetOf).add(pos) }

    fun tick(event: LevelTickEvent.Post) {
        val world = event.level as? ServerLevel ?: return
        val positions = pending.remove(world) ?: return
        val tanks = positions.mapNotNull { p ->
            if (!world.isLoaded(p)) null else world.spillAt(p)?.root()?.machine?.takeIf { it.spec.flume }?.let { it to p }
        }.toMap()
        if (world.gameTime % 4L == 0L && tanks.keys.any { it.cycle.water > 0 }) route(world,tanks)
        for (tank in tanks.keys) tank.syncFlume(world)
    }

    private fun receiver(level: ServerLevel,p: BlockPos,inlet: Direction): ParkworkMachine? {
        if (!level.isLoaded(p)) return null
        val state = level.getBlockState(p)
        val part = state.block as? WorkPart ?: return null
        if (part.isSpillway) return level.spillAt(p)?.root()?.takeIf { it.face != inlet }?.machine
        if (!part.expandable) return null
        val tank = level.spillAt(p)?.root()?.machine ?: return null
        return tank.takeIf { it.spec.kind == WorkKind.RETURN_DRAIN || it.spec.flume && it.open(inlet) }
    }

    private fun neighbours(level: ServerLevel, source: ParkworkMachine, pos: BlockPos): Set<ParkworkMachine> {
        val result = linkedSetOf<ParkworkMachine>()
        val layout = source.cycle.layout ?: return result
        var side = source.facing
        repeat(4) {
            // Facing selects the preferred outlet. Each destination gets at most one share per pass.
            if (source.open(side)) for (tile in layout.tiles) {
                if (!layout.onSide(tile,it)) continue
                val p=pos.local(tile.i,tile.j,source.facing)
                if (level.spillAt(p)?.root()?.machine!==source) continue
                receiver(level,p.relative(side),side.opposite)?.let { result.add(it) }
            }
            side = side.clockWise
        }
        return result
    }

    /** Transfer toward equal *levels*, not equal mB. Rounding down prevents a one-mB ping-pong. */
    fun balance(a: Int, ca: Int, b: Int, cb: Int) = ((a.toLong()*cb - b.toLong()*ca)/(ca+cb)).coerceAtLeast(0).toInt()

    private fun route(world: ServerLevel, tanks: Map<ParkworkMachine,BlockPos>) {
        val links = tanks.mapValues { (tank,p) -> neighbours(world,tank,p) }
        val distances = hashMapOf<ParkworkMachine,Int>()
        val queue = ArrayDeque<ParkworkMachine>()
        for ((tank,around) in links) if (around.any { !it.spec.flume && it.cycle.water < it.cycle.capacity }) {
            distances[tank] = 1
            queue.add(tank)
        }
        // Walk backwards from open sinks. A sealed component instead shares its stored volume.
        while (queue.isNotEmpty()) {
            val a = queue.removeFirst()
            for (b in links.getValue(a)) if (b in tanks && b !in distances) {
                distances[b] = distances.getValue(a)+1
                queue.add(b)
            }
        }
        // Empty nearer tanks first. A quantity can advance only one hop in a settlement.
        for (a in tanks.keys.sortedBy { distances[it] ?: Int.MAX_VALUE }) {
            var budget = minOf(a.cycle.water,200*a.spec.size.span)
            for (b in links.getValue(a)) {
                if (budget <= 0) break
                val limit = when {
                    !b.spec.flume -> budget
                    b !in tanks -> continue
                    a !in distances -> balance(a.cycle.water,a.cycle.capacity,b.cycle.water,b.cycle.capacity)
                    (distances[b] ?: Int.MAX_VALUE) < distances.getValue(a) -> budget
                    else -> continue
                }
                val before = a.cycle.water
                a.transferTo(b,minOf(limit,budget))
                budget -= before-a.cycle.water
            }
        }
    }
}
