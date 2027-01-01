package net.omori_sunny.create_waterparked.client.particle.slide

import net.minecraft.client.Minecraft
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.item.ItemEntity
import net.omori_sunny.create_waterparked.client.WaterSlideSoundManager
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.ARC
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.BOIL
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.CROWN
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.DROP
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.FIZZ
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.MIST
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.RING
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.SHEET
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.SKIM
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxPool.Companion.WAKE
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.client.water.render.JetProfile
import net.omori_sunny.create_waterparked.client.water.render.JetSample
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Entity
import net.omori_sunny.create_waterparked.content.sit.SlideSitEntity
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.game.flow.api.*
import kotlin.math.*

internal class FxSources(private val fx: FxEmitter) {
    private val p = FxPoint()
    private val earlier = FxPoint()
    private val later = FxPoint()
    private val sample = FxPoint()
    private val strip = JetSample()
    private val rimPhases = FxPhases()
    private val cargoVisitor: (Long, SlideEdgeKey, Double) -> Unit = ::cargo
    private val history = LongArray(2048) { Long.MIN_VALUE }
    private val previousS = DoubleArray(history.size)
    private val previousEdge = arrayOfNulls<SlideEdgeKey>(history.size)
    private val previousTick = LongArray(history.size)
    private val previousSide = DoubleArray(history.size)
    private val streams = FxStreams<SlideFxEvent.Splash>(sameSource = { a, b ->
        a.source.sourceId == b.source.sourceId && a.source.space == b.source.space
    }) { a, b ->
        val x = a.source; val y = b.source
        val n = x.normal; val m = y.normal
        a.kind == b.kind && x.fluid.key == y.fluid.key &&
            x.origin.distanceToSqr(y.origin) < .18*.18 &&
            (if (n == null || m == null) n == m else n.dot(m) > .90*n.length()*m.length())
    }
    private val phases get() = fx.phases
    private val tick get() = fx.tick
    private val input get() = fx.input
    private fun spaceKey(space: FlowSpaceKey): Long = when (space) {
        is FlowSpaceKey.Ponder -> FxKeys.fold(4L,space.sceneToken)
        is FlowSpaceKey.World -> {
            val world = FxKeys.world(space.epoch,space.dimension.namespace,space.dimension.path)
            when (space) {
                is FlowSpaceKey.Main -> FxKeys.fold(world,1L)
                is FlowSpaceKey.SubLevel -> with(space.uuid) {
                    FxKeys.fold(FxKeys.fold(FxKeys.fold(world,2L),mostSignificantBits),leastSignificantBits)
                }
                is FlowSpaceKey.Contraption -> with(space.contraptionId) {
                    val key = FxKeys.fold(FxKeys.fold(FxKeys.fold(world,3L),mostSignificantBits),leastSignificantBits)
                    FxKeys.fold(key,space.generation)
                }
            }
        }
    }

    private fun edgeKey(edge: SlideEdgeKey) = FxKeys.edge(spaceKey(edge.space),edge.primaryStart,edge.primaryEnd,edge.branch)
    private fun route(f: SlideSurfaceField, span: WetSpan) = if (span.sourceId != 0L) span.sourceId else edgeKey(f.edge)
    fun clear() { history.fill(Long.MIN_VALUE); previousEdge.fill(null); streams.clear(); rimPhases.clear() }

    private fun flow(id: Long, rate: Double, distance: Double = fx.distance(p)) =
        phases.emit(id, tick, rate, fx.density, fx.rate, distance, smooth = true)

