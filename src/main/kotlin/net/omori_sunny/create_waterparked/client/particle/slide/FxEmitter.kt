package net.omori_sunny.create_waterparked.client.particle.slide

import net.minecraft.client.Camera
import net.minecraft.client.ParticleStatus
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import org.joml.FrustumIntersection
import org.joml.Matrix4f
import net.omori_sunny.create_waterparked.client.particle.WaterslideSplashParticle as Sprite
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.ARC
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.BOIL
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.CROWN
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.DROP
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.FIZZ
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.MIST
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.RING
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.SHEET
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.SKIM
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.THREAD
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.WAKE
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FlowMath
import kotlin.math.*

/** Request buffer and live pool have separate lifetimes. No particle or RNG object per request. */
internal class FxEmitter : SlideFxPool.Constraint {
    val pool = SlideFxPool()
    val budget = SlideSplashBudget()
    val phases = FxPhases()
    val fusion = SplashFusion(pool)
    var continuousBirths = 0; private set
    private val q = SlideFxPool(SlideSplashBudget.REQUESTS)
    private val specs = arrayOfNulls<SlideFluidSpec>(SlideSplashBudget.REQUESTS)
    private val edges = arrayOfNulls<SlideEdgeKey>(specs.size)
    private val domains = arrayOfNulls<Any>(specs.size)
    private val continuous = BooleanArray(specs.size)
    private val runs = LongArray(specs.size)
    private val attached = arrayOfNulls<SlideEdgeKey>(pool.active.size)
    private val material = arrayOfNulls<FluidKey>(attached.size)
    private val run = LongArray(attached.size)
    init { pool.onRelease = SlideFxPool.Release { i -> attached[i] = null; material[i] = null; fusion.free(i) } }
    private val p = FxPoint()
    private val pos = BlockPos.MutableBlockPos()
    private val projection = Matrix4f()
    private val frustum = FrustumIntersection()
    private var captured = false
    private val resolved = arrayOfNulls<ClientFluidVisual>(64)
    private val visualKey = arrayOfNulls<SlideFluidSpec>(64)
    fun capture(proj: Matrix4f, view: Matrix4f) {
        proj.mul(view, projection); frustum.set(projection); captured = true
    }
    fun inside(dx: Double, dy: Double, dz: Double, radius: Double): Boolean = !captured ||
        frustum.testSphere(dx.toFloat(),dy.toFloat(),dz.toFloat(),radius.toFloat())
    private fun visual(f: SlideFluidSpec): ClientFluidVisual {
        val slot = f.key.hashCode() and visualKey.lastIndex
        if (visualKey[slot] === f) return checkNotNull(resolved[slot])
        val v = input.visual(f); resolved[slot] = v; visualKey[slot] = f
        return v
    }
    private var rng = 0
    private var checks = 0
    private var contacts = 0
    var tick = 0L
    var density = 0.0; var rate = 0.0
    var detail = 0; var minimal = false
    lateinit var camera: Camera
    lateinit var input: SlideFxInputs
    lateinit var level: ClientLevel
    var enabled = false
    private var requestCount = 0
    fun reset() {
        attached.fill(null); material.fill(null); clearRequests(); pool.limit(0); phases.clear()
        budget.begin(0,0,0,0); enabled = false; continuousBirths = 0
    }
    private fun clearRequests() {
        specs.fill(null,0,requestCount); edges.fill(null,0,requestCount); domains.fill(null,0,requestCount); requestCount = 0
    }
    fun start(option: ParticleStatus, max: Int, frame: Int, single: Int) {
        minimal = option == ParticleStatus.MINIMAL
        if (option == ParticleStatus.DECREASED) density *= .5
        if (detail >= 2) density *= .6
        checks = 192; contacts = 96; continuousBirths = 0
        visualKey.fill(null)
        pool.advance(1, this)
        budget.begin(if (detail >= 2) max * 2 / 3 else max, frame, pool.free, single)
    }
    fun distance(a: FxPoint) = sqrt(camera.position.distanceToSqr(a.x,a.y,a.z))

    /** Once all jets are sampled, use their unspent probes for dense waterfall impacts.
     * A full pool may already have used every sweep; the combined limit stays unchanged. */
    fun finishJets() {
        checks += contacts
        contacts = 0
    }

