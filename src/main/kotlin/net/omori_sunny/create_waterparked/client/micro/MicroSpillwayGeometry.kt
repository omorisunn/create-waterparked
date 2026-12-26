package net.omori_sunny.create_waterparked.client.micro

/** Inclusive pixel *edges*, not a range of cells. */
object MicroSpillwayGeometry {
    fun edges(leftJoin: Boolean, rightJoin: Boolean) = (if (leftJoin) 0 else 2)..(if (rightJoin) 16 else 14)
}