    /** One shared clock interleaves the wave, its crest, churn and ejected beads. No full impact
     * replay at packet boundaries and no separate clocks competing for the same source limit. */
    private fun landing(route: Long, id: Long, power: Double, scale: Double, gain: Double = 1.0,
                        jet: JetExitInfo? = null, pool: SlideFxSource? = null) {
        val widthGain = if (jet == null) 1.0 else sqrt(p.width).coerceIn(.85,1.45)
        val n = flow(id, SplashMotion.landingRate(power)*gain*widthGain)
        repeat(n) { j ->
            val ordinal = phases.ordinal + j
            val kind = SplashMotion.landingLayer(ordinal)
            var shape = when (kind) { RING -> 1.21; BOIL -> .83; else -> 1.0 }
            if (jet != null) {
                val side = SplashMotion.landingSide(ordinal,id)
                if (!JetProfile.sample(jet,side,1.0,strip)) return@repeat
                p.flight(jet,strip,side,impact=true)
                val hit = -(p.vx*p.nx+p.vy*p.ny+p.vz*p.nz)
                if (hit <= .0 || !fx.contact(p, jet.impact)) return@repeat
                p.deflect(hit)
                val margin = p.width*min(side,1-side)
                shape = min(shape, when (kind) {
                    RING, CROWN -> 1.65*margin
                    BOIL -> 2.8*margin
                    else -> .58 + .35*p.width
                })
            } else if (pool != null) {
                spill(pool,JetImpact.POOL,id,SplashMotion.contactIndex(ordinal),scale)
            }
            val angle = if (kind == ARC) 2*PI*SplashMotion.along(id,ordinal) else .0
            fx.request(p,route,id,kind,tick*13+j,angle,power,scale=scale*shape,stream=true)
        }
    }

    /** The ring, lobe fan, second wave and ejected beads share one source cap. Request the silhouette
     * first so a saturated park loses individual beads rather than the position of the impact. */
    private fun impact(route: Long, id: Long, seed: Long, power: Double, scale: Double, priority: Boolean, plunge: Boolean) {
        fx.request(p,route,id,RING,seed,power=power,priority=priority,scale=scale*1.21)
        if (fx.minimal) return
        fx.request(p,route,id,CROWN,seed+1,power=power,priority=priority,scale=scale)
        fx.request(p,route,id,BOIL,seed+2,power=power,priority=priority,scale=scale*.97)
        val beads = if (fx.detail > 0) 3 else if (plunge) 6 else 4
        val phase = (mix(seed) and 255)*PI/128
        repeat(beads) { j ->
            fx.request(p,route,id,ARC,seed+3+j,phase+2*PI*j/beads,power,priority,scale=scale)
        }
        fx.request(p,route,id,MIST,seed+19,power=power,priority=priority,scale=scale)
    }

    /** These are already committed by the server. No local prediction from inventory changes. */
    fun event(event: SlideFxEvent.Splash, emit: Boolean) {
        val src = event.source
        if (src.strength <= .0) return
        val id = FxKeys.fold(spaceKey(src.space),src.sourceId)
        val pool = event.kind == SplashKind.POOL_IMPACT
        val jet = event.kind == SplashKind.JET
        val distant = !fx.minimal && src.normal != null && (jet || pool && src.tangent != null) &&
            FxImpactGate.distantFoam(fx.camera.position.distanceToSqr(src.origin))
        val continuous = !distant && !fx.minimal && (pool || jet || event.kind == SplashKind.ENTRY || event.kind == SplashKind.BEND)
        if (streams.offer(id,tick,src.serverTick,event,continuous,emit)) return
        val seed = src.sequence * 1009 + event.kind.ordinal * 31
        val inward = event.kind == SplashKind.EXTRACT
        p.set(src)
        if (distant) {
            // One budgeted surface mark per paid hit, never a new continuous far-away emitter.
            fx.request(p,id,id,if (pool) RING else BOIL,seed,power=src.strength.coerceIn(.5,1.0),distantImpact=true)
            return
        }
        val incident = -(p.vx*p.nx+p.vy*p.ny+p.vz*p.nz)
        if ((pool || jet) && incident > .0) p.deflect(incident)
        val power = src.strength.coerceIn(.5, 1.6)
        if (event.kind == SplashKind.WAKE) {
            // A single committed contact. Keep the ellipse at the hit even
            // when the limb has already crossed a dry section on the client.
            p.skim(incident)
            fx.request(p,id,id,WAKE,seed,power=power,priority=true,scale=.64,maxTicks=8)
            if (!fx.minimal && src.strength >= .5 && fx.distance(p) < if (fx.detail > 0) 10.0 else 16.0)
                fx.request(p,id,id,DROP,seed+1,power=.68*power,scale=.78,maxTicks=7)
            return
        }
        if (pool || event.kind == SplashKind.ENTRY || event.kind == SplashKind.INJECT) {
            impact(id,id,seed,max(power,SplashMotion.impactPower(incident,.0)),
                if (pool) 1.22 else if (event.kind == SplashKind.INJECT) .54 else .84,true,pool)
            return
        }
        if (inward) {
            if (abs(incident) < .25) {
                p.vx = p.vx*.14+p.nx*3; p.vy = p.vy*.14+p.ny*3; p.vz = p.vz*.14+p.nz*3
            }
        }
        val n = when (event.kind) {
            SplashKind.EJECT -> 3
            SplashKind.EXTRACT -> 2
            SplashKind.JET -> 5
            else -> 1
        }
        for (j in 0 until (if (fx.minimal) 1 else n)) {
            val kind = if (j == 0 && (event.kind == SplashKind.JET || event.kind == SplashKind.BEND)) SHEET else DROP
            fx.request(p,id,id,kind,seed+j,power=power,priority=true)
        }
        if (inward && !fx.minimal) fx.request(p,id,id,WAKE,seed+50,power=power,priority=true,inward=true,scale=.48)
        if (event.kind == SplashKind.JET) fx.request(p,id,id,MIST,seed+60,power=power,priority=true)
    }

