package net.omori_sunny.create_waterparked.game.cargo

object CargoRules {
    inline fun accept(offered: Int, accepted: Int, simulate: Boolean, commit: (Int) -> Unit): Int {
        require(accepted in 0..offered)
        if (!simulate && accepted != 0) commit(accepted)
        return accepted
    }

    fun crosses(from: Double, to: Double, s: Double) =
        if (to > from) s > from && s <= to else s < from && s >= to

    fun speed(v: Double, flow: Double): Double {
        val next = v + (flow.coerceIn(-48.0, 48.0) - v) * 0.3934693402873666 // 1-exp(-.05/.10)
        return if (next * v < 0 || kotlin.math.abs(next) < 1e-6) 0.0 else next
    }
}
