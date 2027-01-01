package net.omori_sunny.create_waterparked.client.parkwork

import com.mojang.math.Transformation
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.BlockModelShaper
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.resources.model.BakedModel
import net.minecraft.client.resources.model.ModelResourceLocation
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.client.ChunkRenderTypeSet
import net.neoforged.neoforge.client.event.ModelEvent
import net.neoforged.neoforge.client.model.BakedModelWrapper
import net.neoforged.neoforge.client.model.QuadTransformers
import net.neoforged.neoforge.client.model.data.ModelData
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.parkwork.*
import org.joml.Matrix4f
import java.util.BitSet
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** Model instances capture their own atlas generation. Ponder without model data retains the reference body. */
internal class SpillwayModel(original: BakedModel,private val generation: Generation) : BakedModelWrapper<BakedModel>(original) {
    override fun getRenderTypes(state: BlockState,random: RandomSource,data: ModelData) = ChunkRenderTypeSet.of(RenderType.cutoutMipped())
    override fun getQuads(state: BlockState?,side: Direction?,random: RandomSource,data: ModelData,type: RenderType?): List<BakedQuad> {
        val shell=data.get(SpillwayShell.MODEL) ?: return originalModel.getQuads(state,side,random,data,type)
        if (side!=null || type!=null && type!==RenderType.cutoutMipped()) return emptyList()
        return generation.quads(shell)
    }

    class Generation(private val pieces: Map<String,List<BakedQuad>>) {
        private val cache=ConcurrentHashMap<SpillwayShell,List<BakedQuad>>()
        fun quads(shell: SpillwayShell) = cache.computeIfAbsent(shell) { s ->
            val mesh=SpillwayMesh<BakedQuad>(s) { name,matrix ->
                val transform=QuadTransformers.applying(Transformation(matrix))
                pieces.getValue(name).map { q ->
                    val copy=transform.process(q)
                    SpillwayMesh.Face(Direction.rotate(matrix,q.direction),copy.vertices,copy)
                }
            }
            val matrix=Matrix4f().translation(.5f,.5f,.5f).rotateY(-s.face.turn*1.5707964f).translate(-.5f,-.5f,-.5f)
            val transform=QuadTransformers.applying(Transformation(matrix))
            val result=mutableListOf<BakedQuad>()
            mesh.build { dir,verts,source ->
                val q=transform.process(BakedQuad(verts,source.tintIndex,dir,source.sprite,source.isShade,source.hasAmbientOcclusion()))
                result+=BakedQuad(q.vertices,q.tintIndex,Direction.rotate(matrix,dir),q.sprite,q.isShade,q.hasAmbientOcclusion())
            }
            result
        }
    }
    companion object {
        private val ids=listOf("floor","lip","back","wall_left","wall_right","rib","flange","neck","neck_long","shoulder").associateWith {
            ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/parkwork/spillway/$it"))
        }
        @Volatile private var current: Generation?=null
        fun preview(shell: SpillwayShell) = current?.quads(shell).orEmpty()
        fun register(event: ModelEvent.RegisterAdditional) = ids.values.forEach(event::register)
        fun bake(event: ModelEvent.ModifyBakingResult) {
            val generation=Generation(ids.mapValues { (_,id) ->
                event.models[id]?.getQuads(null,null,RandomSource.create(0),ModelData.EMPTY,null).orEmpty()
            })
            current=generation
            val blocks=ParkworkRegistry.facilities.filterKeys { it.spillway }.values.map { it.get() }+ParkworkRegistry.cell.get()
            for (block in blocks) for (state in block.stateDefinition.possibleStates) {
                event.models.computeIfPresent(BlockModelShaper.stateToModelLocation(state)) { _,model -> SpillwayModel(model,generation) }
            }
        }
    }

}

/** The atlas is opaque to the mesher: tests can supply the model's pixel faces without baking sprites. */
internal class SpillwayMesh<T>(private val s: SpillwayShell,private val pieces: (String,Matrix4f)->List<Face<T>>) {
    /** Axis-aligned pixel faces. Keep the original four UVs (including sprite shrink and mirrored islands). */
    class Face<T>(val dir: Direction,private val vertices: IntArray,val source: T) {
        val axis=dir.axis.ordinal
        val u=(axis+1)%3; val v=(axis+2)%3
        private val stride=vertices.size/4
        private fun pixel(i: Int,a: Int)=(Float.fromBits(vertices[i*stride+a])*16).roundToInt()
        val plane=pixel(0,axis)
        val a=(0..3).minOf { pixel(it,u) }; val b=(0..3).maxOf { pixel(it,u) }
        val c=(0..3).minOf { pixel(it,v) }; val d=(0..3).maxOf { pixel(it,v) }
        fun cut(x0: Int,x1: Int,y0: Int,y1: Int): IntArray {
            if (x0==a && x1==b && y0==c && y1==d) return vertices
            val verts=vertices.clone()
            for (i in 0..3) {
                val x=if (pixel(i,u)==a) x0 else x1; val y=if (pixel(i,v)==c) y0 else y1
                verts[i*stride+u]=(x/16f).toRawBits(); verts[i*stride+v]=(y/16f).toRawBits()
                for (k in 4..5) {
                    var value=0f
                    for (j in 0..3) {
                        val dx=if (pixel(j,u)==a) b-x else x-a; val dy=if (pixel(j,v)==c) d-y else y-c
                        value+=Float.fromBits(vertices[j*stride+k])*dx*dy
                    }
                    verts[i*stride+k]=(value/((b-a)*(d-c))).toRawBits()
                }
            }
            return verts
        }
    }