    /** Only secondary spray may move off a confirmed hit. A pool edge, a partial block or an
     * exhausted check budget leaves it at the committed point, not beyond the receiving face. */
    private fun spill(src: SlideFxSource, face: JetImpact, id: Long, index: Int, scale: Double) {
        if (src.space !is FlowSpaceKey.Main || src.normal == null) return
        val a = src.origin
        p.scatter(a.x,a.y,a.z,id,index,scale) { fx.contact(p,face,secondary=true) }
    }

    private fun sustainedEvents() {
        if (fx.minimal) { streams.clear(); return }
        for (i in streams.lanes.indices) {
            val lane = streams.lanes[i]
            val gain = lane.gain(tick)
            if (gain <= .0) continue
            val event = lane.sample ?: continue
            val src = event.source
            p.set(src)
            val id = lane.key*257 + i
            val hit = -(p.vx*p.nx+p.vy*p.ny+p.vz*p.nz)
            val power = max(src.strength, SplashMotion.impactPower(hit, .0)).coerceAtMost(1.6)
            val scale = .54 + .46*sqrt(min(1.0,src.strength))
            if (hit > .0) p.deflect(hit)
            if (event.kind == SplashKind.POOL_IMPACT || event.kind == SplashKind.ENTRY) {
                landing(lane.key,id,power,scale,gain,pool=if (event.kind == SplashKind.POOL_IMPACT) src else null)
            } else {
                val energy = SplashMotion.energy(src.velocity.length())
                val count = flow(id, (.16 + .22*energy + .15*power)*gain)
                repeat(count) { j ->
                    val ordinal = phases.ordinal + j
                    if (event.kind == SplashKind.JET) spill(src,JetImpact.WALL,id,ordinal,scale)
                    val kind = when (ordinal and 7) { 0, 3 -> SHEET; 6 -> MIST; else -> DROP }
                    fx.request(p,lane.key,id,kind,tick*7+j,power=power,scale=scale,stream=true)
                }
            }
        }
    }

