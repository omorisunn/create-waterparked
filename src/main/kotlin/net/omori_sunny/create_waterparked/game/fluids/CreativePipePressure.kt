package net.omori_sunny.create_waterparked.game.fluids

import com.simibubi.create.content.fluids.FluidPropagator
import com.simibubi.create.content.fluids.FluidTransportBehaviour
import com.simibubi.create.content.fluids.PipeConnection
import com.simibubi.create.content.fluids.pump.PumpBlock
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.entity.BlockEntity
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.event.tick.LevelTickEvent
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.content.pump.CreativePumpBlockEntity
import java.util.IdentityHashMap

/** Only installs native pressures. Create owns all transport, filtering and endpoint distribution. */
object CreativePipePressure {
    private data class Key(val pos: BlockPos, val side: Direction)
    private class Source(val be: BlockEntity, val key: Key, val sample: FluidStack, val valid: () -> Boolean) {
        var route: Route? = null
        var retry = 0L
        var closed = false
        var withdrawing = false
    }
    private class Network {
        val sources = sortedMapOf<Key,Source>(compareBy({it.pos.asLong()},{it.side.ordinal}))
        var cursor: Key? = null
        var budget = 0
    }
    private val worlds = IdentityHashMap<ServerLevel,Network>()
    private class Pipe(val pos: BlockPos, val behaviour: FluidTransportBehaviour, val inlet: Direction,
                       val parent: Pipe?, val depth: Int) {
        val exits = linkedMapOf<Direction,BlockEntity?>()
        var pressure = 0f
    }
    private data class Face(val pipe: Pipe, val d: Direction, val connection: PipeConnection,
                            val inbound: Boolean, val amount: Float) {
        val track get() = connection as PipePressureTrack
    }
    private class Route(val lease: PipePressureTrack.Lease, val faces: List<Face>, val pipes: List<Pipe>)

    fun loaded(world: ServerLevel, p: BlockPos) = !world.isOutsideBuildHeight(p) &&
        world.worldBorder.isWithinBounds(p) && world.isLoaded(p)

    fun isPipe(world: ServerLevel, p: BlockPos) = loaded(world,p) &&
        (PumpBlock.isPump(world.getBlockState(p)) || FluidPropagator.getPipe(world,p) != null)

    fun register(be: BlockEntity, side: Direction, sample: FluidStack, valid: () -> Boolean) {
        val world = be.level as? ServerLevel ?: return
        if (sample.isEmpty || be.isRemoved) return
        val net = worlds.getOrPut(world) { Network() }
        val key = Key(be.blockPos,side)
        val old = net.sources[key]
        if (old != null && old.be === be && old.valid() && FluidStack.isSameFluidSameComponents(sample,old.sample)) return
        if (old != null) stop(world,old)
        net.sources[key] = Source(be,key,sample.copyWithAmount(1),valid)
    }

    fun unregister(be: BlockEntity, side: Direction? = null) {
        val world = be.level as? ServerLevel ?: return
        val net = worlds[world] ?: return
        for (d in Direction.entries) {
            if (side != null && side != d) continue
            val key = Key(be.blockPos,d)
            val src = net.sources[key] ?: continue
            if (src.be === be) { net.sources.remove(key); stop(world,src) }
        }
    }

    fun mayDrain(world: ServerLevel, be: BlockEntity, side: Direction): Boolean {
        val src = worlds[world]?.sources?.get(Key(be.blockPos,side)) ?: return true // passive mechanical extraction
        if (src.be !== be || src.closed || src.withdrawing || !src.valid()) return false
        val route = src.route ?: return true
        if (!route.lease.closed && validRoute(world,route)) return true
        route.lease.closed = true
        return false
    }

