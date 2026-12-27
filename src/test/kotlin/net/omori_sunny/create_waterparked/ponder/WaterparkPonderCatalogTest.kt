package net.omori_sunny.create_waterparked.ponder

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
        check(Lesson.R3.set == SetPiece.K && SetPiece.K.path == "park/poolside")
        for (boat in listOf("inflatable_boat_1x2", "inflatable_boat_2x2")) {
            check(routes.getValue(boat).lessons.first() == Lesson.R3)
        }
        check(Lesson.B4 in routes.getValue("brass_plier").lessons)
        check(Lesson.B5 in routes.getValue("slide_sketch").lessons)
        check(listOf(Lesson.M0, Lesson.M1, Lesson.M2, Lesson.M3).map { it.captions.size } == listOf(4, 4, 4, 5))
        shells()
        links()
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
        )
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