    fun collect(mc: Minecraft, grid: FxContactGrid, startSpeed: Double) {
        val player = mc.player ?: return
        if (!fx.minimal) for (i in 0 until grid.size) {
            val f = grid.fields[i] ?: continue
            val record = WaterFlowSimulation.record(f.edge)
            val open = record?.data?.config?.sectors?.any { it.material == SectorMaterial.OPEN } == true
            val fixed = f.edge.space is FlowSpaceKey.Main
            val d2 = if (fixed) record?.bounds?.distanceToSqr(fx.camera.position) ?: .0 else .0
            val edge = edgeKey(f.edge)
            if (d2 < 4096) for (j in f.wetSpans.indices) {
                val span = f.wetSpans[j]
                if (span.flowSign == 0 || span.maxSpeed <= .0) continue
                val route = if (span.sourceId != 0L) span.sourceId else edge
                val key = FxKeys.channel(edge,span.runId,j)
                val forward = span.flowSign > 0
                val start = if (forward) span.s0 else span.s1
                val anchor = if (forward) f.edge.primaryStart else f.edge.primaryEnd
                val atEnd = if (forward) start == .0 else start == f.length
                val prev = f.wetSpans.getOrNull(j + if (forward) -1 else 1)
                val join = if (atEnd) f.junctions.any { it.anchor == anchor && it.runId == span.runId }
                    else prev != null && (if (forward) prev.s1 else prev.s0) == start
                if (!join) intake(f,span,key xor 117L,route)
                if (open) bends(f,span,key,route)
            }
            if ((record?.jetBounds?.distanceToSqr(fx.camera.position) ?: Double.MAX_VALUE) < 4096)
                for (j in f.exits.indices) jet(f,f.exits[j],edge,j)
        }
        fx.finishJets()
        sustainedEvents() // A spillway does not need a nearby slide field.
        if (grid.size == 0) return
        for (e in fx.level.entitiesForRendering()) {
            val item = e is ItemEntity
            if ((!item && e !is LivingEntity) || (e.isPassenger && e.vehicle !is SlideSitEntity) ||
                !e.isAlive || e.isRemoved || e.isSpectator || !fx.visible(e.x,e.y,e.z,3.0)) continue
            val dx = e.x-e.xo; val dy = e.y-e.yo; val dz = e.z-e.zo
            val length = sqrt(dx*dx+dy*dy+dz*dz)
            if (!length.isFinite() || length > 4.0) continue
            val boat = e as? InflatableBoat1x2Entity
            val wide = boat is InflatableBoat2x2Entity
            val basis = boat?.slidePose
            val yaw = Math.toRadians(e.yRot.toDouble())
            val ax = basis?.forward?.x ?: -sin(yaw); val ay = basis?.forward?.y ?: .0; val az = basis?.forward?.z ?: cos(yaw)
            val bx = basis?.right?.x ?: cos(yaw); val by = basis?.right?.y ?: .0; val bz = basis?.right?.z ?: sin(yaw)
            val orientation = if (dx*ax+dy*ay+dz*az < 0) -1 else 1
            val id = e.uuid.leastSignificantBits xor e.uuid.mostSignificantBits
            val local = player === e || player.vehicle === e
            if (fx.minimal && !local) continue
            val steps = ceil(length / .32).toInt().coerceIn(1, 12)
            val turn = if (boat == null) .0 else sin(Math.toRadians((e.yRot-e.yRotO).toDouble()))
            var contacted = false
            var hitX = .0; var hitY = .0; var hitZ = .0
            for (k in 0 until (if (item) 1 else if (wide) 5 else if (boat != null) 4 else 3)) {
                val middle = item || k == 4 || boat == null && k == 2
                val stern = boat != null && k in 2..3
                val side = if (middle) .0 else if (k%2 == 0) -1.0 else 1.0
                val across = e.bbWidth * (if (boat != null) .435 else .41) * side
                val along = if (boat == null) .0 else orientation * (if (stern) -.78 else .82)
                val x = e.x + bx*across + ax*along; val z = e.z + bz*across + az*along
                val y = e.y + by*across + ay*along + if (boat != null) .0625 else .12
                var hit = false
                // Test the swept footprint from newest to oldest, not a line between two emitters.
                for (j in 0 until steps) {
                    val t = j.toDouble()/steps
                    if (grid.contact(input,p,x-dx*t,y-dy*t,z-dz*t,if (item) .25 else if (boat == null) .37 else .43,middle && boat == null && !item)) {
                        hit = true; break
                    }
                }
                if (!hit && boat == null && !item) {
                    val h = e.bbHeight.toDouble()
                    hit = grid.contact(input,p,x,e.y+h*(if (middle) .47 else .82),z,max(.3,h*.28),true)
                }
                if (!hit) continue
                val ux = dx*20-p.vx; val uy = dy*20-p.vy; val uz = dz*20-p.vz
                val relative = sqrt(ux*ux+uy*uy+uz*uz)
                if (length < .001 && relative < .1) continue
                if (contacted && (p.x-hitX).pow(2)+(p.y-hitY).pow(2)+(p.z-hitZ).pow(2) < .004) continue
                val f = p.field
                val route = if (f != null) route(f,f.sample(p.s) ?: continue) else p.run
                val power = (.4+max(relative,if (local) startSpeed else .0)/22 + length*.45).coerceAtMost(1.5)
                if (f == null) {
                    // Water striking a shoulder is deflected off the body, not launched through it.
                    p.vx = dx * 12 + p.vx * .16; p.vz = dz * 12 + p.vz * .16
                    p.vy = max(.0,dy * 12 + p.vy * .12)
                }
                if (!contacted) {
                    phases.emit(id xor 506L,tick,0.0,fx.density,fx.rate,fx.distance(p))
                    if (phases.first && phases.tier < 2) {
                        // Loading a fast stream underneath a stationary entity is not a new fall.
                        if (f != null && (dy < -.08 || length > .075 && power >= .6 || local && startSpeed > 4)) {
                            val scale = when { item -> .49; wide -> 1.18; boat != null -> .95; else -> .76 }
                            impact(route,id,tick*11,power,scale,local,false)
                        } else fx.request(p,route,id,DROP,tick*11,power=power,priority=local)
                        WaterSlideSoundManager.play(p.x,p.y,p.z,if (p.fluid.category == FluidCategory.LAVA) SoundEvents.LAVA_POP else SoundEvents.PLAYER_SPLASH,power*.6)
                    }
                }
                contacted = true; hitX = p.x; hitY = p.y; hitZ = p.z
                if (fx.minimal || item) break
                val spacing = when { middle && wide -> .8; stern -> if (wide) .5 else .7; wide -> .3; boat != null -> .4; else -> .52 }
                val stride = if (f == null) max(length, relative/20) else length
                val cross = bx*(p.ny*p.tz-p.nz*p.ty) + by*(p.nz*p.tx-p.nx*p.tz) + bz*(p.nx*p.ty-p.ny*p.tx)
                val dir = if (cross < 0) -side else side
                val channel = id * 31 + k + 1
                val outside = if (turn*side*orientation > .0) min(.5,abs(turn)*2) else .0
                trail(channel,route,id,stride,spacing/(1+outside),if (stern && f != null) WAKE else DROP,dir,power+outside,local,if (wide && stern) 1.4 else 1.0)
            }
        }
        if (!fx.minimal) input.cargo(cargoVisitor)
    }