    /** The server swept the centre only. Outer columns require an actual receiving face at that
     * height. A slide mouth is a logical plane, not a solid block. Never load chunks. */
    fun contact(a: FxPoint, impact: JetImpact, secondary: Boolean = false): Boolean {
        if (if (secondary) checks < 2 else contacts <= 0) return false
        if (!visible(a.x,a.y,a.z,1.5)) return false
        // Secondary checks use only probes left after the sweeps and jet contacts.
        if (secondary) checks -= 2 else contacts--
        if (impact == JetImpact.SLIDE && !a.insideMouth(input)) return false
        val x = a.x-.025*a.nx; val y = a.y-.025*a.ny; val z = a.z-.025*a.nz
        pos.set(x,y,z)
        if (!level.chunkSource.hasChunk(pos.x shr 4,pos.z shr 4)) return false
        val state = level.getBlockState(pos)
        return when (impact) {
            JetImpact.POOL -> {
                val fluid = state.fluidState
                !fluid.isEmpty && abs(pos.y + fluid.getHeight(level,pos).toDouble() - a.y) < .035 &&
                    (!secondary || state.getCollisionShape(level,pos).isEmpty && clear(a.x,a.y+.025,a.z))
            }
            JetImpact.WALL -> (if (secondary) state.isCollisionShapeFullBlock(level,pos) else solid(state,x,y,z)) &&
                clear(a.x+.025*a.nx,a.y+.025*a.ny,a.z+.025*a.nz)
            JetImpact.SLIDE -> state.isAir || state.getCollisionShape(level,pos).isEmpty
            else -> false
        }
    }

    private fun solid(state: net.minecraft.world.level.block.state.BlockState, x: Double, y: Double, z: Double): Boolean {
        val shape = state.getCollisionShape(level,pos)
        return !shape.isEmpty && x-pos.x in shape.min(Direction.Axis.X)..shape.max(Direction.Axis.X) &&
            y-pos.y in shape.min(Direction.Axis.Y)..shape.max(Direction.Axis.Y) &&
            z-pos.z in shape.min(Direction.Axis.Z)..shape.max(Direction.Axis.Z)
    }

    private fun clear(x: Double, y: Double, z: Double): Boolean {
        pos.set(x,y,z)
        if (!level.chunkSource.hasChunk(pos.x shr 4,pos.z shr 4)) return false
        val state = level.getBlockState(pos)
        if (state.isAir) return true
        val fluid = state.fluidState
        if (!fluid.isEmpty && y-pos.y <= fluid.getHeight(level,pos)) return false
        return !solid(state,x,y,z)
    }
    fun visible(x: Double, y: Double, z: Double, radius: Double = .5, range: Double = 64.0): Boolean {
        val eye = camera.position
        val dx = x-eye.x; val dy = y-eye.y; val dz = z-eye.z
        val d = dx*dx + dy*dy + dz*dz
        if (!d.isFinite() || d >= range*range) return false
        val look = camera.lookVector
        return dx*look.x + dy*look.y + dz*look.z > -radius && inside(dx,dy,dz,radius)
    }
    fun request(a: FxPoint, route: Long, source: Long, layer: Int, seed: Long, side: Double = 0.0,
                power: Double = 1.0, priority: Boolean = false, inward: Boolean = false, scale: Double = 1.0,
                maxTicks: Int = Int.MAX_VALUE, stream: Boolean = false, strand: Boolean = false,
                distantImpact: Boolean = false, rim: Boolean = false) {
        if (!enabled || !power.isFinite() || power <= 0 || minimal && !priority ||
            !visible(a.x,a.y,a.z,1.5,SlideFxPool.range(layer,distantImpact))) return
        if (strand) {
            if (contacts <= 0) return
            contacts--
            if (!clear(a.x,a.y,a.z)) return
        }
        val d = distance(a)
        val category = a.fluid.category
        val kind = layer
        if (kind == MIST && (minimal || d > 32 || d < .75 || detail > 0 && d > 12 ||
                category == FluidCategory.GENERIC || (category == FluidCategory.CHOCOLATE || category == FluidCategory.HONEY) && mix(seed) and 15 != 0)) return
        if ((kind == WAKE || kind == FIZZ) && (d >= 32 || detail > 0 && d > 16)) return
        if (kind == CROWN && (minimal || d > 40 || detail > 1 && d > 16)) return
        if (d >= 32 && !priority && !distantImpact && !rim && kind != RING && mix(seed) and 1 == 0) return
        val i = if (rim) budget.requestRim(source) else budget.request(route, source, if (kind == MIST || distantImpact) 2 else if (priority) 0 else 1,
            1 + (if (d < 16) 2 else if (d < 32) 1 else 0) + if (power > 1 || abs(a.speed) > 12) 1 else 0)
        if (i < 0) return
        requestCount = i + 1
        q.kind[i] = kind; q.seed[i] = mix(seed xor source); q.size[i] = scale; q.life[i] = maxTicks.coerceAtLeast(1)
        q.x[i] = a.x; q.y[i] = a.y; q.z[i] = a.z
        q.nx[i] = a.nx; q.ny[i] = a.ny; q.nz[i] = a.nz
        q.tx[i] = a.tx; q.ty[i] = a.ty; q.tz[i] = a.tz
        q.vx[i] = a.vx; q.vy[i] = a.vy; q.vz[i] = a.vz
        q.s[i] = a.s; q.lateral[i] = a.lateral; q.width[i] = a.width; q.spread[i] = side
        q.gravity[i] = power.coerceIn(.15, 1.65); q.contracted[i] = inward
        q.distantImpact[i] = distantImpact
        q.sprite[i] = -1; specs[i] = a.fluid; runs[i] = a.run
        q.strand[i] = strand; continuous[i] = stream; domains[i] = if (category == FluidCategory.WATER) a.domain else null
        // Detached spray must survive crossing the wet span's end and the very narrow rim.
        edges[i] = if (!rim && (kind == DROP || SlideFxPool.surface(kind) || kind == CROWN)) a.field?.edge else null
    }