    private fun stop(world: ServerLevel, src: Source) {
        src.closed = true
        withdraw(world,src)
    }
    private fun withdraw(world: ServerLevel, src: Source) {
        val route = src.route ?: return
        src.withdrawing = true
        try {
            route.lease.closed = true
            src.route = null
            for (f in route.faces) f.track.waterparkedRelease(route.lease)
            notify(world,route)
        } finally { src.withdrawing = false }
    }
    private fun notify(world: ServerLevel, route: Route) {
        for (p in route.pipes) if (loaded(world,p.pos) && FluidPropagator.getPipe(world,p.pos) === p.behaviour)
            (world.getBlockEntity(p.pos) as? SmartBlockEntity)?.sendData()
    }
    fun unload(event: LevelEvent.Unload) {
        val world = event.level as? ServerLevel ?: return
        worlds.remove(world)?.sources?.values?.forEach { stop(world,it) }
    }

    fun tick(event: LevelTickEvent.Pre) {
        val world = event.level as? ServerLevel ?: return
        val net = worlds[world] ?: return
        net.budget = 4096
        val sources = net.sources.values.toList() // capability callbacks can invalidate the register
        val start = sources.indexOfFirst { it.key == net.cursor }.coerceAtLeast(0)
        net.cursor = null
        for (i in sources.indices) {
            val src = sources[(start+i)%sources.size]
            val (pos,d) = src.key
            if (src.closed) continue
            if (!loaded(world,pos) || world.getBlockEntity(pos) !== src.be || !src.valid()) {
                net.sources.remove(src.key,src); stop(world,src); continue
            }
            val pump = src.be as? CreativePumpBlockEntity
            pump?.updateRunning(world)
            val p = pos.relative(d)
            if (!loaded(world,p)) { withdraw(world,src); continue }
            if (!isPipe(world,p)) {
                withdraw(world,src)
                pump?.pushDirect(world,p,d.opposite)
                continue
            }
            val route = src.route
            if (route != null && !validRoute(world,route)) {
                withdraw(world,src); src.retry = world.gameTime+1
            }
            if (world.gameTime < src.retry) continue
            if (net.budget < 256) { if (net.cursor == null) net.cursor = src.key; continue }
            // Retry formerly full endpoints and newly opened filters without resetting stable networks.
            val next = plan(world,net,src,p)
            src.retry = world.gameTime+if (next == null) 5 else 20
            if (src.closed || !src.valid()) continue
            if (route != null && next != null && !route.lease.closed && route.faces.size == next.faces.size &&
                route.faces.indices.all { j ->
                    val old = route.faces[j]; val fresh = next.faces[j]
                    old.connection === fresh.connection && old.inbound == fresh.inbound && old.amount == fresh.amount
                }) continue
            withdraw(world,src)
            if (next == null || src.closed || !src.valid()) continue
            src.route = next
            if (next.faces.any { !it.track.waterparkedInstall(next.lease,it.inbound,it.amount) }) withdraw(world,src)
            else notify(world,next)
        }
    }

    private fun validRoute(world: ServerLevel, route: Route): Boolean {
        if (route.lease.closed) return false
        for (p in route.pipes) {
            if (!loaded(world,p.pos) || FluidPropagator.getPipe(world,p.pos) !== p.behaviour ||
                p.behaviour.phase != FluidTransportBehaviour.UpdatePhase.IDLE) return false
            val state = world.getBlockState(p.pos)
            if (!p.behaviour.canPullFluidFrom(route.lease.sample,state,p.inlet)) return false
            for (c in p.behaviour.interfaces.values) if ((c.hasPressure() || c.hasFlow()) &&
                !(c as PipePressureTrack).waterparkedOwns(route.lease)) return false
            for ((d,end) in p.exits) if (end != null) {
                val at = p.pos.relative(d)
                if (!loaded(world,at) || end.isRemoved || world.getBlockEntity(at) !== end ||
                    !FluidPropagator.hasFluidCapability(world,at,d.opposite)) return false
            }
        }
        return route.faces.all { f ->
            val p = f.pipe
            f.track.waterparkedOwns(route.lease) && p.behaviour.getConnection(f.d) === f.connection &&
                p.behaviour.canHaveFlowToward(world.getBlockState(p.pos),f.d) && loaded(world,p.pos.relative(f.d)) &&
                !FluidPropagator.isOpenEnd(world,p.pos,f.d)
        }
    }

