package net.omori_sunny.create_waterparked.client.parkwork

import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.client.particle.parkParticleBudget
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.parkwork.FixtureMotion
import net.omori_sunny.create_waterparked.content.parkwork.WhirlpoolJet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A short curved streak, sampled at both ends of a game tick. Movement
 * follows the same tangential velocity as a swimmer in this annulus. */
internal class WhirlpoolArc {
    companion object {
        const val SEGMENTS = 3
        private val columns = intArrayOf(18,22,27,32)
    }

    class Edge {
        var innerX = .0
        var innerZ = .0
        var outerX = .0
        var outerZ = .0
        fun set(theta: Double, radius: Double) {
            val x = cos(theta)
            val z = sin(theta)
            innerX = (radius-.25)*x
            innerZ = (radius-.25)*z
            outerX = (radius+.25)*x
            outerZ = (radius+.25)*z
        }
    }

    val from = Array(SEGMENTS+1) { Edge() }
    val to = Array(SEGMENTS+1) { Edge() }
    var row = 0
    var extent = 0.0
    var mask = 0
    var next = -1

    fun trace(lane: CurrentMotion.Orbit, index: Int, count: Int, start: Double, end: Double) {
        row = index and 3
        extent = columns[lane.ordinal]/32.0
        val seed = 2*PI*index/count
        val rate = lane.speed/lane.radius
        val width = lane.edge-lane.radius
        for (i in 0..SEGMENTS) {
            val u = i.toDouble()/SEGMENTS-.5
            val angle = seed + u*2*extent/lane.radius
            val radius = lane.radius + width*(.29*sin(2.4*index)-.46*u)
            from[i].set(angle+start*rate,radius)
            to[i].set(angle+end*rate,radius)
        }
    }

    // The radial interval is only half a block wide. Check both edges,
    // both ticks and the centre of each strip before touching the buffer.
    inline fun clip(wet: (Double, Double) -> Boolean) {
        mask = 0
        var previous = false
        for (i in 0..SEGMENTS) {
            val a = from[i]
            val b = to[i]
            val open = wet(a.innerX,a.innerZ) && wet(a.outerX,a.outerZ) &&
                wet(b.innerX,b.innerZ) && wet(b.outerX,b.outerZ)
            if (open && previous) {
                val p = from[i-1]
                val x = (p.innerX+p.outerX+b.innerX+b.outerX)*.25
                val z = (p.innerZ+p.outerZ+b.innerZ+b.outerZ)*.25
                if (wet(x,z)) mask = mask or (1 shl (i-1))
            }
            previous = open
        }
    }
}

/** Same translucent pass as the jet. Cache dry misses and wet streaks for
 * repeated portal passes. No new emitters, packets or per-frame raycasts. */
internal object WhirlpoolFoam {
    private const val CAPACITY = 32
    private val arcs = Array(CAPACITY) { WhirlpoolArc() }
    private val sources = FoamSources<WhirlpoolJet>()
    private var size = 0
    private var limit = 0
    private var perSource = 0
    private var checks = 0

    fun clear() = sources.clear()

    private fun begin() {
        size = 0
        limit = minOf(parkParticleBudget(CAPACITY),ModClientConfig.splashMaxPerTick(),
            ModClientConfig.splashMaxVisible(),ModClientConfig.splashMaxPerFrame(),
            ModClientConfig.splashMaxQuads()/WhirlpoolArc.SEGMENTS,ModClientConfig.splashPoolSize())
        perSource = minOf(limit, ModClientConfig.splashMaxPerSource())
        checks = 2*limit
    }

    private fun sample(level: Level, site: WhirlpoolJet, motion: FixtureMotion): Int {
        val time = level.gameTime.toDouble()
        val start = motion.whirlTime(time)
        val end = motion.whirlTime(time+1)
        if (start == end) return -1
        val lane = site.lane
        val count = minOf(2+lane.ordinal,perSource)
        var head = -1
        for (i in 0 until count) {
            if (size >= limit || checks <= 0) break
            checks--
            val arc = arcs[size]
            arc.trace(lane,i,count,start,end)
            arc.clip { x,z -> site.connected(level,x,z) }
            if (arc.mask == 0) continue
            arc.next = head
            head = size++
        }
        return head
    }

    inline fun render(level: Level, site: WhirlpoolJet, motion: FixtureMotion?, distanceSq: Double,
                      water: WaterRibbons, impact: () -> Boolean) {
        if (motion == null || distanceSq >= 32*32) return
        var index = sources.index(level.gameTime,site,::begin) {
            if (size >= limit || checks <= 0 || !impact()) -1 else sample(level,site,motion)
        }
        if (index < 0) return
        val alpha = (232*((1024-distanceSq)/448).coerceIn(.0,1.0)).toInt()
        while (index >= 0) {
            val arc = arcs[index]
            water.whirlpool(arc,site.localX,site.localZ,alpha)
            index = arc.next
        }
    }
}