    /** Vanilla /particle commands also pass through the shared caps when the batch is installed. */
    fun legacy(x: Double, y: Double, z: Double, vx: Double, vy: Double, vz: Double, sprite: Int) {
        if (!enabled || minimal || !visible(x,y,z) || !(vx+vy+vz).isFinite()) return
        val i = budget.request(-1,-1,1,1)
        if (i < 0) return
        requestCount = i+1; q.sprite[i] = sprite; q.x[i] = x; q.y[i] = y; q.z[i] = z
        continuous[i] = false; q.strand[i] = false; runs[i] = 0L
        q.distantImpact[i] = false
        q.vx[i] = vx.coerceIn(-.5,.5); q.vy[i] = vy.coerceIn(-.5,.5); q.vz[i] = vz.coerceIn(-.5,.5)
        q.kind[i] = when(sprite) { Sprite.MIST -> MIST; Sprite.FOAM -> RING; else -> DROP }
        q.seed[i] = mix(tick+i); q.size[i] = 1.0; q.gravity[i] = 1.0; q.contracted[i] = false; q.life[i] = Int.MAX_VALUE
        q.nx[i] = .0; q.ny[i] = 1.0; q.nz[i] = .0; q.tx[i] = .0; q.ty[i] = .0; q.tz[i] = 1.0
        q.spread[i] = .0; q.width[i] = .0; q.s[i] = .0; q.lateral[i] = .5
    }
    fun finish() {
        budget.resolve()
        for (j in 0 until budget.granted) {
            val r = budget.winner[j]; val before = pool.count
            spawn(r)
            if (continuous[r] && pool.count > before) continuousBirths++
        }
        clearRequests()
        val eye = camera.position
        val range = when { minimal || detail >= 2 -> .0; detail == 1 -> 12.0; else -> 28.0 }
        fusion.update(eye.x, eye.y, eye.z, range)
    }
    private fun random(): Double { rng = 1664525 * rng + 1013904223; return (rng ushr 8) / 16777216.0 }

    // Distinct normal offsets keep two expanding rings off the same depth plane on steep banks too.
    private fun lift(kind: Int) = when (kind) { RING -> .014; BOIL -> .023; CROWN -> .027; THREAD -> .0; else -> .018 }

