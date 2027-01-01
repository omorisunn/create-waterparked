package net.omori_sunny.create_waterparked.ponder

import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.Tag
import net.omori_sunny.create_waterparked.client.micro.forEachShell
import net.omori_sunny.create_waterparked.client.ponder.catalog.*
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*

object WaterparkPonderCatalogTest {
    @JvmStatic fun main(args: Array<String>) {
        val leisure = setOf(
            "striped_swim_ring", "snorkel_goggles", "sun_parasol", "lifeguard_whistle", "beach_ball",
            "foam_noodle", "brass_water_blaster", "water_balloon", "coke_tube_drink", "melon_ice_pop"
        )
        check(routes.keys.intersect(leisure).isEmpty()) { "Unexpected leisure routes: ${routes.keys.intersect(leisure)}" }
        check(Topic.entries.none { it.name == "P" || it.slug == "park_gear" })
        check(Lesson.entries.none { it.name.startsWith('P') })
        check(routes.getValue("portal_attachment").lessons == listOf(Lesson.A12,Lesson.A0))
        check(Lesson.A12.set == SetPiece.T && Lesson.A12.captions.size == 6)
        check(routes.getValue("roller_conveyor").lessons[1] == Lesson.R1)
        check(Lesson.R1.set == SetPiece.J && Lesson.R1.captions.size == 6)
        check(routes.values.count { Lesson.D0 in it.lessons } == 108)
        check(routes.filterValues { it.lessons.first() == Lesson.D6 }.keys == setOf("brass_scoreboard", "race_card"))
        check(Lesson.D6.set == SetPiece.K && Lesson.D6.captions.size == 6)
        val furniture = setOf("slatted_pool_bench", "brass_cafe_table", "red_sun_lounger",
            "cyan_sun_lounger", "yellow_sun_lounger")
        check(routes.filterValues { it.lessons.first() == Lesson.D7 }.keys == furniture)
        check(Lesson.D7.captions.size == 6 && Lesson.D7.rotation == 180f)
        val booths = setOf("brass_changing_partition", "brass_towel_rail", "red_changing_curtain",
            "cyan_changing_curtain", "yellow_changing_curtain")
        check(routes.filterValues { it.lessons.first() == Lesson.D8 }.keys == booths)
        check(Lesson.D8.captions.size == 6 && Lesson.D8.rotation == 180f)
        check(routes.getValue("brass_rinse_shower").lessons == listOf(Lesson.D11, Lesson.D8, Lesson.D0))
        check(Lesson.D11.set == SetPiece.G && Lesson.D11.captions.size == 7)
        val plunge = setOf("brass_springboard", "brass_deck_handrail")
        check(routes.filterValues { it.lessons.first() == Lesson.D12 }.keys == plunge)
        check(Lesson.D12.set == SetPiece.G && Lesson.D12.captions.size == 6)
        check(routes.getValue("brass_ice_shaver").lessons == listOf(Lesson.D13, Lesson.D7, Lesson.D0))
        val kiosk = checkNotNull(javaClass.getResourceAsStream("/assets/create_waterparked/ponder/${SetPiece.COUNTER.path}.nbt"))
            .use { NbtIo.readCompressed(it, NbtAccounter.create(1024L * 1024)) }
        val counter = kiosk.getList("blocks", Tag.TAG_COMPOUND.toInt())
        check(counter.size == 35 && (0 until counter.size).maxOf {
            counter.getCompound(it).getList("pos", Tag.TAG_INT.toInt()).getInt(1)
        } == 5)
        val cones = setOf("berry_snow_cone", "glow_snow_cone", "melon_snow_cone")
        check(routes.filterValues { it.lessons == listOf(Lesson.D13) }.keys == cones)
        check(Lesson.D13.set == SetPiece.COUNTER && Lesson.D13.captions.size == 8)
        check(routes.getValue("brass_parasol_stand").lessons == listOf(Lesson.D14, Lesson.D7, Lesson.D0))
        check(Lesson.D14.set == SetPiece.G && Lesson.D14.captions.size == 6)
        check(routes.getValue("brass_swim_hoop").lessons == listOf(Lesson.D15, Lesson.D0))
        check(Lesson.D15.set == SetPiece.G && Lesson.D15.captions.size == 6)
        val glasshouse = setOf("brass_skylight", "smoked_brass_skylight", "brass_ridge_light")
        check(routes.filterValues { it.lessons.first() == Lesson.D17 }.keys == glasshouse)
        check(Lesson.D17.set == SetPiece.G && Lesson.D17.captions.size == 6)
        check(routes.getValue("brass_current_jet").lessons == listOf(Lesson.D16, Lesson.D0))
        check(Lesson.D16.set == SetPiece.G && Lesson.D16.captions.size == 7)
        val garden = setOf("glazed_pool_planter", "brass_vine_trellis", "floating_lotus_lantern")
        check(routes.filterValues { it.lessons.first() == Lesson.D18 }.keys == garden)
        check(Lesson.D18.set == SetPiece.G && Lesson.D18.captions.size == 6)
        val pier = setOf("brass_raft_dock", "brass_boat_hook")
        check(routes.filterValues { it.lessons.first() == Lesson.D19 }.keys == pier)
        check(Lesson.D19.set == SetPiece.G && Lesson.D19.captions.size == 6)
        val directory = setOf("brass_directory_board", "brass_directory_post")
        check(routes.filterValues { it.lessons.first() == Lesson.D20 }.keys == directory)
        check(Lesson.D20.set == SetPiece.G && Lesson.D20.captions.size == 6)
        val queue = setOf("red_queue_post", "cyan_queue_post", "yellow_queue_post", "brass_swing_gate")
        check(routes.filterValues { it.lessons.first() == Lesson.D21 }.keys == queue)
        check(queue.all { routes.getValue(it).lessons == listOf(Lesson.D21, Lesson.D5, Lesson.D0) })
        check(Lesson.D21.set == SetPiece.K && Lesson.D21.captions.size == 6)
        val court = setOf("red_beach_target", "cyan_beach_target", "yellow_beach_target",
            "beach_net", "brass_rally_counter", "beach_paddle")
        check(routes.filterValues { it.lessons.first() == Lesson.D10 }.keys == court)
        check(routes.getValue("beach_paddle").lessons == listOf(Lesson.D10))
        check(Lesson.D10.set == SetPiece.COURT && Lesson.D10.captions.size == 7)
        val practice = checkNotNull(javaClass.getResourceAsStream("/assets/create_waterparked/ponder/${SetPiece.COURT.path}.nbt"))
            .use { NbtIo.readCompressed(it, NbtAccounter.create(2L * 1024 * 1024)) }
        val size = practice.getList("size", Tag.TAG_INT.toInt())
        check(size.getInt(0) == SetPiece.COURT.width && size.getInt(2) == SetPiece.COURT.width)
        val courtBlocks = practice.getList("blocks", Tag.TAG_COMPOUND.toInt())
        val courtPalette = practice.getList("palette", Tag.TAG_COMPOUND.toInt())
        check((0 until courtBlocks.size).any { i ->
            val block = courtBlocks.getCompound(i)
            val pos = block.getList("pos", Tag.TAG_INT.toInt())
            pos.getInt(0) == 14 && pos.getInt(1) == 1 && pos.getInt(2) == 8 &&
                courtPalette.getCompound(block.getInt("state")).getString("Name") == "minecraft:red_concrete"
        }) { "Practice court is missing the service mark" }
        val station = setOf("brass_lifeguard_chair", "brass_rescue_reel")
        check(routes.filterValues { it.lessons.first() == Lesson.D9 }.keys == station)
        check(Lesson.D9.set == SetPiece.K && Lesson.D9.captions.size == 6)
        val entrance = setOf("brass_turnstile", "pool_pennants", "waterpark_pass")
        check(routes.filterValues { it.lessons.first() == Lesson.D5 }.keys == entrance)
        check(Lesson.D5.set == SetPiece.G && Lesson.D5.captions.size == 6)
        check(Lesson.D4.set == SetPiece.G && SetPiece.G.path == SetPiece.K.path)
        val template = checkNotNull(javaClass.getResourceAsStream("/assets/create_waterparked/ponder/${SetPiece.G.path}.nbt"))
            .use { NbtIo.readCompressed(it, NbtAccounter.create(2L * 1024 * 1024)) }
        // Ponder builds its initial selection bounds from occupied cells before the first scene instruction.
        // Include the roof (y=6) and the temporary redstone power block (y=7).
        val blocks = template.getList("blocks", Tag.TAG_COMPOUND.toInt())
        val palette = template.getList("palette", Tag.TAG_COMPOUND.toInt())
        check((0 until blocks.size).any { i ->
            val block = blocks.getCompound(i)
            block.getList("pos", Tag.TAG_INT.toInt()).getInt(1) >= 7 &&
                palette.getCompound(block.getInt("state")).getString("Name") != "minecraft:air"
        }) { "The pool lesson cannot show its roof controls" }
        val terrace = setOf("brass_pool_window", "brass_awning_post", "brass_walkway_grate",
            "red_pool_awning", "yellow_pool_awning", "cyan_pool_awning")
        check(routes.filterValues { it.lessons.first() == Lesson.D4 }.keys == terrace)
        for (tool in listOf("floating_lane_rope", "brass_pool_sign"))
            check(routes.getValue(tool).lessons.first() == Lesson.D3)
        for (tool in listOf("brass_stopwatch", "brass_finish_pad", "brass_starting_block"))
            check(routes.getValue(tool).lessons.first() == Lesson.D2)
        for (tool in listOf("rescue_ring", "brass_depth_gauge"))
            check(routes.getValue(tool).lessons == listOf(Lesson.D1))
        check(Lesson.D0.set == SetPiece.K && Lesson.D1.set == SetPiece.K)
        check(Lesson.R3.set == SetPiece.K && SetPiece.K.path == "park/poolside")
        for (boat in listOf("inflatable_boat_1x2", "inflatable_boat_2x2")) {
            check(routes.getValue(boat).lessons.first() == Lesson.R3)
        }
        check(Lesson.B4 in routes.getValue("brass_plier").lessons)
        check(Lesson.B5 in routes.getValue("slide_sketch").lessons)
        check(listOf(Lesson.M0, Lesson.M1, Lesson.M2, Lesson.M3).map { it.captions.size } == listOf(4, 4, 4, 5))
        shells()
        links()
        FixturePonderTest.run()
        PonderRenderTest.main(args)
        println("PASS: leisure routes excluded, boats and tools retained, micro shells, connections and Ponder render order checked")
    }

