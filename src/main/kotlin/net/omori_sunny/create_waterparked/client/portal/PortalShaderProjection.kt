package net.omori_sunny.create_waterparked.client.portal

/** Some shader packs optimise their depth conversions for an axis-aligned
 * near plane. An oblique exit adds X and Y terms to homogeneous W. Dropping
 * them puts a line of W=0 through the slide when the viewer tilts their head.
 * Recognise just this shortcut in Iris's in-memory fragment source. Normal
 * views have zero cross terms and keep the same depth. */
internal object PortalShaderProjection {
    private val function = Regex("""\bvec3\s+ScreenToView\s*\(\s*vec3\s+\w+\s*\)\s*\{""")
    private val position = Regex("""\bvec3\s+p3\s*=""")
    private val shortcut = Regex(
        """\biProjDiag\s*\*\s*p3\s*\.\s*xyzz\s*\+\s*gbufferProjectionInverse\s*\[\s*3\s*](?=\s*;)"""
    )

    // Visual Vibrance 0.3.5a has both global and explicit-matrix overloads.
    // The scalar depth helpers cannot recover XY and are deliberately left alone.
    private val conversion = Regex(
        """\bvec3\s+(screenSpaceToViewSpace|viewSpaceToScreenSpace)\s*\(\s*vec3\s+(screenPosition|viewPosition)\s*(?:,\s*mat4\s+(projInv|proj)\s*)?\)\s*\{[^{}]*}"""
    )
    private val inverse = Regex(
        """\bviewPosition\s*/=\s*(gbufferProjectionInverse|projInv)\[2]\.w\s*\*\s*screenPosition\.z\s*\+\s*\1\[3]\.w(?=\s*;)"""
    )
    private val forward = Regex(
        """\bvec3\s+screenPosition\s*=\s*vec3\(\s*(gbufferProjection|proj)\[0]\.x\s*,\s*\1\[1]\.y\s*,\s*\1\[2]\.z\s*\)\s*\*\s*viewPosition\s*\+\s*\1\[3]\.xyz(?=\s*;)"""
    )

    private fun vibrance(source: String): String = conversion.replace(source) { fn ->
        val code = fn.value
        val toView = fn.groupValues[1] == "screenSpaceToViewSpace"
        val input = if (toView) "screenPosition" else "viewPosition"
        val matrix = fn.groupValues[3].ifEmpty { if (toView) "gbufferProjectionInverse" else "gbufferProjection" }
        if (fn.groupValues[2] != input) return@replace code
        val match = (if (toView) inverse else forward).find(code) ?: return@replace code
        if (match.groupValues[1] != matrix) return@replace code
        // View bob and damage tilt can put XY terms in an ordinary projection.
        // Its Z and W rows still have parallel spatial components, whereas an
        // oblique cut tilts Z independently. The inverse exposes that tilt in W.
        val row = if (toView) "w" else "z"
        val xy = "vec2($matrix[0].$row, $matrix[1].$row)"
        val tilt = if (toView) xy else
            "$xy * $matrix[2].w - vec2($matrix[0].w, $matrix[1].w) * $matrix[2].z"
        val oblique = "any(greaterThan(abs($tilt), vec2(1e-6)))"
        val correction = "($oblique ? dot($xy, $input.xy) : 0.0)"
        val extra = if (toView) correction else "vec3(0.0, 0.0, $correction)"
        code.replaceRange(match.range, "${match.value} + $extra")
    }

    @JvmStatic
    fun restore(source: String?): String? {
        if (source == null) return null
        if ("SPACE_CONVERSIONS_GLSL" in source && "worldTimeCounter" in source && "sunAngularRadius" in source)
            return vibrance(source)
        if ("iProjDiag" !in source || "ScreenToView" !in source ||
            "gbufferProjectionInverse" !in source) return source
        // A different shader can reuse those names or make p3 a vec4.
        // Only edit the recognised straight-line function, never another pass.
        val start = function.find(source)?.range?.last ?: return source
        val end = source.indexOf('}', start)
        if (end == -1) return source
        val body = source.substring(start + 1, end)
        val pos = position.find(body) ?: return source
        val expression = shortcut.find(body, pos.range.last) ?: return source
        val offset = start + 1
        return source.replaceRange(offset + expression.range.first, offset + expression.range.last + 1,
            "gbufferProjectionInverse * vec4(p3, 1.0)")
    }
}
