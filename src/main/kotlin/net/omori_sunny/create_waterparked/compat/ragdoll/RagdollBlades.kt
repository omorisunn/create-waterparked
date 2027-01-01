package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeIndex
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladePass
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess

/** One binding cache per active edge. The sorted index already handles reverse anchors. */
internal class RagdollBlades {
    private class Binding(val station: BladeIndex.Station, val rotor: RagdollRotor)
    private val bindings = ArrayList<Binding>()
    private val active = ArrayList<RagdollRotor>()

    fun refresh(edge: GuideEdge, stations: List<BladeIndex.Station>, partial: Double,
                contacts: RagdollBladeContacts): List<RagdollRotor> {
        active.clear()
        val level = edge.access.level
        for (station in stations) {
            if (!station.bound(level,edge.shape.key)) continue
            val i = active.size
            val old = bindings.getOrNull(i)
            val host = station.be
            val rotor = if (old?.station === station) old.rotor else {
                val context = AttachmentAccess.resolve(level, ModSlideAttachments.CROSS_BLADE,
                    station.pos, host.blockPos, host)?.context ?: continue
                val mesh = RagdollRotor.from(context,station.pos.angle) { point, rpm ->
                    contacts.accept(edge,station,point,rpm)
                }
                val next = Binding(station,mesh)
                if (i == bindings.size) bindings.add(next) else bindings[i] = next
                mesh
            }
            rotor.update(host.bladePhase(),level.gameTime,partial)
            active.add(rotor)
        }
        while (bindings.size > active.size) bindings.removeAt(bindings.lastIndex)
        return active
    }
}

/** A Sable step must never call hurt() while iterating rigid bodies. Queue at most one
 * resolved contact per spindle. All parts still receive all of their own impulses. */
internal class RagdollBladeContacts {
    private class Impact(val edge: GuideEdge, val station: BladeIndex.Station, val world: Vec3,
                         val rpm: Float, val tick: Long)
    private val hits = ArrayList<Impact>()

    fun accept(edge: GuideEdge, station: BladeIndex.Station, point: Vec3, rpm: Float) {
        if (hits.size >= 16 || hits.any { it.station.be === station.be && it.station.revision == station.revision }) return
        hits.add(Impact(edge,station,edge.access.toWorld(point),rpm,edge.access.level.gameTime))
    }

    fun commit(guide: RagdollSlideGuide): Boolean {
        if (hits.isEmpty()) return true
        try {
            if (!RagdollSlideCompat.stillOwnsRoot(guide)) return false
            for (hit in hits) {
                val edge = hit.edge
                if (edge.access.level !== guide.level || guide.level.gameTime-hit.tick !in 0L..1L ||
                    edge.shape.key.space != guide.key.space || edge.field() == null) continue
                CrossBladePass.commitContact(guide.player,edge.shape.key,hit.station,hit.world,hit.rpm)
                if (!RagdollSlideCompat.stillOwnsRoot(guide)) return false
            }
            return true
        } finally { hits.clear() }
    }
}
