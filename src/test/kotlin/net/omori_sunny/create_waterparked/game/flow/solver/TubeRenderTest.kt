package net.omori_sunny.create_waterparked.game.flow.solver

import net.minecraft.world.phys.Vec3
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.client.flywheel.TubeArc
import net.omori_sunny.create_waterparked.client.flywheel.TubeCells
import net.omori_sunny.create_waterparked.client.flywheel.TubeTiles
import net.omori_sunny.create_waterparked.client.flywheel.TubeRings
import net.omori_sunny.create_waterparked.client.flywheel.TubeRims
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideProfile
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal object TubeRenderTest {
    private val x = Vec3(1.0,.0,.0)
    private val y = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)
    private val zero = Vec3.ZERO

    private fun match(a: Double, b: Double, eps: Double = 1e-6) {
        check(abs(a-b) < eps) { "expected $a, got $b" }
    }

    private fun cells() {
        for (n in listOf(2,3,5,8,13,16,17,64,103)) {
            for (start in listOf(0f,.0101f,41f,90f,179f,260.31f,359.875f)) {
                for (width in listOf(.05f,1f,22.5f,90f,179f,270f,360f)) {
                    val spans = ArrayList<Pair<Float,Float>>()
                    TubeCells.visit(start,width,n) { lo,hi,f0,f1,raw0,raw1 ->
                        check(hi > lo && lo >= 0f && hi <= 360f)
                        check(raw0 >= 90f && raw1 <= 450.001f)
                        match((hi-lo).toDouble(),(raw1-raw0).toDouble(),.0001)
                        match((lo % 360f).toDouble(),(raw0 % 360f).toDouble(),.0001)
                        match((hi % 360f).toDouble(),(raw1 % 360f).toDouble(),.0001)
                        check(f1 >= f0)
                        spans.add(f0 to f1)
                    }
                    var high = 0f
                    for ((u,v) in spans.sortedBy { it.first }) {
                        match(high.toDouble(),u.toDouble(),.001)
                        high = v
                    }
                    match(1.0,high.toDouble(),.001)
                }
            }
        }
    }

    private class V(val p: Vec3, val u: Float, val v: Float)

    private fun tiles() {
        for (border in listOf(0f,1f,2f,4f)) for (reverse in listOf(true,false)) {
            for (start in listOf(0f,7.75f,15.5f,16f,24f,123.125f)) {
                for (length in listOf(.25f,8f,12f,16f,33.5f,84f)) {
                    val quads = ArrayList<V>()
                    TubeTiles.quad(zero, x, x.add(z), z, .25f, 36.75f, start, start+length,
                        16, 16, border, reverse) { p,u,v,t ->
                        match(p.z, t.toDouble())
                        check(u in border/16..1f-border/16 && v in border/16..1f-border/16)
                        quads.add(V(p,u,v))
                    }
                    var area = .0
                    for (i in quads.indices step 4) {
                        val a = quads[i]
                        val b = quads[i+1]
                        val c = quads[i+2]
                        val d = quads[i+3]
                        val face = b.p.subtract(a.p).cross(d.p.subtract(a.p)).dot(y)
                        check(if (reverse) face > 0 else face < 0)
                        area += abs(face)
                        match((c.p.x-a.p.x)*36.5,(c.u-a.u)*16.0)
                        match((c.p.z-a.p.z)*length,(c.v-a.v)*16.0)
                    }
                    match(1.0,area)
                }
            }
        }
        var count = 0
        TubeTiles.axis(0f,48f,16,0f) { _,_,lo,hi -> check(lo == 0f && hi == 1f); count++ }
        TubeTiles.axis(3f,3f,16,0f) { _,_,_,_ -> error("zero extent") }
        check(count == 3)
    }

    private fun rings() {
        val custom = FloatArray(SlideProfile.SAMPLES) { 1f + .32f*sin(it*.9).toFloat() }
        val turn = x.add(z).normalize()
        val first = TubeSegmentFrame(zero,z,z,turn,x,y.cross(turn),1f,1.6f,null,custom)
        val next = TubeSegmentFrame(z,z.add(x),turn,x,y.cross(turn),z.reverse(),1.6f,1.2f,custom,custom.reversedArray())
        val frames = listOf(first,next)
        val prefix = FloatArray(3)
        for ((i,f) in frames.withIndex()) prefix[i+1] = prefix[i] +
            TubeArc.length(f.prevSpine,f.currSpine,f.prevTangent,f.currTangent)
        val rings = TubeRings(frames,prefix,4)
        for ((i,f) in frames.withIndex()) for (j in 0..4) {
            val r = rings[i,j]
            check(r === rings[i,j])
            val t = j/4f
            val at = prefix[i] + TubeArcTest.reference(f.prevSpine,f.currSpine,f.prevTangent,f.currTangent,t)
            check(r.arc == at && r.t == t)
            val section = checkNotNull(SlideProfile.blend(f.prevProfile,f.currProfile,t))
            for (angle in listOf(0f,17.5f,97f,242.76f,335f,360f)) {
                val a = Math.toRadians(angle.toDouble())
                val m = SlideProfile.multiplierAt(section,angle)
                val inner = r.point(cos(a).toFloat(),sin(a).toFloat(),angle,true,.25f)
                val outer = r.point(cos(a).toFloat(),sin(a).toFloat(),angle,false,.25f)
                match(inner.distanceTo(r.spine),(r.radius-.1)*m)
                match(outer.distanceTo(inner),.25*m)
                if (i == 0 && j == 4) match(inner.distanceTo(
                    rings[1,0].point(cos(a).toFloat(),sin(a).toFloat(),angle,true,.25f)),.0)
            }
        }
    }

    private fun exposedRims() {
        val stone = ResourceLocation.withDefaultNamespace("stone")
        val glass = ResourceLocation.withDefaultNamespace("glass")
        fun layout(start: Float,vararg parts: Pair<Float,ResourceLocation?>) =
            TubeRims.layout(WaterslideSectorConfig().apply {
                startAngle = start
                for ((angle,block) in parts) sectors += WaterslideSector(newId(),
                    if (block==null) SectorMaterial.OPEN else SectorMaterial.BLOCK,block,SectorType.FIXED,angle)
            })
        val full = layout(180f,360f to stone)
        val open = layout(180f,180f to stone,180f to null)
        val gap = layout(180f,180f to stone,0f to glass)
        val split = layout(321f,97f to stone,61f to null,123f to glass)
        fun caps(a: List<PlacedSector>, b: List<PlacedSector>, rotation: Float=.0f, mirror: Boolean=false) =
            TubeRims.cut(a,b,rotation,mirror) { it==glass }
        check(caps(open,full).isEmpty() && caps(full,full).isEmpty())
        for (neighbor in listOf(open,gap)) {
            check(neighbor.size==2 && neighbor.last().sector.material==SectorMaterial.OPEN)
            for (mirrored in listOf(false,true)) {
                val cuts = caps(full,neighbor,if (mirrored) 180f else 0f,mirrored)
                check(cuts.single().span.let { it.startAngle==360f && it.endAngle==540f })
            }
        }
        val layouts = listOf(full,open,gap,split)
        fun covers(p: PlacedSector,angle: Float) =
            WaterslideSectorLayout.normalize(angle-p.startAngle)<p.endAngle-p.startAngle
        for (a in layouts) for (b in layouts) for (rotation in listOf(.0f,32.75f,-180f,359f)) {
            for (mirror in listOf(false,true)) {
                val cuts = caps(a,b,rotation,mirror)
                for (i in 0 until 720) {
                    val theta = i*.5f+.125f
                    val phi = (theta-rotation)*(if (mirror) -1 else 1)
                    val owner = a.single { covers(it,theta) }.sector.blockId
                    val neighbor = b.single { covers(it,phi) }.sector.blockId
                    val expected = owner!=null && (neighbor==null || neighbor==glass && owner!=glass)
                    check(cuts.count { covers(it.span,theta) }==if (expected) 1 else 0)
                }
            }
        }
        val partial = caps(full,layout(.0f,22.5f to null,337.5f to stone)).single()
        match(partial.multiplier(22.5f,8,null).toDouble(),cos(Math.PI/8))
        val custom = FloatArray(SlideProfile.SAMPLES) { 1f+.2f*sin(it*.8).toFloat() }
        val r0 = SlideProfile.multiplierAt(custom,0f).toDouble()
        val r1 = SlideProfile.multiplierAt(custom,45f).toDouble()
        match(partial.multiplier(22.5f,8,custom).toDouble(),2*r0*r1*cos(Math.PI/8)/(r0+r1))
    }

    fun run() {
        cells()
        tiles()
        rings()
        exposedRims()
        println("PASS: 441 sector grids, 288 tiled faces, two-sided winding, shaped rim seams and 92160 exposure checks")
    }
}
