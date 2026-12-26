package net.omori_sunny.create_waterparked.content.micro

import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*

object MicroSpillway {
    fun right(face: MicroFace) = MicroFace.entries[(face.ordinal+1)%4]
    fun joins(face: MicroFace, side: MicroFace, otherFace: MicroFace) =
        face == otherFace && face.dy == 0 && side.dy == 0 && side != face && side != face.back

    fun seams(links: Int) = (links ushr 6) and 63
    fun flumes(links: Int) = (links ushr 12) and 63
    fun pipes(links: Int) = (links and 63) and flumes(links).inv()
    fun masks(cell: MicroCell, side: MicroFace, other: MicroCell?): Int = when {
        cell.part == FLUME && cell.mode && cell.face == side -> side.bit
        other == null -> 0
        cell.part == FLUME_SPILLWAY && other.part == FLUME_SPILLWAY && joins(cell.face,side,other.face) -> side.bit shl 6
        !cell.connects(side,other) -> 0
        cell.part == FLUME_SPILLWAY && other.part == FLUME -> side.bit or (side.bit shl 12)
        else -> side.bit
    }

    fun share(q: Int, a: Int, b: Int, width: Int, step: Long): Int {
        val offset = step.mod(width)
        return (((q.toLong()*b+offset)/width) - ((q.toLong()*a+offset)/width)).toInt()
    }
}

internal inline fun MicroCell.connectionMask(here: MicroCoord, cellAt: (MicroCoord) -> MicroCell?): Int {
    var links = 0
    for (d in MicroFace.entries) links = links or MicroSpillway.masks(this,d,cellAt(here.next(d)))
    return links
}
