package net.omori_sunny.create_waterparked.content.pool

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.fittedModel
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.image
import kotlin.random.Random

object RinseShowerTest {
    private const val MOD = "create_waterparked"
    private const val ID = "brass_rinse_shower"
    private const val ASSETS = "/assets/$MOD"
    private const val DATA = "/data/$MOD"

    private fun json(path: String): JsonObject = checkNotNull(javaClass.getResourceAsStream(path)) { path }
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    private fun transfers() {
        val tank = RinseMeter()
        check(tank.fill(Int.MAX_VALUE, false) == 2_000 && tank.water == 0)
        check(tank.fill(1_000, true) == 1_000)
        repeat(4) { n ->
            val now = 100L + n * 40
            check(tank.start(now) && !tank.start(now))
            check(tank.rinses == 3 - n && tank.remaining(now + 39) == 1 && tank.remaining(now + 40) == 0)
        }
        check(tank.water == 0 && !tank.start(260))
        tank.restore(Int.MAX_VALUE, Long.MAX_VALUE)
        check(tank.signal == 15 && tank.remaining(0) == 0 && !tank.start(Long.MAX_VALUE))
        tank.restore(-10, -1)
        check(tank.signal == 0 && tank.stopTick == 0L)

        val random = Random(421)
        var supplied = 0L
        var recovered = 0L
        var used = 0L
        repeat(60_000) { now ->
            val amount = random.nextInt(-10, 775)
            val commit = random.nextBoolean()
            val before = tank.water
            when (random.nextInt(4)) {
                0 -> {
                    val moved = tank.fill(amount, commit)
                    check(moved == amount.coerceIn(0, 2_000 - before))
                    if (commit) supplied += moved
                }
                1 -> {
                    val moved = tank.drain(amount, commit)
                    check(moved == amount.coerceIn(0, before))
                    if (commit) recovered += moved
                }
                2 -> if (tank.start(now.toLong())) used += 250
                else -> if (commit) tank.stop() else tank.restore(tank.water, tank.stopTick)
            }
            check(tank.water in 0..2_000 && tank.signal in 0..15)
            check(supplied == recovered + used + tank.water)
        }
    }

    private fun models() {
        val parts = json("$ASSETS/blockstates/$ID.json").getAsJsonArray("multipart").map { it.asJsonObject }
        for ((index, direction) in listOf("north", "east", "south", "west").withIndex()) {
            for (count in 0..8) for (active in listOf(false, true)) {
                val state = mapOf("facing" to direction, "rinses" to count.toString(), "spraying" to active.toString())
                val models = parts.filter { part ->
                    part.getAsJsonObject("when").entrySet().all { (k, value) -> state[k] == value.asString }
                }.map { part ->
                    val apply = part.getAsJsonObject("apply")
                    check(apply["y"].asInt == index * 90)
                    apply["model"].asString.substringAfterLast('/')
                }
                val expected = mutableListOf(ID, if (active) "rinse_on" else "rinse_off")
                if (count > 0) expected.add("rinses_$count")
                check(models.sorted() == expected.sorted())
            }
        }
        for (name in parts.map { it.getAsJsonObject("apply")["model"].asString.substringAfter(':') }.distinct()) {
            val elements = fittedModel(name.removePrefix("block/"))
            check(elements.size == if (name.endsWith("/$ID")) 4 else 1)
            val model = json("$ASSETS/models/$name.json")
            for (texture in model.getAsJsonObject("textures").entrySet()) {
                val path = texture.value.asString
                if (path.startsWith("#")) continue
                image(path)
            }
        }
    }

    private fun resources() {
        for (tag in listOf("minecraft/tags/block/mineable/pickaxe", "create/tags/block/non_movable")) {
            check(json("/data/$tag.json").getAsJsonArray("values").count { it.asString == "$MOD:$ID" } == 1)
        }
        val recipe = json("$DATA/recipe/$ID.json")
        check(recipe.getAsJsonObject("key").getAsJsonObject("S")["item"].asString == "$MOD:showerhead_medium")
        check(recipe.getAsJsonObject("result")["id"].asString == "$MOD:$ID")
        check(json("$DATA/advancement/recipes/redstone/$ID.json").getAsJsonObject("rewards")
            .getAsJsonArray("recipes").single().asString == "$MOD:$ID")
        val pool = json("$DATA/loot_table/blocks/$ID.json").getAsJsonArray("pools").single().asJsonObject
        check(pool.getAsJsonArray("entries").single().asJsonObject["name"].asString == "$MOD:$ID")
        for (locale in listOf("en_us", "zh_cn")) {
            val lang = json("$ASSETS/lang/$locale.json")
            fun text(key: String) = checkNotNull(lang[key]) { key }.asString.also { check(it.isNotBlank()) }
            text("block.$MOD.$ID")
            for (key in listOf("blocked", "dry", "inventory", "plain_bucket", "full", "low", "drain"))
                text("block.$MOD.$ID.$key")
            check(text("block.$MOD.$ID.remaining").contains("%s"))
            for (key in listOf("summary", "condition", "behaviour")) text("item.$MOD.$ID.tooltip.$key")
            val lesson = Lesson.D11
            text("$MOD.ponder.${lesson.key}.header")
            for ((i, line) in lesson.captions.withIndex()) {
                val caption = text("$MOD.ponder.${lesson.key}.text_${i + 1}")
                if (locale == "en_us") check(line == caption)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        transfers()
        models()
        resources()
        println("PASS: 60,000 metered operations, four orientations, all gauges, recipe and bilingual instructions")
    }
}
