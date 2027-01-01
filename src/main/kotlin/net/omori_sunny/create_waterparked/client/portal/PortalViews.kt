package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import com.simibubi.create.content.trains.track.BezierConnection
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalEnd
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalLink
import java.util.IdentityHashMap
import java.util.WeakHashMap
import net.omori_sunny.create_waterparked.client.flywheel.RenderInputs
import net.omori_sunny.create_waterparked.client.flywheel.connection
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalSection
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentClientIndex
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentRenderer
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentRenderTransform
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.content.attachment.portal.SlidePortal

/** Camera clipping tests eight rays per frame. Resolve the two attachment
 * sites once per tick and sample a moving plot once per render time. */
internal object PortalViews {
    // A link is resolved every tick, but its local wall almost never changes.
    // Cache weakly by host across link refreshes and avoid retaining the world.
    private val walls = WeakHashMap<SlideAttachmentBlockEntity, WallCache>()
    private class WallCache {
        private val inputs = RenderInputs()
        private var stamp = -1L
        private var wall: PortalSection.Wall? = null

        fun attach(level: Level, end: PortalEnd) {
            val key = inputs.record {
                connection(end.curve)
                add(end.t)
                token(end.frame.center)
                token(end.frame.lateral)
                token(end.frame.normal)
                fun endpoint(pos: BlockPos, peer: BlockPos) {
                    val anchor = level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity
                    add(anchor?.radius ?: -1f)
                    token(anchor?.curveProfileFor(peer))
                    token(SlideCurveGeometry.neighborProfile(anchor,peer,anchor?.curveProfiles.orEmpty()))
                }
                endpoint(end.a,end.b)
                endpoint(end.b,end.a)
            }
            if (stamp != key) {
                wall = PortalSection.wall(level,end)
                stamp = key
            }
            end.frame.wall = wall
        }
    }

    private class PairView(val link: PortalLink, val render: SlideAttachmentRenderTransform)
    private val moving = ArrayList<PairView>()
    private val views = ArrayList<PortalTransform>()
    private val sources = ArrayList<PortalEnd>()
    val tubes = IdentityHashMap<BezierConnection,PortalEnd>()
    private var level: Level? = null
    private var tick = Long.MIN_VALUE
    private var revision = Long.MIN_VALUE
    private var fixed = 0
    private var partial = Float.NaN

    fun clear() {
        level = null
        moving.clear()
        tubes.clear()
        views.clear()
        sources.clear()
        fixed = 0
        partial = Float.NaN
    }

    private fun add(transform: PortalTransform, link: PortalLink) {
        // Keep the exit even for a one-way link. Its paired index supplies
        // the far wall and water; only the eligible eye can see a window.
        sources.add(link.source)
        sources.add(link.target)
        views.add(transform)
        views.add(transform.inverse())
    }

    fun stationary(index: Int) = index < fixed
    fun source(index: Int) = sources[index]

    fun current(): List<PortalTransform> {
        val mc = Minecraft.getInstance()
        val here = mc.level ?: return emptyList()
        val index = SlideAttachmentClientIndex
        if (level !== here || revision != index.portalRevision || tick != here.gameTime) {
            clear()
            level = here
            revision = index.portalRevision
            tick = here.gameTime
            for (host in index.portals()) {
                if (host.level !== here || host.isRemoved) continue
                val peer = SlidePortal.peer(host) ?: continue
                if (host.blockPos.asLong() >= peer.blockPos.asLong()) continue
                val link = SlidePortal.resolve(host) ?: continue
                walls.getOrPut(link.source.host,::WallCache).attach(here,link.source)
                walls.getOrPut(link.target.host,::WallCache).attach(here,link.target)
                tubes[link.source.curve] = link.source
                tubes[link.target.curve] = link.target
                val render = SlideAttachmentRenderer.renderTransform(here,link.source.a)
                if (render == null) add(link.transform,link) else moving.add(PairView(link,render))
            }
            fixed = views.size
        }
        if (moving.isEmpty()) return views
        val pt = mc.timer.getGameTimeDeltaPartialTick(false)
        if (pt != partial) {
            partial = pt
            while (views.size > fixed) {
                views.removeAt(views.lastIndex)
                sources.removeAt(sources.lastIndex)
            }
            for (view in moving) {
                val render = view.render
                add(view.link.transform.map(render.point,render.direction),view.link)
            }
        }
        return views
    }
}