    private fun trail(channel: Long, route: Long, id: Long, travel: Double, spacing: Double, kind: Int,
                      dir: Double, power: Double, local: Boolean, scale: Double) {
        val slot = mix(channel) and history.lastIndex
        val field = p.field
        val prev = previousS[slot]; val prevL = previousSide[slot]
        val continuous = field != null && history[slot] == channel && previousTick[slot] == tick-1 &&
            previousEdge[slot] == field.edge && abs(p.s-prev) <= 4 && field.sample(prev) === field.sample(p.s)
        previousS[slot] = p.s; previousTick[slot] = tick; previousSide[slot] = p.lateral
        previousEdge[slot] = field?.edge; history[slot] = channel
        val distance = if (continuous) abs(p.s-prev) else travel
        val n = phases.emit(channel,tick,distance / (2*spacing),fx.density,fx.rate,fx.distance(p))
        repeat(n) { j ->
            val t = (j+1.0)/n
            val a = if (continuous) {
                if (!sample.sample(input,field,prev+(p.s-prev)*t,prevL+(p.lateral-prevL)*t)) return@repeat
                sample
            } else p
            fx.request(a,route,id,kind,tick*103 + channel + j,dir,power,local,scale=scale)
        }
    }

    private fun cargo(id: Long, edge: SlideEdgeKey, arc: Double) {
        val f = ClientFlowViews.field(edge) ?: return
        val span = f.sample(arc) ?: return
        if (!p.sample(input,f,arc,.5)) return
        trail(id xor 0x1a391L,route(f,span),id,0.0,1.45,DROP,0.0,.55,false,.58)
    }

