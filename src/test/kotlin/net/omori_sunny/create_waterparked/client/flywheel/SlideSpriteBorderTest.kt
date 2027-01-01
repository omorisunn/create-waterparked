package net.omori_sunny.create_waterparked.client.flywheel

import kotlin.random.Random

object SlideSpriteBorderTest {
    @JvmStatic fun main(args: Array<String>) {
        check(slideSpriteBorder(16, 16) { _, _ -> 0 } == 1)
        check(slideSpriteBorder(32, 32) { _, _ -> 255 } == 8)
        check(slideSpriteBorder(16, 16) { x, y -> if (x < 2 || y >= 13) 128 else 127 } == 3)
        check(slideSpriteBorder(4, 3) { _, _ -> 255 } == 1)
        val random = Random(4813)
        repeat(1024) {
            val w = random.nextInt(3, 65)
            val h = random.nextInt(3, 65)
            val left = random.nextInt(12)
            val top = random.nextInt(12)
            val pixels = List(h) { y -> List(w) { x -> if (x < left || y < top) 255 else random.nextInt(256) } }
            val cols = List(w) { x -> List(h) { y -> pixels[y][x] } }
            fun thickness(line: List<Int>) = line.takeWhile { it >= 128 }.size
            fun edge(lines: List<List<Int>>) = maxOf(lines.minOf(::thickness), lines.minOf { thickness(it.asReversed()) })
            val reference = maxOf(edge(pixels), edge(cols)).coerceIn(1, minOf(8, (minOf(w, h) - 1) / 2))
            check(slideSpriteBorder(w, h) { x, y -> pixels[y][x] } == reference)
        }
        println("Slide borders: 1024 rectangular sprite comparisons passed")
    }
}
