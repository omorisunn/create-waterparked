package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.MicroCell
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroGrid
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.content.micro.MicroRegistry
import net.omori_sunny.create_waterparked.content.micro.MicroWaterparkBlockEntity
import net.omori_sunny.create_waterparked.content.micro.PlainWater
import net.omori_sunny.create_waterparked.content.micro.observeMicroTag
import net.omori_sunny.create_waterparked.content.micro.visualAt
import net.omori_sunny.create_waterparked.content.micro.visualDelta
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.*
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.water.micro.MicroExternalFluidAdapter
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
import net.omori_sunny.create_waterparked.network.flow.FlowPages
import net.omori_sunny.create_waterparked.network.flow.FlowWire
import net.omori_sunny.create_waterparked.network.flow.ReplicatedEdge
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt

/** Registry-dependent checks need real fluid and network codecs. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object FlowGameTests {
    @JvmStatic
    @GameTest(template = "pool_test", batch = "micro_sheet")
    fun deferredMicroSheet(test: GameTestHelper) {
        val hosts = mutableListOf<BlockPos>()
        fun place(pos: BlockPos): MicroWaterparkBlockEntity {
            hosts.add(pos)
            test.setBlock(pos,MicroRegistry.block.get())
            return test.level.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
        }

        // Leave exactly one of the 256 falls for this sheet. Keep this batch
        // separate from other tests sharing the level's hydraulic budget.
        val showers = ArrayList<MicroCell>(255)
        for (x in 0..1) for (y in 1..3) for (z in 1..3) {
            if (showers.size == 255) break
            val host = place(BlockPos(x,y,z))
            repeat(minOf(27,255-showers.size)) { i ->
                check(host.grid.put(i,MicroPartDef.SHOWERHEAD.word(MicroFace.N)))
                showers.add(host.grid[i]!!.apply { water = 10 })
            }
            host.structureChanged()
        }
        val at = BlockPos(3,3,3)
        val wall = at.north().below(2)
        val host = place(at)
        val row = (9..11).map { i ->
            check(host.grid.put(i,MicroPartDef.FLUME_SPILLWAY.word(MicroFace.N)))
            host.grid[i]!!.apply { water = 50 }
        }
        host.structureChanged()
        test.runAfterDelay(2) {
            check(showers.all { it.spilled == 10L })
            check(row.all { it.water == 50 && it.path.isEmpty() })
            test.setBlock(wall,Blocks.STONE)
        }
        test.runAfterDelay(4) {
            val top = 3.0*(test.absolutePos(wall).y+1)
            check(row.sumOf { it.spilled } == 150L && row.all { it.water == 0 })
            for (cell in row) {
                val end = cell.path.last()
                check(abs(end.y-top) < 1e-5) { "A deferred column missed the new wall at y=$top, ended at $end" }
            }
            for (pos in hosts) test.setBlock(pos,Blocks.AIR)
            test.setBlock(wall,Blocks.AIR)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun microSpillwayWake(test: GameTestHelper) {
        val pos = BlockPos(2,2,2)
        val tank = pos.west()
        test.setBlock(tank,AllBlocks.FLUID_TANK.get())
        test.setBlock(pos,MicroRegistry.block.get())
        val host = test.level.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
        val port = MicroFace.W.centerIndex
        val lip = 13
        check(host.install(mapOf(port to MicroPartDef.FLUID_PORT.word(MicroFace.W),
            lip to MicroPartDef.FLUME_SPILLWAY.word(MicroFace.E))))
        fun handler() = checkNotNull(test.level.getCapability(
            Capabilities.FluidHandler.BLOCK,test.absolutePos(tank),Direction.EAST))

        // The empty intake can go to sleep before the neighboring tank is filled.
        test.runAfterDelay(8) {
            check(handler().fill(FluidStack(Fluids.WATER,200),FluidAction.EXECUTE) == 200)
        }
        val slot = MicroFace.U.centerIndex
        test.runAfterDelay(44) {
            check(handler().getFluidInTank(0).isEmpty)
            check(host.grid[port]!!.water == 0 && host.grid[lip]!!.spilled == 200L)
            test.setBlock(pos.above(),Blocks.REDSTONE_BLOCK)
            check(host.install(mapOf(slot to MicroPartDef.COPPER_VALVE.word(MicroFace.E))))
        }
        test.runAfterDelay(50) {
            val valve = checkNotNull(host.grid[slot])
            check(valve.power == 15 && !valve.open)
            test.setBlock(pos.above(),Blocks.AIR)
        }
        test.runAfterDelay(56) {
            val valve = checkNotNull(host.grid[slot])
            check(valve.power == 0 && valve.open)
            test.setBlock(pos,Blocks.AIR)
            test.setBlock(tank,Blocks.AIR)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun microFluidPort(test: GameTestHelper) {
        val pos = BlockPos(2,1,2)
        test.setBlock(pos,MicroRegistry.block.get())
        val host = test.level.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
        val slot = MicroFace.W.centerIndex
        check(host.install(mapOf(slot to MicroPartDef.FLUID_PORT.word(MicroFace.W))))
        val inlet = checkNotNull(MicroExternalFluidAdapter.port(host,Direction.WEST))
        val named = FluidStack(Fluids.WATER,90)
        val label = Component.literal("Blue lagoon")
        named.set(DataComponents.CUSTOM_NAME,label)
        val request = named.copyWithAmount(30)
        check(!inlet.isFluidValid(0,FluidStack.EMPTY))
        check(inlet.fill(named,FluidAction.SIMULATE) == 90 && inlet.getFluidInTank(0).isEmpty)
        check(inlet.fill(named,FluidAction.EXECUTE) == 90)
        named.remove(DataComponents.CUSTOM_NAME)
        check(!inlet.isFluidValid(0,named) && inlet.fill(named,FluidAction.EXECUTE) == 0)
        check(inlet.fill(FluidStack(Fluids.LAVA,10),FluidAction.SIMULATE) == 0)
        check(inlet.fill(request,FluidAction.EXECUTE) == 30)

        val port = checkNotNull(host.grid[slot])
        port.word = port.word or MicroPartDef.MODE
        host.structureChanged()
        check(inlet.getTankCapacity(0) == 0 && inlet.drain(120,FluidAction.EXECUTE).isEmpty)
        val outlet = checkNotNull(MicroExternalFluidAdapter.port(host,Direction.WEST))
        check(outlet.drain(named,FluidAction.EXECUTE).isEmpty)
        val preview = outlet.drain(request,FluidAction.SIMULATE)
        check(preview.amount == 30 && preview.get(DataComponents.CUSTOM_NAME) == label && port.water == 120)
        preview.remove(DataComponents.CUSTOM_NAME)
        check(outlet.drain(request,FluidAction.EXECUTE).amount == 30)
        val last = outlet.drain(120,FluidAction.EXECUTE)
        check(last.amount == 90 && last.get(DataComponents.CUSTOM_NAME) == label)
        check(port.water == 0 && port.content == null)
        test.setBlock(pos,Blocks.AIR)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun microFountainLifecycle(test: GameTestHelper) {
        val pos = BlockPos(2,1,2)
        val absolute = test.absolutePos(pos)
        fun place(face: MicroFace): MicroWaterparkBlockEntity {
            test.setBlock(pos,MicroRegistry.block.get())
            val host = test.level.getBlockEntity(absolute) as MicroWaterparkBlockEntity
            check(host.grid.put(4,MicroPartDef.CREATIVE_PUMP.word(MicroFace.U)))
            check(host.grid.put(13,MicroPartDef.FOUNTAIN_NOZZLE.word(face)))
            host.grid[4]!!.selected = PlainWater
            host.structureChanged()
            return host
        }
        fun running(host: MicroWaterparkBlockEntity): MicroCell {
            val pump = checkNotNull(host.grid[4])
            val nozzle = checkNotNull(host.grid[13])
            check(nozzle.flow == 10 && nozzle.pathFluid == PlainWater && nozzle.path.size >= 2)
            check(pump.throughput == nozzle.water + nozzle.spilled) { "Generated water must remain stored or be paid spray" }
            return nozzle
        }
        val original = place(MicroFace.U)
        val oldNozzle = checkNotNull(original.grid[13])
        var finalVolume = 0L
        test.runAfterDelay(8) {
            val open = running(original).path
            check(open.last().y-open.first().y == 4.0)
            test.setBlock(pos.above(),Blocks.STONE)
        }
        test.runAfterDelay(14) {
            val blocked = running(original)
            check(blocked.flowMask and MicroFace.U.bit != 0)
            check(blocked.path.last().y-blocked.path.first().y < 2.0) { "Cached jet ignored a new ceiling" }
            test.setBlock(pos.above(),Blocks.AIR)
        }
        test.runAfterDelay(20) {
            val open = running(original).path
            check(open.last().y-open.first().y == 4.0)
            finalVolume = oldNozzle.throughput
            test.setBlock(pos,Blocks.AIR)
            place(MicroFace.E)
        }
        test.runAfterDelay(28) {
            val replacement = test.level.getBlockEntity(absolute) as MicroWaterparkBlockEntity
            check(original.isRemoved && replacement !== original && oldNozzle.throughput == finalVolume)
            val horizontal = running(replacement).path
            check(horizontal.last().x-horizontal.first().x == 2.0) { "New nozzle inherited the old host's jet" }
            test.setBlock(pos,Blocks.AIR)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun microBucketComparator(test: GameTestHelper) {
        val pos = BlockPos(2,2,2)
        val sensor = pos.east()
        test.setBlock(sensor.below(),Blocks.STONE)
        test.setBlock(sensor,Blocks.COMPARATOR.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.WEST))
        test.setBlock(pos,MicroRegistry.block.get())
        val host = test.level.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
        check(host.grid.put(0,MicroPartDef.TIPPING_BUCKET.word(MicroFace.W)))
        check(host.grid.put(4,MicroPartDef.CREATIVE_PUMP.word(MicroFace.U)))
        check(host.grid.put(13,MicroPartDef.FOUNTAIN_NOZZLE.word(MicroFace.U)))
        val bucket = checkNotNull(host.grid[0])
        bucket.water = bucket.part.capacity
        host.grid[4]!!.selected = PlainWater
        host.structureChanged()

        // The independent fountain reaches steady flow while the same host
        // still needs to publish the bucket's comparator transitions.
        fun lit() = test.getBlockState(sensor).getValue(BlockStateProperties.POWERED)
        test.runAfterDelay(5) {
            check(lit() && host.analog() == 15)
        }
        test.runAfterDelay(28) {
            check(!lit() && host.analog() == 0 && bucket.water == 0)
            check(host.grid[13]!!.flow == 10)
            test.setBlock(sensor,Blocks.AIR)
            test.setBlock(sensor.below(),Blocks.AIR)
            test.setBlock(pos,Blocks.AIR)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun microPipeBridge(test: GameTestHelper) {
        val middle = BlockPos(2,2,2)
        val top = MicroFace.U.centerIndex
        val bottom = MicroFace.D.centerIndex
        fun place(pos: BlockPos, part: MicroPartDef, vararg slots: Int): MicroWaterparkBlockEntity {
            test.setBlock(pos,MicroRegistry.block.get())
            val host = test.level.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
            for (slot in slots) check(host.grid.put(slot,part.word(MicroFace.U)))
            if (part == MicroPartDef.CREATIVE_PUMP) host.grid[top]!!.selected = PlainWater
            host.structureChanged()
            return host
        }
        fun bridge() = place(middle,MicroPartDef.GLASS_PIPE,bottom,13,top)
        val source = place(middle.below(),MicroPartDef.CREATIVE_PUMP,top)
        val outlet = place(middle.above(),MicroPartDef.FOUNTAIN_NOZZLE,bottom)
        val pump = checkNotNull(source.grid[top])
        val nozzle = checkNotNull(outlet.grid[bottom])
        var pipes = bridge()
        fun stored() = listOf(bottom,13,top).sumOf { pipes.grid[it]!!.water }
        var drained = 0
        fun checkFlow() {
            check(source.connections[top] and MicroFace.U.bit != 0 && outlet.connections[bottom] and MicroFace.D.bit != 0)
            check(nozzle.flow == 10 && nozzle.pathFluid == PlainWater)
            check(pump.throughput == stored()+drained+nozzle.water+nozzle.spilled)
        }
        var stoppedAt = 0L
        test.runAfterDelay(16) {
            checkFlow()
            drained = stored()
            stoppedAt = nozzle.throughput
            test.setBlock(middle,Blocks.AIR)
        }
        test.runAfterDelay(24) {
            check(pipes.isRemoved && source.connections[top] == 0 && outlet.connections[bottom] == 0)
            check(nozzle.flow == 0 && nozzle.path.isEmpty() && nozzle.throughput == stoppedAt)
            check(pump.throughput == drained+nozzle.water+nozzle.spilled)
            pipes = bridge()
        }
        test.runAfterDelay(40) {
            checkFlow()
            check(nozzle.throughput > stoppedAt)
            for (pos in listOf(middle.below(),middle,middle.above())) test.setBlock(pos,Blocks.AIR)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun microVisualDelta(test: GameTestHelper) {
        val pos = BlockPos(-29_999_983,8,21)
        val grid = MicroGrid()
        val slot = 13
        check(grid.put(slot,MicroPartDef.FOUNTAIN_NOZZLE.word(MicroFace.E)))
        val c = checkNotNull(grid[slot])
        val x = 3.0*pos.x
        val source = mutableListOf(MicroPoint(x,24.0,63.0),MicroPoint(x+.5,25.0,63.5),MicroPoint(x+1.0,24.0,64.0))
        c.path = source
        c.pathFluid = PlainWater
        c.water = 10
        c.flow = 10
        val sent = arrayOfNulls<Visual>(27)
        fun delta(t: Long) = grid.visualDelta(pos,1,t,sent)
        val original = checkNotNull(delta(1)).states.single()
        check(original.path[1] == MicroPoint(.5,1.0,.5) && delta(5) == null)
        check(checkNotNull(delta(40)).states.single() === original)

        // Move only the middle point by less than one packed unit. Local path
        // comparisons are exact, even when both render packets round alike.
        source[1] = source[1].copy(x=Math.nextUp(source[1].x))
        val moved = checkNotNull(delta(45)).states.single()
        check(moved != original && moved.packed().contentEquals(original.packed()))
        check(moved.path.first() === original.path.first() && moved.path[1] !== original.path[1])
        source.removeLast()
        val shorter = checkNotNull(delta(49)).states.single()
        check(shorter.path.size == 2 && moved.path.size == 3 && shorter.path[1] === moved.path[1])

        // A joining observer must see the correction even if the host returns
        // to its prior water level before the next normal transmission.
        c.water = 9
        sent.observeMicroTag(slot,c.visualAt(pos,50,sent[slot]))
        c.water = 10
        check(checkNotNull(delta(53)).states.single() == shorter && delta(57) == null)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun scaledContactBins(test: GameTestHelper) {
        val space = FlowSpaceKey.Main(1L, test.level.dimension().location())
        val water = SlideFluidSpec(FluidStack(Fluids.WATER, 1), FluidCategory.WATER)
        val lava = SlideFluidSpec(FluidStack(Fluids.LAVA, 1), FluidCategory.LAVA)
        val x = Vec3(1.0,.0,.0)
        val y = Vec3(.0,1.0,.0)
        val z = Vec3(.0,.0,1.0)
        // Cross a negative grid boundary and a cell boundary at the world edge.
        val start = Vec3(-64.0, -7.625, 28_173_520.0)
        fun edge(id: Long, steps: Int, length: Double, radius: Float = 1f): FrozenEdge {
            val frames = (0..steps).map { n ->
                Frame(n.toFloat()/steps, start.add(z.scale(n*length/steps)), z, x, y, radius)
            }
            return FrozenEdge(SlideEdgeKey(space,id,id+1), frames, WaterslideSectorConfig.defaultConfig(),
                y.scale(-32.0), true, true)
        }
        fun film(a: Double, b: Double, spec: SlideFluidSpec): WetSpan {
            fun sample(s: Double) = SurfaceCrossSection(s, -Math.PI/2, .66, .85, .02, 4.0, .0, .0, thickness = .12)
            return WetSpan(a, b, 1, spec, 4.0, sections = listOf(sample(a),sample(b)))
        }
        val long = edge(1, 1, 128.0)
        val short = edge(3, 128, 128.0)
        val g = mapOf(long.key to long, short.key to short)
        fun point(s: Double, e: FrozenEdge, w: SlideSurfaceField) =
            checkNotNull(SurfaceProfileBuilder.surface(e,w,s,.5)).surface
        val full = SlideSurfaceField(long.key,128.0,1,listOf(film(.0,128.0,water)))
        val breaks = (1..127 step 2).map { film(it.toDouble(),it+1.0,lava) }
        val striped = SlideSurfaceField(short.key,128.0,1,breaks)
        val dry = SlideSurfaceField(long.key,128.0,2,emptyList())
        check(ContactIndex(g, mapOf(long.key to dry)).isEmpty)
        val coarse = ContactIndex(g, linkedMapOf(long.key to full, short.key to striped))
        val fine = ContactIndex(g, linkedMapOf(short.key to striped, long.key to full))
        val alternating = ContactIndex(g, mapOf(short.key to striped))
        // Coincident films have the same depth. Preserve field iteration order across grids.
        for (i in 0 until 256) {
            val s = i*.5
            val pos = point(s, long, full)
            val stripe = striped.sample(s) != null
            check(coarse.at(pos,.08)?.fluid == water)
            check(fine.at(pos,.08)?.fluid == if (stripe) lava else water)
            check(alternating.at(pos,.08)?.fluid == if (stripe) lava else null)
        }
        check(coarse.at(point(128.0, long, full),.3)?.fluid == water)
        val wide = edge(5, 1, 1.0, 20f)
        val broad = SlideSurfaceField(wide.key, 1.0, 1, listOf(film(.0,1.0,water)))
        val broadIndex = ContactIndex(mapOf(wide.key to wide), mapOf(wide.key to broad))
        check(!broadIndex.isEmpty && broadIndex.at(point(.5, wide, broad), .1)?.fluid == water)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun registeredFlow(test: GameTestHelper) {
        val access = test.level.registryAccess()
        val space = FlowSpaceKey.Main(1L, test.level.dimension().location())
        val water = SlideFluidSpec(FluidStack(Fluids.WATER, 1), FluidCategory.WATER)
        val z = Vec3(0.0,.5,-sqrt(.75)); val x = Vec3(-1.0,0.0,0.0); val y = z.cross(x)
        fun edge(a: Long,b: Long,start: Double,end: Double) = FrozenEdge(SlideEdgeKey(space,b,a),
            listOf(Frame(0f,z.scale(-end),z,x,y,1f),Frame(1f,z.scale(-start),z,x,y,1f)),
            WaterslideSectorConfig.defaultConfig(),Vec3(0.0,-32.0,0.0),true,true)
        val parts = listOf(edge(1,2,.0,5.123),edge(2,3,5.123,16.0))
        fun solve(edges: List<FrozenEdge>) = SweptFlowSolver(edges,512.0,.01,.5,30.0).solve(
            listOf(FlowSource(1,water,.05,initialRadial=y.scale(-1.0).add(x.scale(.1)))),1,1,1)
        val split = solve(parts); val whole = solve(listOf(edge(1,3,.0,16.0)))
        val a = split.last().wetSpans.single().sections.first(); val b = whole.single().wetSpans.single().sections.first()
        check(abs(a.speed-b.speed)<1e-6 && abs(a.travelTime-b.travelTime)<1e-6)
        check(abs(split.first().wetSpans.single().sections.first().centerAngle-split.last().wetSpans.single().sections.last().centerAngle)<1e-7)
        val field = split.last(); val exit = field.exits.single()
        val flight = listOf(JetPoint(.0,.0,exit.origin,exit.velocity),JetPoint(.0123,.27,exit.origin.add(.0,-.27,.0),exit.velocity.add(.0,-.3936,.0)))
        val jet = net.omori_sunny.create_waterparked.game.flow.api.JetExitInfo(field.edge,exit.s,exit.origin,exit.velocity,exit.frame,
            water,exit.fluxQ,exit.runId,flight=flight)
        val data = ReplicatedEdge(SlideSurfaceField(field.edge,field.length,1,
            field.wetSpans,1,1,field.junctions,listOf(jet)),parts.last().frames,parts.last().sectors)
        val copy = FlowWire.decode(access,space,FlowWire.encode(access,listOf(data))).single().field
        for ((p,q) in copy.wetSpans.single().sections.zip(field.wetSpans.single().sections))
            check(p.speed.toBits()==q.speed.toBits() && p.travelTime.toBits()==q.travelTime.toBits())
        for ((p,q) in copy.exits.single().flight.zip(flight)) check(p==q && p.time.toBits()==q.time.toBits() && p.distance.toBits()==q.distance.toBits())

        // Compare the point-only collision path with the full renderer sample at a
        // junction, along the straight run, and on the far side of a cell boundary.
        val contacts = ContactIndex(parts.associateBy { it.key }, split.associateBy { it.edge })
        check(!contacts.isEmpty)
        for ((edge, wet) in parts.zip(split)) {
            for (i in 1..39) {
                val s = i * edge.length / 40
                val sample = checkNotNull(SurfaceProfileBuilder.surface(edge, wet, s, .5))
                val hit = checkNotNull(contacts.at(sample.surface, .1)) { "Missed film at $s" }
                check(hit.fluid == water && abs(hit.speed - sample.signedV) < 1e-6)
                check(hit.point.distanceToSqr(sample.surface) < 1e-6)
                check(contacts.at(sample.surface.add(10.0, .0, .0), .1) == null)
            }
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun flowProfileBulge(test: GameTestHelper) {
        // The endpoint products are both 6, but the interpolated product is 12.25
        // halfway along this span. The film crosses y=0 into a different hash cell.
        val space = FlowSpaceKey.Main(1L,test.level.dimension().location())
        val water = SlideFluidSpec(FluidStack(Fluids.WATER,1),FluidCategory.WATER)
        val x = Vec3(1.0,.0,.0); val y = Vec3(.0,1.0,.0); val z = Vec3(.0,.0,1.0)
        fun frame(t: Float, radius: Float, multiplier: Float) = Frame(t,Vec3(.0,7.6,t*.5),z,x,y,
            radius,FloatArray(SlideProfile.SAMPLES) { multiplier })
        val edge = FrozenEdge(SlideEdgeKey(space,1,2),listOf(frame(0f,2f,3f),frame(1f,12f,.5f)),
            WaterslideSectorConfig.defaultConfig(),y.scale(-32.0),true,true)
        val wet = SweptFlowSolver(listOf(edge),512.0,.0,.5,30.0).solve(
            listOf(FlowSource(1,water,.05,9,8.0)),1,1,1).single()
        val sample = checkNotNull(SurfaceProfileBuilder.surface(edge,wet,.25,.5))
        check(sample.surface.y < .0)
        val contacts = ContactIndex(mapOf(edge.key to edge),mapOf(edge.key to wet))
        check(contacts.at(sample.surface,.1)?.fluid == water)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun flowRefillJunctions(test: GameTestHelper) {
        val space = FlowSpaceKey.Main(1L,test.level.dimension().location())
        val water = SlideFluidSpec(FluidStack(Fluids.WATER,1),FluidCategory.WATER)
        val lava = SlideFluidSpec(FluidStack(Fluids.LAVA,1),FluidCategory.LAVA)
        val x = Vec3(1.0,.0,.0)
        val slope = Vec3(.0,-.25,sqrt(.9375))
        fun leg(a: Long, b: Long, tangent: Vec3, distance: Double): FrozenEdge {
            val dir = if (a<b) 1.0 else -1.0
            fun frame(id: Long,t: Float) = Frame(t,tangent.scale(id*distance),tangent.scale(dir),
                x.scale(dir),tangent.cross(x),1.5f)
            return FrozenEdge(SlideEdgeKey(space,a,b),listOf(frame(a,.0f),frame(b,1f)),
                WaterslideSectorConfig.defaultConfig(),Vec3(.0,-32.0,.0),false,false)
        }
        val edges = listOf(leg(1,2,slope,6.0),leg(3,2,slope,6.0),leg(3,4,slope,6.0))
        val sources = (1L..4L).map { FlowSource(it,water,.05,10-it) }
        fun solve(path: List<FrozenEdge>, feeds: List<FlowSource>) =
            SweptFlowSolver(path,512.0,.01,.5,30.0).solve(feeds,1,1,1)
        val fields = solve(edges,sources.reversed())
        val reordered = solve(edges.reversed(),sources).reversed()
        for ((i,field) in fields.withIndex()) {
            val wet = field.wetSpans.single()
            check(wet.flowSign==if (i==1) -1 else 1)
            check(wet.s0==.0 && wet.s1==field.length && wet.sourceId==sources[i].id)
            for (ring in field.junctions) {
                val retry = reordered[i].junctions.single { it.anchor==ring.anchor }
                check(ring.frame==retry.frame && ring.section==retry.section && ring.vertices==retry.vertices)
            }
        }
        for ((i,pair) in fields.zipWithNext().withIndex()) {
            val anchor = i+2L
            val a = pair.first.junctions.single { it.anchor==anchor }
            val b = pair.second.junctions.single { it.anchor==anchor }
            check(a.vertices==b.vertices && a.section==b.section && a.runId!=b.runId)
            check(a.phase>.0 && b.phase==.0)
        }
        // Two genuinely opposed level fronts keep their signs. Missing supply,
        // a finite distance budget and another fluid are never filled over.
        val flat = Vec3(.0,.0,1.0)
        val short = leg(1,2,flat,8.0)
        val meeting = solve(listOf(short),sources.take(2)).single().wetSpans
        check(meeting.size==2 && meeting[0].s1==meeting[1].s0 && meeting[0].flowSign!=meeting[1].flowSign)
        val long = leg(1,2,flat,64.0)
        check(solve(listOf(long),sources.take(2)).single().sample(32.0)==null)
        val different = solve(edges.take(1),listOf(sources[0],sources[1].copy(fluid=lava))).single()
        check(different.sample(different.length)?.fluid==lava)
        val isolated = solve(edges.take(1),listOf(sources[1])).single()
        check(isolated.wetSpans.single().flowSign == -1 && isolated.sample(.0)==null)
        // The second leg uses a reversed primary curve. Its near-mouth point
        // must be on its own side of a tank that splits toward both ends.
        val fork = listOf(short,leg(3,2,flat,8.0))
        val split = solve(fork,listOf(sources[1]))
        for ((i,field) in split.withIndex()) {
            val ring = field.junctions.single()
            val sample = checkNotNull(SurfaceProfileBuilder.surface(fork[i],field,field.length-.03,.5))
            check((sample.surface.z-ring.frame.center.z)*(if (i==0) -1 else 1)>.029)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun flowArbitration(test: GameTestHelper) {
        val access = test.level.registryAccess()
        val space = FlowSpaceKey.Main(1L,test.level.dimension().location())
        val water = SlideFluidSpec(FluidStack(Fluids.WATER,1),FluidCategory.WATER)
        val x = Vec3(1.0,.0,.0); val y = Vec3(.0,1.0,.0); val z = Vec3(.0,.0,1.0)
        val first = Frame(0f,Vec3.ZERO,z,x,y,1f)
        val edge = FrozenEdge(SlideEdgeKey(space,1,2),listOf(first,first.copy(t=1f,center=z.scale(8.0))),
            WaterslideSectorConfig.defaultConfig(),y.scale(-32.0),true,true)
        val solver = SweptFlowSolver(listOf(edge),512.0,.0,.5,30.0)
        fun solve(vararg sources: FlowSource) = solver.solve(sources.toList(),1,1,1).single()
        fun wire(field: SlideSurfaceField) = FlowWire.encode(access,listOf(ReplicatedEdge(field,edge.frames,edge.sectors)))

        // Both paths have exactly representable flux and speed. Their aggregate must
        // agree byte for byte with the single-source shortcut, including the exit.
        val source = FlowSource(1,water,.125,9,8.0)
        val single = solve(source)
        val half = source.copy(q=.0625)
        val combined = solve(half.copy(id=10),half)
        check(single.exits.size == 1 && wire(single).contentEquals(wire(combined)))

        // Aligned ascending and descending paths can share the ordered sample positions.
        // Force a fractional cut against a third flow and check both clipped endpoints.
        for (node in listOf(1L, 2L)) {
            val supply = source.copy(node = node)
            val quarter = supply.copy(q = .03125)
            val feeders = Array(4) { quarter.copy(id = 12L - it) }
            check(wire(solve(supply)).contentEquals(wire(solve(*feeders))))
            val opposing = source.copy(node = 3L - node, id = 20, elapsed = .1375)
            check(wire(solve(supply, opposing)).contentEquals(wire(solve(*feeders, opposing))))
        }

        // Dilution at forks can push a moving source just below the resting
        // threshold. The rebuilt film must not retain its arrival velocities.
        for (node in listOf(1L,2L)) {
            val faint = source.copy(node=node,q=Math.nextDown(1e-10))
            val still = solve(faint)
            val film = still.wetSpans.single()
            check(film.flowSign == 0 && film.fluxQ == faint.q && still.exits.isEmpty())
            check(film.sections.all { it.speed == .0 })
            val moving = solve(faint.copy(q=1e-10)).wetSpans.single()
            check(moving.flowSign == (if (node == 1L) 1 else -1))
        }

        for (lag in listOf(.0,.25)) {
            val opposed = solve(source,source.copy(node=2,id=11,elapsed=lag))
            check(opposed.wetSpans.size == 2 && opposed.exits.isEmpty())
            val (left,right) = opposed.wetSpans
            check(left.flowSign == 1 && right.flowSign == -1 && left.s1 == right.s0)
            // At 8 blocks/s the fronts meet where s/8 = lag + (8-s)/8.
            check(abs(left.s1-(4+4*lag)) < 1e-6)
            check(abs(left.sections.last().travelTime-right.sections.first().travelTime) < 1e-6)
            check(opposed.sample(left.s1) === right)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun pagedFlowSnapshot(test: GameTestHelper) {
        val access = test.level.registryAccess()
        val space = FlowSpaceKey.Main(5L,test.level.dimension().location())
        val key = SlideEdgeKey(space,9,1,3)
        val water = SlideFluidSpec(FluidStack(Fluids.WATER,1),FluidCategory.WATER)
        val tank = FluidStack(Fluids.WATER,750)
        val name = Component.literal("Wave pool")
        tank.set(DataComponents.CUSTOM_NAME,name)
        val marked = SlideFluidSpec(tank,FluidCategory.WATER,1250,313,2,.95)
        tank.remove(DataComponents.CUSTOM_NAME)
        marked.stack.remove(DataComponents.CUSTOM_NAME)
        check(marked.key != water.key && marked.stack.amount == 1 && marked.stack.get(DataComponents.CUSTOM_NAME) == name)

        // A single edge spans multiple packets. Two differently tagged stacks of the
        // same registered fluid must retain their distinct identities after assembly.
        val x = Vec3(1.0,.0,.0); val y = Vec3(.0,1.0,.0); val z = Vec3(.0,.0,1.0)
        val first = Frame(0f,Vec3.ZERO,z,x,y,1f)
        val last = first.copy(t=1f,center=z.scale(16.0))
        fun run(start: Double,fluid: SlideFluidSpec,id: Long) = WetSpan(start,start+8,1,fluid,6.0,fluxQ=.25,runId=id,
            sections=List(321) { i ->
                val s = start+i/40.0
                SurfaceCrossSection(s,-Math.PI/2,.9,.85,.02,6.0,.0,.25,thickness=.05,travelTime=s/6)
            })
        val target = SlideEdgeKey(FlowSpaceKey.Contraption(space.epoch,space.dimension,UUID(42,17),9),7,2,1)
        val flight = listOf(JetPoint(.0,.0,last.center,z.scale(6.0)),
            JetPoint(.125,.75,last.center.add(z.scale(.75)),z.scale(6.0),y))
        val jet = JetExitInfo(key,16.0,last.center,z.scale(6.0),FlowFrame(last.center,z,x,y),marked,.25,2,target,flight,JetImpact.SLIDE)
        val field = SlideSurfaceField(key,16.0,11,listOf(run(.0,water,1),run(8.0,marked,2)),7,9,exits=listOf(jet))
        val shape = FrozenEdge(key, listOf(first, last), WaterslideSectorConfig.defaultConfig(),
            y.scale(-32.0), true, true)
        val bytes = FlowWire.encode(access, listOf(ReplicatedEdge(field, shape.frames, shape.sectors)))
        val pages = FlowWire.encodePages(access, listOf(ReplicatedEdge(field, shape)))
        val reference = FlowPages.split(bytes)
        check(pages.size >= 2 && pages.size == reference.size)
        check(pages.indices.all { pages[it].contentEquals(reference[it]) })
        val assembly = FlowPages.Assembly(pages.size)
        for (i in pages.lastIndex downTo 1) {
            check(!assembly.offer(i, pages[i]))
            check(!assembly.offer(i, pages[i].copyOf(), remaining = 0))
        }
        check(assembly.offer(0, pages.first()))
        check(assembly.bytes == bytes.size && assembly.complete)
        val decoded = FlowWire.decodePages(access, space, assembly)
        val copy = decoded.single().field
        check(copy.edge == key && copy.primaryDirection == key.primaryDirection)
        check(copy.sample(7.999)?.fluid == water && copy.sample(8.0)?.fluid == marked)
        val exit = copy.exits.single()
        check(exit.target == target && exit.target?.primaryDirection == target.primaryDirection)
        check(exit.fluid === copy.wetSpans.last().fluid && exit.flight == flight && exit.impact == JetImpact.SLIDE)
        check(FlowWire.encode(access,decoded).contentEquals(bytes))

        val empty = FlowWire.encodePages(access, emptyList()).single()
        val removal = FlowPages.Assembly(1)
        check(removal.offer(0, empty))
        check(FlowWire.decodePages(access, space, removal).isEmpty())
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun streamingFlowSnapshot(test: GameTestHelper) {
        val access = test.level.registryAccess()
        val space = FlowSpaceKey.Main(8L, test.level.dimension().location())
        val key = SlideEdgeKey(space, 1, 2)
        val z = Vec3(.0,.0,1.0)
        val x = Vec3(1.0,.0,.0)
        val y = Vec3(.0,1.0,.0)
        val first = Frame(0f, Vec3.ZERO, z, x, y, 1f)
        val frames = listOf(first, first.copy(t = 1f, center = z.scale(12.0)))
        fun fluid(i: Int): SlideFluidSpec {
            val stack = FluidStack(Fluids.WATER, 1)
            // Distinct traits may refer to the same fluid key. Rings use the first such id.
            stack.set(DataComponents.CUSTOM_NAME, Component.literal("水道 / ${i % 11}"))
            return SlideFluidSpec(stack, FluidCategory.WATER, 1000 + i)
        }
        val spans = List(12) { i ->
            WetSpan(i.toDouble(), i+1.0, 1, fluid(i), 6.0, sections = List(481) { j ->
                SurfaceCrossSection(i + j/480.0, -Math.PI/2, .9, .85, .02, 6.0, .0, .25)
            })
        }
        val row = spans.last().sections.last()
        val vertex = RingVertex(x, x, y, y, z)
        fun replica(spec: SlideFluidSpec): ReplicatedEdge {
            val ring = JunctionRing(space, 2, 1, 0, FlowFrame(z, z, x, y), row, spec.key,
                listOf(vertex, vertex), .0)
            return ReplicatedEdge(SlideSurfaceField(key, 12.0, 1, spans, junctions = listOf(ring)), frames, null)
        }
        val sample = replica(spans.last().fluid)
        val pages = FlowWire.encodePages(access, listOf(sample))
        check(pages.size > 9)
        val frozen = pages.map { it.copyOf() }
        // Fail after several complete pages. The next write must start with a clean cursor.
        val unknown = SlideFluidSpec(FluidStack(Fluids.LAVA, 1), FluidCategory.LAVA)
        check(runCatching { FlowWire.encodePages(access, listOf(replica(unknown))) }.isFailure)
        // A nested write during the second pass cannot clear the outer writer's buffer.
        var nested = false
        val source = object : AbstractList<ReplicatedEdge>() {
            override val size = 1
            private var passes = 0
            override fun get(index: Int): ReplicatedEdge {
                check(index == 0)
                if (++passes == 2) {
                    val dry = FlowWire.encode(access, emptyList())
                    check(dry.contentEquals(byteArrayOf(0, 0)))
                    nested = true
                }
                return sample
            }
        }
        val repeated = FlowWire.encodePages(access, source)
        check(nested && repeated.size == frozen.size)
        FlowWire.releaseScratch()
        val assembly = FlowPages.Assembly(pages.size)
        for (i in pages.indices.reversed()) {
            check(pages[i].contentEquals(frozen[i]) && repeated[i].contentEquals(frozen[i]))
            check(assembly.offer(i, pages[i]) == (i == 0))
        }
        val copy = FlowWire.decodePages(access, space, assembly).single().field
        check(copy.junctions.single().fluidKey === copy.wetSpans.first().fluid.key)
        check(spans.indices.all { spans[it].fluid == copy.wetSpans[it].fluid &&
            spans[it].sections == copy.wetSpans[it].sections })
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun jetImpactOrder(test: GameTestHelper) {
        val level = test.level
        val access = MainSlideSpaceAccess(level)
        val space = FlowSpaceKey.Main(1L, level.dimension().location())
        val water = SlideFluidSpec(FluidStack(Fluids.WATER, 1), FluidCategory.WATER)
        val start = Vec3.atCenterOf(test.absolutePos(BlockPos(3,3,2)))
        val end = Vec3.atCenterOf(test.absolutePos(BlockPos(1,3,2)))
        val forward = end.subtract(start).normalize()
        val up = Vec3(.0,1.0,.0)
        val left = up.cross(forward)
        val frame = FlowFrame(start,forward,left,up)
        val jet = JetExitInfo(SlideEdgeKey(space,1,2),.0,start,forward.scale(12.0),frame,water,.05)
        fun receiver(id: Long, position: Vec3): FrozenEdge {
            val first = Frame(0f,position,forward,left,up,1.25f)
            val last = first.copy(t = 1f,center = position.add(forward))
            return FrozenEdge(SlideEdgeKey(space,id,id+1),listOf(first,last),
                WaterslideSectorConfig.defaultConfig(),up.scale(-32.0),true,false)
        }
        val target = receiver(3,end)
        val distant = List(12) { i -> receiver(5L+2*i,end.add(left.scale(12.0+i))) }
        val index = JetSweep.MouthIndex(distant+target)
        val receivers = listOf(JetSweep.Receiver(index,access))
        fun fly() = JetSweep.flight(level,access,jet,receivers)

        val open = fly()
        check(open.target == target.key && open.impact == JetImpact.SLIDE)
        check(abs(open.flight.last().position.subtract(end).dot(forward)) < 1e-8)
        val reversed = FrozenEdge(SlideEdgeKey(space,4,3),target.frames.asReversed().map {
            it.copy(t=1f-it.t,tangent=it.tangent.reverse(),lateral=it.lateral.reverse())
        },target.sectors,target.gravity,false,true)
        val flipped = JetSweep.flight(level,access,jet,listOf(JetSweep.Receiver(JetSweep.MouthIndex(listOf(reversed)),access)))
        check(open.target == flipped.target && open.flight == flipped.flight)
        check(!JetSweep.sameFlight(open,flipped)) { "A reversed receiver must publish its new primary order" }
        check(JetSweep.sameFlight(open,fly()))
        // At 12 blocks/s the first .05 s step ends exactly on this plane.
        val lip = receiver(31,start.add(forward.scale(12.0*.05)))
        val endpoint = JetSweep.flight(level,access,jet,listOf(JetSweep.Receiver(JetSweep.MouthIndex(distant+lip),access)))
        check(endpoint.target == lip.key && endpoint.impact == JetImpact.SLIDE)
        check(endpoint.flight.size == 2 && endpoint.flight.last().time == .05)
        val blocker = BlockPos(2,3,2)
        test.setBlock(blocker, Blocks.STONE)
        val blocked = fly()
        check(blocked.target == null && blocked.impact == JetImpact.WALL)
        check(blocked.flight.last().distance < open.flight.last().distance)
        test.setBlock(blocker, Blocks.AIR)
        check(fly().flight == open.flight) { "Removing the wall must restore the original crossing" }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun surfaceRows(test: GameTestHelper) {
        val space = FlowSpaceKey.Main(1L,test.level.dimension().location())
        val water = SlideFluidSpec(FluidStack(Fluids.WATER, 1), FluidCategory.WATER)
        val x = Vec3(1.0,.0,.0); val y = Vec3(.0,1.0,.0); val z = Vec3(.0,.0,1.0)
        val first = Frame(0f,Vec3.ZERO,z,x,y,1.5f)
        val last = first.copy(t = 1f,center = z.scale(4.0))
        val edge = FrozenEdge(SlideEdgeKey(space,1,2),listOf(first,last),WaterslideSectorConfig.defaultConfig(),
            y.scale(-32.0),false,false)
        val section = SurfaceCrossSection(.0,-Math.PI/2,.9,1.3,.02,6.0,.0,.25,thickness=.05)
        for (sign in listOf(-1,1)) for (start in listOf(false,true)) {
            val run = WetSpan(.0,4.0,sign,water,6.0,fluxQ=.2,sections=listOf(section,section.copy(s=4.0)))
            val lip = if (start) first else last
            val tangent = z.scale(sign.toDouble())
            val ringFrame = FlowFrame(lip.center,tangent,x.scale(sign.toDouble()),y)
            // The derivative points downstream. An offset of .025 should blend to zero over one block.
            val vertices = List(25) { i ->
                val v = SurfaceProfileBuilder.vertex(lip,section,(if (sign<0) 24-i else i)/24.0)
                v.copy(surface=v.surface.add(.0,.025,.0),bottom=v.bottom.add(.0,.025,.0),
                    dSurfaceDs=tangent,dBottomDs=tangent)
            }
            val anchor = if (start) edge.key.primaryStart else edge.key.primaryEnd
            val ring = JunctionRing(space,anchor,run.runId,1,ringFrame,section,water.key,vertices,1.0/6)
            val field = SlideSurfaceField(edge.key,4.0,1,listOf(run),geometryRev=1,junctions=listOf(ring))
            for (d in listOf(.0,.25,.5,.75,1.0,1.25)) {
                val s = if (start) d else edge.length-d
                val row = SurfaceProfileBuilder.SurfaceRow(edge,field,run,checkNotNull(SurfaceProfileBuilder.interpolate(run,s)))
                val shift = if (d>=1) .0 else .025*(1-d*d*(3-2*d))
                for (i in 0..24) {
                    val u = i/24.0
                    val local = SurfaceProfileBuilder.vertex(row.frame,section,u)
                    val actual = row.at(u)
                    check(actual.surface.distanceToSqr(local.surface.add(.0,shift,.0)) < 1e-18)
                    check(actual.bottom.distanceToSqr(local.bottom.add(.0,shift,.0)) < 1e-18)
                    val sample = checkNotNull(SurfaceProfileBuilder.surface(edge,field,s,u))
                    check(actual.surface == sample.surface && actual.normal == sample.normal)
                    check(sample.leftEdge == row.at(.0).surface && sample.rightEdge == row.at(1.0).surface)
                }
            }
        }
        test.succeed()
    }
}