    private fun intake(f: SlideSurfaceField, span: WetSpan, id: Long, route: Long) {
        val arc = SplashMotion.intake(span.s0,span.s1,span.flowSign)
        if (!p.sample(input,f,arc,.5)) return
        val e = SplashMotion.energy(p.speed)
        val power = .51 + .48*e + min(.28,span.fluxQ*.14)
        val d = fx.distance(p)
        val n = flow(id,SplashMotion.intakeRate(e,span.fluxQ),d)
        repeat(n) { j ->
            val ordinal = phases.ordinal+j
            val s = SplashMotion.intakeArc(span.s0,span.s1,span.flowSign,id,ordinal)
            val side = .25 + .5*SplashMotion.across(id,ordinal)
            if (!p.sample(input,f,s,side)) return@repeat
            val layer = when (ordinal and 7) {
                0, 4 -> BOIL
                3 -> if (d < 16) FIZZ else ARC
                6 -> MIST
                else -> ARC
            }
            val scale = when (layer) {
                BOIL -> min(1.1,1.4*p.width*min(side,1-side))
                FIZZ -> 1.32
                MIST -> 1.1
                else -> .84
            }
            val angle = if (layer == ARC) span.flowSign*PI*.5 - PI*.5 + ((mix(id+ordinal) and 255)/255.0-.5)*2.6 else .0
            fx.request(p,route,id,layer,tick*7+j,angle,power,scale=scale,stream=true)
        }
    }

    /** Open and covered tubes share the solver's clipped waterline. Rotate the first section and
     * first side so a crowded view never permanently favours the same end or bank. */
    fun rims(grid: FxContactGrid) {
        if (fx.minimal || grid.rimCount == 0) return
        val eye = fx.camera.position
        val offset = (SplashMotion.along(0x1e4bL,tick.toInt())*grid.rimCount).toInt()
        for (n in 0 until grid.rimCount) {
            if (!fx.budget.acceptsRim) break
            val group = (offset+n)%grid.rimCount
            val start = grid.rimGroups[group]; val end = grid.rimGroups[group+1]
            val f = grid.rimFields[start] ?: continue
            val index = grid.rimSpans[start]; val span = f.wetSpans[index]
            val key = FxKeys.channel(edgeKey(f.edge),span.runId,index)
            grid.rims.emit(start,end,key,grid.rimSections[group],rimPhases,tick,fx.density,fx.rate,
                eye.x,eye.y,eye.z,p) { i,side,source,id,ordinal ->
                val a = grid.rimSamples[i] ?: return@emit
                if (!p.rim(input,f,grid.rimArcs[i],side,a)) return@emit
                val e = SplashMotion.energy(p.speed)
                val size = SplashMotion.rimScale(id,ordinal,false) + .18*e
                // N × T points right even in reverse flow. Throw both banks into the trough.
                val layer = if (f.edge.space is FlowSpaceKey.Main) SplashMotion.rimLayer(e) else SKIM
                fx.request(p,key,source,layer,id+ordinal,1.0-2*side,.55+e*.72,
                    scale=size,maxTicks=7,stream=true,rim=true)
            }
        }
    }

    private fun bends(f: SlideSurfaceField, span: WetSpan, key: Long, route: Long) {
        if (span.maxSpeed < 4 || span.arc.length < .02) return
        val sections = span.sections
        // The bank sign is a shortlist, not a substitute for measuring horizontal curvature.
        val count = max(1, sections.size)
        var score = .0; var s = .0; var bank = .0
        for (i in 0 until count step max(1,count/64)) {
            val a = sections.getOrNull(i)
            val value = if (a == null) 1.0 else (abs(a.bankIntensity)+abs(a.slope)*.35)*a.speed
            if (value > score) { score = value; s = a?.s ?: (span.s0+span.s1)*.5; bank = a?.bankIntensity ?: .0 }
        }
        if (score <= 0) return
        val h = min(.38,span.arc.length*.24)
        s = s.coerceIn(span.s0+h,span.s1-h)
        if (!earlier.sample(input,f,s-h,.5) || !later.sample(input,f,s+h,.5)) return
        val kx = (later.tx-earlier.tx)/(2*h); val kz = (later.tz-earlier.tz)/(2*h)
        val speed = abs(earlier.speed); val push = speed*speed*hypot(kx,kz)/9.81
        if ((push < .28 && abs(bank) < .1) || speed < 5) return
        // In increasing-s coordinates, N × T points from lateral 0 towards lateral 1.
        val curvature = (earlier.ny*earlier.tz-earlier.nz*earlier.ty)*kx +
            (earlier.nx*earlier.ty-earlier.ny*earlier.tx)*kz
        val side = SplashMotion.outerSide(bank,curvature)
        if (!p.sample(input,f,s,side)) return
        val id = key xor 0x6688L
        val energy = SplashMotion.energy(p.speed)
        val power = min(1.0,max(push*.45,abs(bank)))*energy
        val n = flow(id,SplashMotion.bendRate(energy,power))
        val sign = side*2-1
        repeat(n) { j ->
            val ordinal = phases.ordinal+j
            val arc = SplashMotion.bendArc(span.s0,span.s1,s,id,ordinal)
            if (!p.sample(input,f,arc,SplashMotion.rimSide(side,id,ordinal))) return@repeat
            val size = SplashMotion.rimScale(id,ordinal,true)
            fx.request(p,route,id,SKIM,tick*7+j,sign,.74+power*.88,scale=size,stream=true)
        }
    }

