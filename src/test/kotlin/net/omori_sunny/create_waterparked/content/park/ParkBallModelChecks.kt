package net.omori_sunny.create_waterparked.content.park

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.block.model.BlockModel
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.model.obj.ObjMaterialLibrary
import net.neoforged.neoforge.client.model.obj.ObjTokenizer
import net.omori_sunny.create_waterparked.client.park.aimBalloon
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.ASSET
import net.omori_sunny.create_waterparked.content.MachineResourceChecks.MOD
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Parse the OBJ and its material library without starting a client or allocating an atlas. */
internal fun checkBallModel(id: String, diameter: Int, quads: Int, dyed: Int) {
    val root = "$ASSET/models/item/$id"
    val spec = MachineResourceChecks.json("$root.json")
    check(spec.remove("loader").asString == "neoforge:obj")
    check(spec["model"].asString == "$MOD:models/item/$id.obj")
    check(!spec["automatic_culling"].asBoolean && !spec["flip_v"].asBoolean && !spec["emissive_ambient"].asBoolean)
    val model = BlockModel.fromString(spec.toString())
    checkFloatPoses(model)
    for (key in listOf("0", "particle"))
        check(model.getMaterial(key).texture().toString() == "$MOD:block/$id")
    MachineResourceChecks.image("block/$id", 32)

    fun tokens(ext: String) =
        ObjTokenizer(checkNotNull(MachineResourceChecks.javaClass.getResourceAsStream("$root.$ext")))
    val materials = tokens("mtl").use { ObjMaterialLibrary(it) }
    val points = mutableListOf<Vec3>()
    val texture = mutableListOf<Vec3>()
    val edges = mutableSetOf<Pair<Int, Int>>()
    var hasLibrary = false
    var tint: Int? = null
    var tinted = 0
    var volume = .0
    tokens("obj").use { obj ->
        while (true) {
            val line = (obj.readAndSplitLine(true) ?: break).map { checkNotNull(it) }
            when (line[0]) {
                "mtllib" -> {
                    check(!hasLibrary && line[1] == "$MOD:models/item/$id.mtl")
                    hasLibrary = true
                }
                "usemtl" -> {
                    check(hasLibrary)
                    val material = materials.getMaterial(line[1])
                    check(material.diffuseColorMap == "#0")
                    tint = material.diffuseTintIndex
                    check(tint == if (line[1] == "stripe") 0 else -1)
                }
                "v" -> points.add(Vec3(line[1].toDouble(), line[2].toDouble(), line[3].toDouble()))
                "vt" -> {
                    check(line.drop(1).all { it.toDouble() in .0..1.0 })
                    texture.add(Vec3(line[1].toDouble(), line[2].toDouble(), .0))
                }
                "f" -> {
                    check(tint != null && line.size == 5)
                    val indices = line.drop(1).map { it.substringBefore('/').toInt() - 1 }
                    val p = indices.map(points::get)
                    val uv = line.drop(1).map { texture[it.substringAfter('/').toInt() - 1] }
                    check(indices.distinct().size == 4)
                    for (i in indices.indices) check(edges.add(indices[i] to indices[(i + 1) % 4]))
                    val normal = p[1].subtract(p[0]).cross(p[2].subtract(p[0]))
                    check(normal.lengthSqr() > 1e-12 && abs(normal.dot(p[3].subtract(p[0]))) < 1e-7)
                    if (tint == 0) {
                        check(abs(normal.z) > abs(normal.x)) // Only the opposing red panels take dye.
                        tinted++
                    }
                    for (i in 1..2) volume += p[0].dot(p[i].cross(p[i + 1])) / 6
                    // 32px atlas, 16px per block, including the diagonals on sloping faces.
                    for (i in 0..2) for (j in i + 1..3)
                        check(abs(p[i].distanceTo(p[j]) * 16 - uv[i].distanceTo(uv[j]) * 32) < .0001)
                }
                else -> error("Unexpected OBJ token ${line[0]}")
            }
        }
    }
    check(edges.size == quads * 4 && edges.all { (a, b) -> b to a in edges })
    check(tinted == dyed && volume > .0)
    val inset = (16 - diameter) / 32.0
    check(points.minOf { it.x } == inset && points.maxOf { it.x } == 1 - inset)
    check(points.minOf { it.z } == inset && points.maxOf { it.z } == 1 - inset)
    check(points.minOf { it.y } == .0 && points.maxOf { it.y } == 1.0)
}

internal fun checkBalloonFlight() {
    val size = 1f / 3f
    val turn = Quaternionf()
    val seam = Mth.rotLerp(.5f, 179f, -179f)
    check(abs(seam) == 180f)
    for (yaw in listOf(0f, 90f, -90f, 135f, seam)) for (pitch in listOf(0f, 45f, -45f, 90f, -90f)) {
        val pose = PoseStack()
        aimBalloon(pose, turn, size, yaw, pitch)
        pose.scale(size, size, size)
        val model = pose.last().pose()
        val center = model.transformPosition(Vector3f(0f, -2f / 16, 0f))
        check(center.lengthSquared() < 1e-12f)
        val knot = model.transformPosition(Vector3f(0f, .5f, 0f)).normalize()
        val y = yaw * Mth.DEG_TO_RAD
        val p = pitch * Mth.DEG_TO_RAD
        val direction = Vector3f(sin(y) * cos(p), sin(p), cos(y) * cos(p))
        check(knot.dot(direction) < -.99999f)
    }
}