    private fun plan(world: ServerLevel, net: Network, src: Source, first: BlockPos): Route? {
        val pipes = linkedMapOf<BlockPos,Pipe>()
        val queue = ArrayDeque<Pipe>()
        fun visit(pos: BlockPos, inlet: Direction, parent: Pipe?) {
            val pipe = FluidPropagator.getPipe(world,pos) ?: return
            val state = world.getBlockState(pos)
            if (PumpBlock.isPump(state) || pipe.phase != FluidTransportBehaviour.UpdatePhase.IDLE ||
                !pipe.canHaveFlowToward(state,inlet) || pipe.getConnection(inlet) == null ||
                !pipe.canPullFluidFrom(src.sample,state,inlet) || FluidPropagator.isOpenEnd(world,pos,inlet)) return
            val p = Pipe(pos,pipe,inlet,parent,(parent?.depth ?: 0)+1)
            pipes[pos] = p; queue.add(p); net.budget--
        }
        visit(first,src.key.side.opposite,null)
        val root = pipes[first] ?: return null
        val depth = FluidPropagator.getPumpRange()
        val pressure = CreativePumpTransfer.pressure(src.be is CreativePumpBlockEntity)
        val rate = pressure.toInt()/2
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            if (!loaded(world,p.pos) || FluidPropagator.getPipe(world,p.pos) !== p.behaviour) return null
            val state = world.getBlockState(p.pos)
            if (p.behaviour.interfaces.values.any {
                    val t = it as PipePressureTrack
                    return@any !t.waterparkedFree() && src.route?.let { old -> t.waterparkedOwns(old.lease) } != true
                }) return null
            for (d in FluidPropagator.getPipeConnections(state,p.behaviour)) {
                val at = p.pos.relative(d)
                if (d == p.inlet || at == src.key.pos || at in pipes || !loaded(world,at) ||
                    p.behaviour.getConnection(d) == null || FluidPropagator.isOpenEnd(world,p.pos,d)) continue
                if (isPipe(world,at)) {
                    if (PumpBlock.isPump(world.getBlockState(at))) return null
                    if (pipes.size < 256 && p.depth < depth) visit(at,d.opposite,p)
                    continue
                }
                val end = world.getBlockEntity(at) ?: continue
                if (end is CreativePumpBlockEntity || end.isRemoved) continue
                val receiver = world.getCapability(Capabilities.FluidHandler.BLOCK,at,d.opposite) ?: continue
                if (receiver.fill(src.sample.copyWithAmount(rate),FluidAction.SIMULATE) <= 0 || src.closed ||
                    !loaded(world,at) || end !== world.getBlockEntity(at)) continue
                p.exits[d] = end
            }
        }
        // Reverse traversal prunes open branches and ring back-edges before any pressure is installed.
        for (p in pipes.values.toList().asReversed()) if (p.exits.isNotEmpty())
            p.parent?.exits?.put(p.inlet.opposite,null)
        if (root.exits.isEmpty()) return null
        root.pressure = pressure
        val faces = mutableListOf<Face>()
        val tree = pipes.values.filter { it.exits.isNotEmpty() }
        for (p in tree) {
            if (!loaded(world,p.pos) || FluidPropagator.getPipe(world,p.pos) !== p.behaviour) return null
            faces += Face(p,p.inlet,p.behaviour.getConnection(p.inlet) ?: return null,true,p.pressure)
            val share = CreativePumpTransfer.branch(p.pressure,p.exits.size)
            for (d in p.exits.keys) {
                faces += Face(p,d,p.behaviour.getConnection(d) ?: return null,false,share)
                pipes[p.pos.relative(d)]?.pressure = share
            }
        }
        return Route(PipePressureTrack.Lease(src.sample),faces,tree)
    }
}
