package net.omori_sunny.create_waterparked.parkwork

import com.google.gson.JsonParser
import net.minecraft.client.renderer.block.model.BlockModel
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.model.obj.ObjMaterialLibrary
import net.neoforged.neoforge.client.model.obj.ObjTokenizer
import net.omori_sunny.create_waterparked.content.micro.MicroCell
import net.omori_sunny.create_waterparked.content.micro.MicroCoord
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.game.water.micro.MicroFallTracer
import net.omori_sunny.create_waterparked.content.parkwork.*
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

internal object FixtureAssetsTest {
    private val assets = File("src/main/resources/assets/create_waterparked")
    private val data = File("src/main/resources/data/create_waterparked")
    private fun json(file: File) = file.reader().use { JsonParser.parseReader(it).asJsonObject }

    private val materials = mapOf("paint" to "create_waterparked:block/parkwork/fixture_panels",
        "copper" to "create:block/copper_underside","brass" to "create:block/brass_block",
        "steel" to "create:block/industrial_iron_block","casing" to "create:block/brass_casing",
        "cog" to "create:block/cogwheel","core" to "create:block/brass_encased_cogwheel_side")
    private fun key(material: String) = if (material == "paint") "panels" else material

    fun run(keys: Map<String,String>) {
        FixtureModelChecks.run()
        for (atlas in listOf("fixture_panels","water_attractions","water_rides","diving_platform","ball_spout","lift_platform","whirlpool_jet","wave_maker","polo_goal","sweeper_jet","water_cannon","mooring_jet")) {
            val image = ImageIO.read(assets.resolve("textures/block/parkwork/$atlas.png"))
            check(image.width == 256 && image.height == 256)
            if (atlas == "polo_goal") {
                // The mesh uses a cutout rope grid. Fully opaque holes
                // would turn the goal into a solid black wall.
                val pixels = image.getRGB(0,0,256,256,null,0,256)
                check(pixels.count { it ushr 24 == 0 } > 200)
                check(pixels.all { it ushr 24 == 0 || it ushr 24 == 255 })
            }
        }
        for (key in listOf("wait","bounds","water","blocked","ball","crowded","occupied","loaded","pass","lob"))
            check(!keys["message.create_waterparked.ball_spout.$key"].isNullOrBlank())
        for (kind in listOf("mooring_jet","wave_maker")) {
            check(keys.keys.none { it.startsWith("message.create_waterparked.$kind.") })
            for (prefix in listOf("","micro_"))
                check(!keys["item.create_waterparked.$prefix$kind.tooltip.behaviour"].isNullOrBlank())
        }
        for (scope in listOf("micro","parkwork")) mesh("$scope/diving_platform_marker",1,5)
        check(keys.keys.none { it.startsWith("message.create_waterparked.diving_platform.") })
        for (item in listOf("micro_diving_platform","diving_platform")) {
            val controls = keys.getValue("item.create_waterparked.$item.tooltip.behaviour")
            check("_Shift_" in controls && "_W_" in controls)
        }
        val material = assets.resolve("models/block/parkwork/fixture.mtl")
        ObjTokenizer(material.inputStream()).use {
            val library = ObjMaterialLibrary(it)
            for (name in materials.keys) check(library.getMaterial(name).diffuseColorMap == "#${key(name)}")
        }
        val pickaxe = json(data.resolve("../minecraft/tags/block/mineable/pickaxe.json"))
            .getAsJsonArray("values").map { it.asString }
        check("create_waterparked:fixture_frame" in pickaxe)
        check("block.create_waterparked.fixture_frame" in keys)
        check("create_waterparked.fixture_obstructed" in keys)
        check("create_waterparked.drench_wait" in keys)
        for (fixture in WaterFixture.entries) for (size in listOf(null) + WorkSize.entries) {
            val id = if (size == null) "micro_${fixture.model}" else fixture.model+"_"+size.name.lowercase()
            val model = if (size == null) "micro/${fixture.model}" else "parkwork/$id"
            val item = assets.resolve("models/item/$id.json")
            val full = "create_waterparked:$id"
            val block = "create_waterparked:block/$model"
            val inventory = json(item)
            check(inventory.get("loader").asString == "neoforge:composite")
            val parts = inventory.getAsJsonObject("children")
            check(parts.getAsJsonObject("base").get("parent").asString == block)
            check(parts.getAsJsonObject("drive").get("parent").asString == "${block}_moving")
            if (fixture == WaterFixture.BUBBLE_LIFT) {
                check(parts.keySet().none { it.startsWith("gear_") })
                for (side in listOf("north","east","south","west")) {
                    val shaft = parts.getAsJsonObject("shaft_$side")
                    if (size == WorkSize.LARGE) check(shaft.get("parent").asString == "create:block/shaft_half")
                    else check(shaft == null)
                }
            }
            // Validate the display transforms outside the client geometry registry.
            inventory.remove("loader")
            inventory.remove("children")
            BlockModel.fromString(inventory.toString())
            val label = if (size == null) "item" else "block"
            check(!keys["$label.create_waterparked.$id"].isNullOrBlank())
            val tooltip = if (size == null) id else fixture.model
            for (section in listOf("summary","condition","behaviour"))
                check(!keys["item.create_waterparked.$tooltip.tooltip.$section"].isNullOrBlank())
            check(json(data.resolve("recipe/$id.json")).getAsJsonObject("result").get("id").asString == full)
            if (size != null) {
                check(full in pickaxe)
                contact(WorkSpec(WorkKind.entries.single { it.fixture == fixture },size))
                val loot = json(data.resolve("loot_table/blocks/$id.json")).getAsJsonArray("pools").single().asJsonObject
                check(loot.getAsJsonArray("entries").single().asJsonObject.get("name").asString == full)
                val variants = json(assets.resolve("blockstates/$id.json")).getAsJsonObject("variants")
                for ((turn,face) in listOf("north","east","south","west").withIndex()) {
                    val state = variants.getAsJsonObject("facing=$face")
                    check(state.get("model").asString == block && state.get("y").asInt == 90*turn)
                }
            }

            // All eight ring apertures are working, independently clipped outlets.
            if (size == null) FixtureClearanceTest.micro(fixture)
            val vertices = mesh(model,size?.span ?: 1,if (fixture == WaterFixture.SPRAY_RING) 51 else 48)
            val rotor = fixture == WaterFixture.SWEEPER_JET || fixture == WaterFixture.BUBBLE_LIFT
            val movingBudget = when (fixture) {
                WaterFixture.BUBBLE_LIFT -> 25+9*8*(size?.span ?: 1)
                WaterFixture.SWEEPER_JET -> 26
                else -> 12
            }
            val moving = mesh("${model}_moving",size?.span ?: 1,movingBudget)
            if (fixture == WaterFixture.LIFT_PLATFORM) for (part in listOf("upper","lower"))
                mesh("${model}_$part",size?.span ?: 1,5)
            verifyRims(fixture,size,if (rotor || fixture == WaterFixture.WATER_CANNON) moving else vertices)
        }
    }