    private fun jet(f: SlideSurfaceField, jet: JetExitInfo, edge: Long, index: Int) {
        val points = jet.flight
        if (jet.fluxQ <= 0) return
        val span = f.wetSpans.firstOrNull { it.runId == jet.runId && it.arc.contains(jet.s,true) && it.fluidKey == jet.fluid.key }
        val route = if (span != null && span.sourceId != 0L) span.sourceId else edge
        val id = FxKeys.channel(edge,jet.runId,index.inv())
        if (points.size < 2 || !JetProfile.sample(jet,.5,.0,strip)) return
        val end = points.last()
        p.flight(jet,strip,.5)
        val lip = flow(id,SplashMotion.lipRate(SplashMotion.energy(p.speed)))
        repeat(lip) { k -> strand(jet,route,id,phases.ordinal+k,.0,tick*7+k) }
        // The sample that controls LOD is stable. Actual releases walk the two moving edges and
        // the underside at different distances, including on a reverse or carrier-mounted launch.
        if (!JetProfile.sample(jet,.5,.5,strip)) return
        p.flight(jet,strip,.5)
        val distance = fx.distance(p)
        val air = flow(id+37,SplashMotion.strandRate(p.speed,p.vy,p.width,end.distance,distance),distance)
        if (air > 0) {
            val limit = SplashMotion.strandLimit(points,{ it.time },{ it.distance })
            if (limit > .0) repeat(air) { k ->
                val ordinal = phases.ordinal+k
                strand(jet,route,id+37,ordinal,SplashMotion.strandAlong(ordinal,limit,id+37),tick*7+k+41)
            }
        }
        if (jet.impact != JetImpact.POOL && jet.impact != JetImpact.WALL && jet.impact != JetImpact.SLIDE) return
        if (jet.impact != JetImpact.POOL && end.normal == null) return
        if (!JetProfile.sample(jet,.5,1.0,strip)) return
        p.flight(jet,strip,.5,impact=true)
        val normalSpeed = -(p.vx*p.nx+p.vy*p.ny+p.vz*p.nz)
        if (normalSpeed <= .0) return
        val power = SplashMotion.impactPower(normalSpeed,jet.fluxQ)
        val scale = (.59 + sqrt(jet.fluxQ)*.29).coerceAtMost(1.26)
        landing(route,id+51,power,scale,jet=jet)
    }

    private fun strand(jet: JetExitInfo, route: Long, id: Long, ordinal: Int, along: Double, seed: Long) {
        val side = SplashMotion.strandSide(ordinal,id,lip=along == .0)
        if (!JetProfile.sample(jet,side,along,strip)) return
        val remaining = SplashMotion.remaining(jet.flight.last().time,strip.time)
        if (remaining < 2 || strip.width < .01) return
        val bottom = SplashMotion.strandBottom(ordinal)
        p.flight(jet,strip,side,bottom)
        val sign = when (ordinal.mod(3)) { 0 -> -1.0; 1 -> 1.0; else -> .0 }
        val kind = SplashMotion.strandLayer(ordinal,along == .0)
        fx.request(p,route,id,kind,seed,sign,.56+SplashMotion.energy(p.speed),
            scale=SplashMotion.strandScale(strip.width,ordinal),maxTicks=remaining,stream=true,strand=true)
    }
}