    private fun spawn(r: Int) {
        val i = pool.take(); if (i < 0) return
        val f = specs[r]; val visual = f?.let { visual(it) }
        val cat = f?.category ?: if (q.sprite[r] == Sprite.SPARK) FluidCategory.LAVA else FluidCategory.WATER
        val heavy = cat == FluidCategory.HONEY || cat == FluidCategory.CHOCOLATE
        val lava = cat == FluidCategory.LAVA; val bubble = cat == FluidCategory.POTION
        val kind = q.kind[r]; val mist = kind == MIST; val surface = SlideFxPool.surface(kind)
        val sheet = kind == SHEET || kind == THREAD
        val foam = surface || kind == CROWN
        val tint = FxPigment.tinted(visual?.tintArgb ?: -1, when (cat) {
            FluidCategory.WATER -> 0x73baff
            FluidCategory.LAVA -> 0xff7320
            FluidCategory.HONEY -> 0xffb424
            FluidCategory.CHOCOLATE -> 0xdd8f56
            FluidCategory.TEA -> 0xad6437
            else -> 0xffffff
        })
        rng = q.seed[r]
        val spark = !foam && !sheet && !mist && (lava || bubble) && random() < .31
        val power = q.gravity[r] * if (heavy) .68 else 1.0
        val pigment = when (cat) {
            // Only the built-in water tint is baked; preserve component-aware custom water dyes.
            FluidCategory.WATER -> if (visual == null || tint == 0x44c8f6 || tint == 0x73baff) SplashFrames.WATER else SplashFrames.TINTED
            FluidCategory.LAVA -> SplashFrames.MAGMA
            FluidCategory.HONEY -> SplashFrames.AMBER
            else -> SplashFrames.TINTED
        }
        with(pool) {
            this.kind[i] = kind; seed[i] = rng; palette[i] = pigment
            distantImpact[i] = q.distantImpact[r]
            sprite[i] = when {
                q.sprite[r] >= 0 -> q.sprite[r]
                mist -> Sprite.MIST
                kind == FIZZ -> Sprite.BUBBLE
                foam -> Sprite.FOAM
                sheet -> Sprite.DROP
                spark -> Sprite.SPARK
                bubble -> Sprite.BUBBLE
                else -> Sprite.DROP
            }
            color[i] = when {
                pigment != SplashFrames.TINTED -> 0xffffff
                cat == FluidCategory.CHOCOLATE && (foam || mist) -> 0xffc084
                mist -> visual?.mistArgb ?: tint
                foam || spark -> visual?.foamArgb ?: tint
                else -> tint
            }
            nx[i] = q.nx[r]; ny[i] = q.ny[r]; nz[i] = q.nz[r]
            tx[i] = q.tx[r]; ty[i] = q.ty[r]; tz[i] = q.tz[r]
            x[i] = q.x[r]; y[i] = q.y[r]; z[i] = q.z[r]
            if (!q.strand[r]) offset(i,.0,lift(kind))
            px[i] = x[i]; py[i] = y[i]; pz[i] = z[i]
            pos.set(x[i], y[i], z[i])
            val emission = if (lava) 15 else max(visual?.lightLevel ?: 0, if (bubble) 9 else 0)
            val packed = if (level.chunkSource.hasChunk(pos.x shr 4,pos.z shr 4)) LevelRenderer.getLightColor(level,pos) else 0
            light[i] = (packed and 0xffff0000.toInt()) or max(packed and 0xffff, emission shl 4)
            val amplitude = (.64+.36*power) * (visual?.rippleStrength ?: 1.0).coerceIn(.72,1.18)
            size[i] = q.size[r] * when (kind) {
                MIST -> .128
                RING -> .91*amplitude
                BOIL -> .61*amplitude
                CROWN -> .78*amplitude
                WAKE -> .46*amplitude
                FIZZ -> .076
                SHEET -> (.105+.055*random())*amplitude
                THREAD -> .064+.038*random()
                else -> (.043+.036*random()) * if (heavy) 1.28 else if (bubble || spark) .9 else 1.0
            }
            life[i] = when (kind) {
                MIST -> 7 + (6*random()).toInt()
                RING -> 16 + (5*random()).toInt()
                BOIL -> 10 + (4*random()).toInt()
                CROWN -> 8 + (4*random()).toInt()
                WAKE -> 11; FIZZ -> 8; ARC -> 25
                SHEET -> 4 + (3*random()).toInt()
                THREAD -> 4 + (2*random()).toInt()
                SKIM -> 5 + (5*random()).toInt()
                else -> 7 + (9*random()).toInt()
            }
            life[i] = min(life[i],q.life[r])
            contracted[i] = q.contracted[r]; width[i] = q.width[r]; spread[i] = q.spread[r]
            s[i] = q.s[r]; lateral[i] = q.lateral[r]; attached[i] = edges[r]; run[i] = runs[r]; material[i] = f?.key
            val domain = domains[r]
            if (domain != null && f != null) fusion.tag(i, domain, f.key, run[i])
            val edge = edges[r]
            if (edge != null) {
                attachment[i] = i
                if (kind == WAKE) {
                    val span = ClientFlowViews.field(edge)?.sample(s[i])
                    if (span == null) { release(i); return }
                    width[i] = minOf(width[i]*min(lateral[i],1-lateral[i]),s[i]-span.s0,span.s1-s[i])
                }
            }
            if (foam) return
            val sign = if (q.spread[r] != .0) q.spread[r] else if (random() < .5) -1.0 else 1.0
            val dx = q.vx[r]; val dy = q.vy[r]; val dz = q.vz[r]
            if (q.strand[r]) {
                peel(i,dx,dy,dz,q.spread[r]*(.48+.72*random()),.44+.75*random())
                return
            }
            when {
                f == null -> { vx[i] = dx; vy[i] = dy; vz[i] = dz }
                kind == ARC -> {
                    val a = q.spread[r]; val radial = (.95 + random()*1.62)*power
                    // Retain only a little tangential motion; never inherit downward impact velocity.
                    val vn = dx*nx[i]+dy*ny[i]+dz*nz[i]
                    launch(i,dx,dy,dz,.095,cos(a)*radial,sin(a)*radial,(2.1+random()*1.9)*power-vn*.095)
                    if (ny[i] > .55) armBounce(i) else life[i] = 10
                }
                kind == SKIM -> launch(i,dx,dy,dz,.83,.0,sign*(.3+random()*.7)*power,(.9+random()*1.45)*power)
                sheet -> launch(i,dx,dy,dz,.94,.0,sign*.48*power,.65*power)
                mist -> launch(i,dx,dy,dz,.18,.0,sign*(.14+random()*.6),(.36+random())*power)
                else -> launch(i,dx,dy,dz,1.0,random()*2-1,sign*power*(.6+random()*2.2),(1.2+random()*2.8)*power)
            }
            gravity[i] = when {
                mist -> -.001
                kind == ARC -> if (heavy) .048 else .037
                sheet || kind == SKIM -> .048
                bubble -> -.002
                heavy -> .039
                else -> .025
            }
            val retention = when { mist -> .76; heavy -> .87; sheet -> .99; bubble && kind != ARC -> .83; else -> .955 }
            drag[i] = if (cat == FluidCategory.WATER) FlowMath.sprayRetention(retention) else retention
        }
    }