    private fun shells() {
        fun models(part: MicroPartDef, links: Int = 0) = buildList {
            part.forEachShell(E, links) { name, face -> add(name to face) }
        }
        val single = mapOf(
            GLASS_PIPE to "glass_pipe", BRASS_PUMP to "pump_body", CREATIVE_PUMP to "creative_pump_body",
            COPPER_VALVE to "valve_body", FLUID_PORT to "port", TIPPING_BUCKET to "bucket_frame",
            SHOWERHEAD to "showerhead", FOUNTAIN_NOZZLE to "nozzle", SPLASH_WHEEL to "wheel_frame", RETURN_DRAIN to "drain"
        ) + MicroPartDef.entries.filter { it.fixture != null }.associateWith { it.name.lowercase() }
        check(single.keys + COPPER_PIPE + FLUME + FLUME_SPILLWAY == MicroPartDef.entries.toSet())
        for ((part, name) in single) check(models(part) == listOf(name to E))
        val upright = buildList {
            FOUNTAIN_NOZZLE.forEachShell(U, D.bit) { name, face -> add(name to face) }
        }
        check(upright == listOf("nozzle" to N,"nozzle_rim" to N)) { "The joint must stay on the bottom when aiming up" }
        val spillwayClosed = models(FLUME_SPILLWAY, 0)
        check(spillwayClosed == listOf("spillway" to E, "spillway_left_wall" to E, "spillway_right_wall" to E, "spillway_back_wall" to E))
        val spillwayFull = models(
            FLUME_SPILLWAY,
            ((MicroFace.N.bit or MicroFace.S.bit) shl 6) or MicroFace.W.bit or (MicroFace.W.bit shl 12) or MicroFace.U.bit or MicroFace.D.bit
        )
        check(spillwayFull == listOf(
            "spillway" to E, "spillway_left_join" to E, "spillway_right_join" to E,
            "spillway_back_flume" to E, "spillway_up_pipe" to E, "spillway_down_pipe" to E
        ))
        for (mask in 0..63) {
            val pipe = models(COPPER_PIPE, mask)
            val flume = models(FLUME, mask)
            check(pipe.first() == "pipe_core" to N && pipe.size == 1 + 2 * mask.countOneBits())
            check(flume.first() == "flume_core" to N && flume.size == 5)
            for (face in MicroFace.entries) {
                val linked = mask and face.bit != 0
                check((("pipe_arm" to face) in pipe) == linked)
                check((("pipe_flange" to face) in pipe) == linked)
                if (face.dy == 0) check(((if (linked) "flume_arm" else "flume_wall") to face) in flume)
            }
        }
    }

    private fun links() {
        val left = MicroCoord.of(2, 1, 1)
        val right = left.next(E)
        val pipe = MicroCell(COPPER_PIPE.word(E))
        val joint = MicroCell(COPPER_PIPE.word(E))
        val cells = mapOf(left to pipe, right to joint)
        check(pipe.connectionMask(left, cells::get) == E.bit)
        joint.word = joint.word or (W.bit shl 11)
        check(pipe.connectionMask(left, cells::get) == 0 && joint.connectionMask(right, cells::get) == 0)
        val flume = MicroCell(FLUME.word(S) or MicroPartDef.MODE)
        check(flume.connectionMask(left) { null } == S.bit)
    }
}