    private fun contact(spec: WorkSpec) {
        val body = FixtureBody(spec)
        var volume = 0.0
        for ((turn,face) in listOf(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST).withIndex()) {
            val solids = spec.cells.flatMap { c ->
                body.shape(turn,c).toAabbs().map { box ->
                    check(box.minX >= 0 && box.minY >= 0 && box.minZ >= 0)
                    check(box.maxX <= 1 && box.maxY <= 1 && box.maxZ <= 1)
                    box.move(c.x.toDouble(),0.0,c.z.toDouble())
                }
            }
            FixtureClearanceTest.full(spec,turn,solids)
            val occupied = solids.sumOf { it.xsize*it.ysize*it.zsize }
            if (turn == 0) volume = occupied
            val shafts = if (spec.kind == WorkKind.BUBBLE_LIFT && spec.size.span == 2) 4*.5*.25*.25 else .0
            check(volume > .1 && volume < spec.size.span*spec.size.span+shafts && abs(occupied-volume)<1e-8)
            val inlet = if (spec.kind.fixture?.topInlet == true) .99 else .01
            check(solids.any { it.contains(.5,inlet,.5) })
            val anchor = net.minecraft.core.BlockPos(-123,80,54)
            val ends = IntArray(spec.jets.size) { (spec.jets[it].end*ParkworkFlow.STEPS).toInt() }
            val reach = ParkworkFlow.fixtureBounds(anchor,face,spec.jets,ends)
            for (jet in spec.jets) {
                for (j in 0..40) {
                    val point = ParkworkFlow.point(jet,jet.end*j/40,face)
                    check(reach.contains(point.add(Vec3.atLowerCornerOf(anchor))))
                }
                val source = ParkworkFlow.point(jet,0.0,face)
                if (spec.kind == WorkKind.SWEEPER_JET || spec.kind == WorkKind.WATER_CANNON && jet.dy > 0.0) {
                    check(solids.none { it.contains(source) }) // moving outlet, never a fixed wall
                    continue
                }
                check(solids.any { it.inflate(1e-6).contains(source) }) { "${spec.id} missing contact $source" }
            }
        }
    }