    private fun detach(i: Int): Boolean = with(pool) {
        if (!SlideFxPool.surface(kind[i]) && kind[i] != CROWN) return false
        attached[i] = null; material[i] = null; attachment[i] = -1
        fusion.free(i)
        age[i] = max(age[i],life[i]-2)
        true
    }

    override fun keep(i: Int): Boolean = with(pool) {
        val edge = attached[i]
        val near = camera.position.distanceToSqr(x[i],y[i],z[i]) < 16*16
        val stationary = SlideFxPool.surface(kind[i]) || kind[i] == CROWN
        if (edge != null && (stationary || near)) {
            val f = ClientFlowViews.field(edge) ?: return detach(i)
            val arc = s[i] + when {
                kind[i] == WAKE -> (f.signedSpeedAt(s[i]) ?: return detach(i)) * .025
                stationary -> .0
                else -> (x[i]-px[i])*tx[i]+(y[i]-py[i])*ty[i]+(z[i]-pz[i])*tz[i]
            }
            val span = f.sample(arc) ?: return detach(i)
            if (span.runId != run[i] || span.fluidKey != material[i] || f.sample(s[i]) !== span) return detach(i)
            val side = lateral[i] + if (kind[i] == WAKE) spread[i]*.006 else .0
            if (!p.sample(input,f,arc,side)) return detach(i)
            s[i] = arc; lateral[i] = side
            if (stationary) {
                val lift = lift(kind[i])
                x[i] = p.x+p.nx*lift; y[i] = p.y+p.ny*lift; z[i] = p.z+p.nz*lift
                tx[i] = p.tx; ty[i] = p.ty; tz[i] = p.tz; nx[i] = p.nx; ny[i] = p.ny; nz[i] = p.nz
                if (kind[i] != WAKE) return true
                width[i] = minOf(p.width*min(side,1-side), arc-span.s0, span.s1-arc)
                return width[i] > .005
            }
            val dx = x[i]-p.x; val dy = y[i]-p.y; val dz = z[i]-p.z
            val across = dx*(p.ny*p.tz-p.nz*p.ty)+dy*(p.nz*p.tx-p.nx*p.tz)+dz*(p.nx*p.ty-p.ny*p.tx)
            if (dx*p.nx+dy*p.ny+dz*p.nz < 0 || abs(across) > p.width * min(side, 1-side)) return false
        }
        if (stationary || !near && !strand[i]) return true
        val steps = ceil(maxOf(abs(x[i]-px[i]),abs(y[i]-py[i]),abs(z[i]-pz[i])) * 3).toInt().coerceIn(1,12)
        if (checks < steps) return false
        checks -= steps
        for (step in 1..steps) {
            val t = step.toDouble() / steps
            val a = px[i]+(x[i]-px[i])*t; val b = py[i]+(y[i]-py[i])*t; val c = pz[i]+(z[i]-pz[i])*t
            if (!clear(a,b,c)) return false
        }
        true
    }
}
