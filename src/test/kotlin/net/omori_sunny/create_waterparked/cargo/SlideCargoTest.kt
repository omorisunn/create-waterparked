package net.omori_sunny.create_waterparked.cargo

import net.omori_sunny.create_waterparked.game.cargo.CargoRules

object SlideCargoTest {
    @JvmStatic fun main(args: Array<String>) {
        var checks = 0
        for (initial in 1..64) for (space in 0..64) {
            var source = initial
            var destination = 64 - space
            val before = source + destination
            fun transfer(simulate: Boolean) = CargoRules.accept(source, minOf(source, space), simulate) {
                source -= it
                destination += it
            }
            repeat(100) {
                check(transfer(true) == minOf(initial, space))
                check(source == initial && destination == 64 - space)
                checks++
            }
            check(transfer(false) == minOf(initial, space))
            check(before == source + destination && destination <= 64 && source >= 0)
            checks++
        }
        check(CargoRules.crosses(3.0, 1.0, 1.0) && !CargoRules.crosses(3.0, 1.0, 3.0))
        check(CargoRules.crosses(1.0, 3.0, 3.0) && !CargoRules.crosses(1.0, 3.0, 1.0))
        check(!CargoRules.crosses(1.0, 1.0, 1.0))
        check(CargoRules.speed(1.0, -30.0) == 0.0 && CargoRules.speed(0.0, -30.0) < 0.0)
        check(CargoRules.speed(0.0, 0.0) == 0.0)
        check(runCatching { CargoRules.accept(5, 6, false) { error("invalid commit") } }.exceptionOrNull() is IllegalArgumentException)
        CargoMotionTest.run()
        println("SlideCargoTest: ${checks + 6} scenarios passed")
    }
}