    // x + 16*y + 256*z. Two extra Z slices hold just the neighboring structural voxels.
    private val solid=BitSet(18*256)
    private val planes=mutableMapOf<Pair<Direction,Int>,Array<Face<T>?>>()

    /** X-scan each closed part independently before unioning it. Later coplanar materials win. */
    private fun part(name: String,x: Int=0,z: Int=0,orient: Direction=Direction.NORTH,tiled: Boolean=false) {
        val matrix=Matrix4f().translation(x/16f,0f,z/16f)
        if (orient!=Direction.NORTH) {
            matrix.translate(.5f,.5f,.5f)
            if (orient.axis.isVertical) matrix.rotateX(orient.stepY*1.5707964f) else matrix.rotateY(-orient.turn*1.5707964f)
            matrix.translate(-.5f,-.5f,-.5f)
        }
        val volume=BitSet(18*256)
        for (f in pieces(name,matrix)) {
            val us=maxOf(0,f.a) until minOf(f.b,16)
            val vs=maxOf(0,f.c) until minOf(f.d,16)
            if (f.axis==0) {
                fun scan(slice: Int) {
                    for (y in us) {
                        val base=16*y+256*slice
                        volume.flip(base+f.plane.coerceIn(0,16),base+16)
                    }
                }
                for (row in vs) scan(row)
                // Sample the opposite edge of each uninterrupted floor or wall.
                // Skids retain their actual Z span even when they cross a seam.
                val period=if (tiled) s.z1-s.z0 else 0
                if (!s.front && s.z0-1+period in f.c until f.d) scan(16)
                if (!s.back && s.z1-period in f.c until f.d) scan(17)
            }
            // A rib entirely across the seam contributes to the scan, never to this tile's faces.
            val inside=f.plane-if (f.dir.axisDirection==Direction.AxisDirection.POSITIVE) 1 else 0
            if (inside !in 0..15 || us.isEmpty() || vs.isEmpty()) continue
            val grid=planes.getOrPut(f.dir to f.plane) { arrayOfNulls(256) }
            for (j in vs) for (i in us) grid[i+16*j]=f
        }
        solid.or(volume)
    }

    fun build(emit: (Direction,IntArray,T)->Unit) {
        val ribs=when (s.n) { 2 -> listOf(8,24); 3 -> listOf(6,18,30,42); else -> listOf(8) }
        // Translate a full panel outwards for an eight-pixel half cell.
        // The clipper cuts both geometry and UVs at the cell boundary.
        fun offset(first: Int, last: Int) = if (first > 0) first else last - 16
        val x = offset(s.x0, s.x1)
        val z = offset(s.z0, s.z1)
        part("floor", x, z, tiled=true)
        if (s.front) part("lip", x, s.z0)
        if (s.back) part("back", x, s.z1-16)
        for (t in ribs) if (t-s.depth in s.z0-2..s.z1+2) part("rib", x, t-s.depth-8)
        if (s.left) part("wall_left", s.x0, z, tiled=true)
        if (s.right) part("wall_right", s.x1-16, z, tiled=true)
        val structure=if (s.pipes==0) solid else solid.clone() as BitSet
        for (world in Direction.entries) if (s.connected(world)) {
            var d=world
            if (d.axis.isHorizontal) repeat(s.face.turn) { d=d.counterClockWise }
            val long=when (d) {
                Direction.WEST -> s.x0==8; Direction.EAST -> s.x1==8
                Direction.SOUTH -> s.z1==8; Direction.UP -> true; else -> false
            }
            val corner=s.x1-s.x0==8 || s.z1-s.z0==8
            if (corner && long) part("shoulder",orient=d)
            part(if (long) "neck_long" else "neck",orient=d)
            part("flange",orient=d)
        }
        for ((key,grid) in planes) {
            val (dir,p)=key
            // X seams repeat the same (y,z) section. Z seams use the sampled (x,y) slices instead.
            val seam=when {
                dir==Direction.WEST && p==s.x0 && !s.left -> s.x0
                dir==Direction.EAST && p==s.x1 && !s.right -> s.x1-1
                dir==Direction.NORTH && p==s.z0 && !s.front -> 16
                dir==Direction.SOUTH && p==s.z1 && !s.back -> 17
                else -> null
            }
            val outside=seam ?: (p-if (dir.axisDirection==Direction.AxisDirection.NEGATIVE) 1 else 0)
            val blockers=if (seam!=null) structure else solid
            if (seam!=null || outside in 0..15) for (k in grid.indices) {
                val f=grid[k] ?: continue
                val index=(outside shl (4*f.axis)) + (k%16 shl (4*f.u)) + (k/16 shl (4*f.v))
                if (blockers[index]) grid[k]=null
            }
            for (k in grid.indices) {
                val f=grid[k] ?: continue
                val a=k%16; val c=k/16
                var b=a+1; var d=c+1
                while (b<16 && grid[b+c*16]===f) b++
                while (d<16 && (a until b).all { grid[it+d*16]===f }) d++
                for (j in c until d) grid.fill(null,j*16+a,j*16+b)
                emit(dir,f.cut(a,b,c,d),f.source)
            }
        }
    }
}