    // Micro shells are combined into one host model using only unculled quads.
    private fun mesh(model: String, span: Int, budget: Int): List<Vec3> {
        // GeometryLoaderManager is initialised only by a live client.
        val def = json(assets.resolve("models/block/$model.json"))
        check(def.get("loader").asString == "neoforge:obj" && !def.get("automatic_culling").asBoolean)
        check(!def.get("flip_v").asBoolean && def.get("shade_quads").asBoolean)
        check(def.get("model").asString == "create_waterparked:models/block/$model.obj")
        if (model.startsWith("parkwork/polo_goal_") && !model.endsWith("_moving"))
            check(def.get("render_type").asString == "minecraft:cutout")
        val textures = def.getAsJsonObject("textures")
        check(textures.get("particle").asString == "create:block/copper_underside")
        val points = mutableListOf<Vec3>()
        val uv = mutableListOf<Vec3>()
        val unique = hashSetOf<Set<Int>>()
        var angled = 0
        var texels = 0
        var toothTips = 0
        var root = false
        assets.resolve("models/block/$model.obj").bufferedReader().use { reader ->
            check(reader.readLine() == "mtllib create_waterparked:models/block/parkwork/fixture.mtl")
            for (line in reader.lineSequence()) {
                val args = line.split(' ')
                when (args[0]) {
                    "v" -> {
                        val p = Vec3(args[1].toDouble(),args[2].toDouble(),args[3].toDouble())
                        check(abs(p.x-.5) <= span*.5 && abs(p.z-.5) <= span*.5 && p.y in 0.0..1.0) { "$model $p" }
                        points.add(p)
                    }
                    "vt" -> {
                        val t = Vec3(args[1].toDouble(),args[2].toDouble(),0.0)
                        check(t.x in 0.0..1.0 && t.y in 0.0..1.0)
                        uv.add(t)
                    }
                    "usemtl" -> {
                        root = args[1] == "core"
                        val expected = when {
                            args[1] != "paint" -> materials.getValue(args[1])
                            "bubble_lift" in model -> "create_waterparked:block/parkwork/bubble_lift"
                            "mooring_jet" in model -> "create_waterparked:block/parkwork/mooring_jet"
                            "water_cannon" in model -> "create_waterparked:block/parkwork/water_cannon"
                            "sweeper_jet" in model -> "create_waterparked:block/parkwork/sweeper_jet"
                            "polo_goal" in model -> "create_waterparked:block/parkwork/polo_goal"
                            "wave_maker" in model -> "create_waterparked:block/parkwork/wave_maker"
                            "whirlpool_jet" in model -> "create_waterparked:block/parkwork/whirlpool_jet"
                            "lift_platform" in model -> "create_waterparked:block/parkwork/lift_platform"
                            "ball_spout" in model -> "create_waterparked:block/parkwork/ball_spout"
                            "diving_platform" in model -> "create_waterparked:block/parkwork/diving_platform"
                            "surf_pad" in model || "spray_ring" in model -> "create_waterparked:block/parkwork/water_rides"
                            "raft_arch" in model || "drench_tank" in model ||
                                "rocking_trough" in model || "timed_curtain" in model ->
                                "create_waterparked:block/parkwork/water_attractions"
                            else -> materials.getValue("paint")
                        }
                        check(textures.get(key(args[1])).asString == expected)
                        texels = when (args[1]) {
                            "paint" -> 256
                            "cog" -> 32
                            else -> 16
                        }
                    }
                    "f" -> {
                        check(texels > 0 && args.size == 5)
                        val indices = args.drop(1).map { it.substringBefore('/').toInt()-1 }
                        check(indices.distinct().size == 4 && unique.add(indices.toSet()))
                        val p = indices.map { points[it] }
                        if ("bubble_lift" in model) {
                            if (texels == 32 || root) {
                                // The horizontal cog clears both plates and any incoming shaft
                                // through a full revolution, including the corners of each tooth.
                                check(p.all { it.y in 6.0/16..10.0/16 })
                                val edge = span*.5-(if (model.startsWith("micro/")) .25 else .125)/16
                                val radii = p.map { kotlin.math.hypot(it.x-.5,it.z-.5) }
                                check(radii.all { it <= edge+1e-6 })
                                if (radii.all { abs(it-edge) < 1e-6 }) {
                                    check(p.minOf { it.y } == 6.5/16 && p.maxOf { it.y } == 9.5/16)
                                    toothTips++
                                } else if (!root) {
                                    check((radii.max()-radii.min())*16 > 3) { "Shallow gear teeth on $model" }
                                }
                            } else if (!model.endsWith("_moving")) {
                                check(p.all { it.y <= 6.0/16 } || p.all { it.y >= 10.0/16 })
                            }
                        }
                        val n = normal(p)
                        if (maxOf(abs(n.x),abs(n.y),abs(n.z)) < .999) ++angled
                        val t = args.drop(1).map { uv[it.substringAfter('/').toInt()-1] }
                        normal(t)
                        // Stay on the opaque wood strips of Create's cog textures.
                        if (root) check(t.all { it.y*16 in 2.0..6.0 })
                        if (texels == 32) check(listOf(4.0..7.0,12.0..15.0,16.0..19.0).any { strip ->
                            t.all { it.y*32 in strip }
                        })
                        // Isometry on every edge AND diagonal, including tilted
                        // faces. Micro parts use 32 px per block after 1:3 scaling.
                        val scale = if (model.startsWith("micro/")) 32.0/3 else 16.0
                        for (i in 0..2) for (j in i+1..3) {
                            val error = abs(p[i].distanceTo(p[j])*scale - t[i].distanceTo(t[j])*texels)
                            check(error < .0005) { "Incorrect texture scale $model $p: $error px" }
                        }
                    }
                    else -> error("Unexpected OBJ keyword ${args[0]}")
                }
            }
        }
        // Keep the housings square and the inclined necks flush with the water.
        if ("pulse_geyser" in model || "drench_tank" in model || "rocking_trough" in model || "timed_curtain" in model) check(angled == 0)
        else if ("lift_platform" in model)
            check(angled == if (model.endsWith("_moving") || model.endsWith("_upper") || model.endsWith("_lower")) 0 else 3)
        else if ("bubble_lift" in model) {
            if (model.endsWith("_moving")) {
                check(toothTips == 8*span && angled == 16+5*(toothTips-4))
                check(unique.size == 25+9*toothTips)
            } else check(angled == 0 && unique.size == 24)
        }
        else if ("mooring_jet" in model) {
            check(angled == 0)
            check(unique.size == if (model.endsWith("_moving")) 10 else listOf(26,39,45)[span-1])
        }
        else if ("water_cannon" in model) {
            check(angled == 0)
            check(unique.size == if (model.endsWith("_moving")) 11 else if (span == 1) 21 else 36)
        }
        else if ("sweeper_jet" in model) {
            check(angled == 0)
            check(unique.size == if (model.endsWith("_moving")) 26 else 10)
        }
        else if ("polo_goal" in model) check(angled == if (model.endsWith("_moving")) 0 else 3)
        else if ("wave_maker" in model) {
            check(angled == 0)
            check(unique.size == if (model.endsWith("_moving")) 8 else 22)
        }
        else if ("whirlpool_jet" in model) check(angled == if (model.endsWith("_moving")) 0 else 6)
        else if ("ball_spout" in model) check(angled == if (model.endsWith("_moving")) 0 else 5)
        else if ("diving_platform" in model) {
            val ports = if (model.startsWith("micro/")) 1 else 2
            check(angled == if (model.endsWith("_moving") || model.endsWith("_marker")) 0 else 3*ports)
        }
        else if ("spray_ring" in model) check(angled == if (model.endsWith("_moving")) 0 else 32)
        else if ("surf_pad" in model && !model.endsWith("_moving")) check(angled == 3*span)
        else if ("raft_arch" in model && !model.endsWith("_moving"))
            check(angled == if (model.startsWith("micro/")) 3 else 3*(span+1))
        else if (!model.endsWith("_moving")) check(angled in 4..12)
        check(unique.size in 1..budget) { "$model: ${unique.size} quads, $angled inclined" }
        return points
    }

    private fun normal(p: List<Vec3>): Vec3 {
        val edges = List(4) { p[(it+1)%4].subtract(p[it]) }
        val cross = edges[0].cross(edges[1])
        check(cross.length() > 1e-9) { "Collapsed triangle $p" }
        val n = cross.scale(1/cross.length())
        check(abs(p[3].subtract(p[0]).dot(n)) < 3e-5) { "Bent quad $p" }
        for (i in edges.indices) check(n.dot(edges[i].cross(edges[(i+1)%4])) > 0) { "Folded or collapsed quad $p" }
        return n
    }

    // Each launch point must coincide with a concentric ring in a plane
    // perpendicular to the stream. Test the real micro tracer independently.
    private fun verifyRims(fixture: WaterFixture, size: WorkSize?, points: List<Vec3>) {
        if (fixture == WaterFixture.BUBBLE_LIFT) {
            val lip = points.filter { abs(it.y-15.5/16) < 1e-5 }
            check(lip.size == 4)
            for (jet in fixture.jets(size?.span ?: 0)) {
                val z = .5+jet.z/16
                check(jet.straightUp && lip.any { it.z > z } && lip.any { it.z < z })
                check(lip.all { abs(it.y-jet.y/16) < 1e-5 })
            }
            return
        }
        if (fixture == WaterFixture.MOORING_JET) {
            val scale = if (size == null) 3.0 else 1.0
            for (jet in fixture.jets(size?.span ?: 0)) {
                val rim = Vec3(.5+jet.x*scale/16,jet.y*scale/16,.5+jet.z*scale/16)
                for (dx in listOf(-3.0,3.0)) for (dy in listOf(-3.0,3.0))
                    check(rim.add(dx/16,dy/16,.0) in points)
            }
            return
        }
        if (fixture == WaterFixture.WATER_CANNON) {
            val n = size?.span ?: 0
            val scale = if (n == 0) 3.0 else 1.0
            val barrel = CannonJet.jets(n)
            val hinge = Vec3(.5,CannonJet.PIVOT_Y/16,.5+CannonJet.pivotZ(n)/16)
            val rim = points.filter { abs(it.z-.5-barrel[0].z*scale/16) < 1e-5 }
            check(rim.size == 4)
            for ((slot,jet) in barrel.withIndex()) {
                val a = Math.toRadians(slot*CannonJet.ELEVATION)
                val c = kotlin.math.cos(a)
                val s = kotlin.math.sin(a)
                val expected = Vec3(.5,jet.y*scale/16,.5+jet.z*scale/16)
                val offsets = rim.map {
                    val p = it.subtract(hinge)
                    hinge.add(p.x,c*p.y-s*p.z,s*p.y+c*p.z).subtract(expected)
                }
                check(offsets.reduce(Vec3::add).length() < 1e-5 &&
                    offsets.all { abs(it.lengthSqr()-18.0/256) < 1e-5 && abs(it.y*s-it.z*c) < 1e-5 })
            }
            return
        }
        if (fixture == WaterFixture.SWEEPER_JET) {
            val n = size?.span ?: 0
            for (v in points) check(kotlin.math.hypot(v.x-.5,v.z-.5) < .5*maxOf(1,n))
            val jet = SweeperJet.jets(n,0)[0]
            val half = if (size == null) 2.25 else 2.5+.5*n
            for (x in listOf(-half,half)) for (dy in listOf(-half,half))
                check(Vec3(.5+x/16,(jet.y+dy)/16,.5+jet.z/16) in points)
            return
        }
        if (fixture == WaterFixture.WAVE_MAKER) {
            val lip = 8.0*(size?.span ?: 1)-1
            for (x in listOf(-lip,lip)) for (y in listOf(14.0,16.0))
                check(Vec3(.5+x/16,y/16,.5-lip/16) in points)
            return
        }
        if (fixture.overhead) {
            val n = size?.span ?: 1
            val half = if (fixture == WaterFixture.TIMED_CURTAIN) 7.75 else 6.0
            for (x in listOf(-1,1)) for (z in listOf(-1,1)) {
                check(Vec3(.5+half*x*n/16,.25,.5+1.5*z/16) in points)
                if (fixture == WaterFixture.DRENCH_TANK)
                    check(Vec3(.5+4.25*x/16,(9.25+4.25*z)/16,.5-(5*n+1.5)/16) in points)
            }
            return
        }
        fun ring(center: Vec3, direction: Vec3) {
            val n = direction.normalize()
            val rim = points.map { it.subtract(center) }.filter { abs(it.dot(n)) < 2e-5 && it.length() < .5 }
            check(rim.any { v ->
                val circle = rim.filter { abs(it.length()-v.length()) < 2e-5 }
                circle.size >= 4 && circle.reduce(Vec3::add).length() < 3e-5
            }) { "$fixture $size missing rim at $center facing $n" }
        }
        if (size != null) {
            for (j in fixture.jets(size.span))
                ring(Vec3(.5+j.x/16,j.y/16,.5+j.z/16),Vec3(j.dx,j.dy,j.dz))
            return
        }
        fun MicroPoint.vector() = Vec3(x,y,z)
        val source = MicroCoord.of(0,0,0)
        val cell = MicroCell(MicroPartDef.entries.single { it.fixture == fixture }.word(MicroFace.N))
        val tracer = MicroFallTracer(mapOf(source to cell)) { _,b -> b }
        val steps = if (fixture == WaterFixture.SPRAY_RING) 0L..84L step 12L else 0L..30L step 10L
        for (power in listOf(0,15)) for (tick in steps) {
            cell.power = power
            cell.tipRight = fixture == WaterFixture.ROCKING_TROUGH && power > 0
            val path = checkNotNull(tracer.traceFall(source,cell,0,tick)).path
            val p = path.first().vector()
            val step = path[1].vector().subtract(p)
            val tangent = if (path.size == 2) step else step.scale(4.0).subtract(path[2].vector().subtract(p))
            ring(p,tangent)
        }
    }
}
