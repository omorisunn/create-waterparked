package net.omori_sunny.create_waterparked.content

import org.objectweb.asm.ClassReader
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodInsnNode

/** Catnip reads Minecraft.font in forGoggles. Check the actual hooks without a client bootstrap. */
internal fun Class<*>.goggleCalls(method: String = "addToGoggleTooltip"): List<MethodInsnNode> {
    val node = ClassNode()
    getResourceAsStream("/${name.replace('.', '/')}.class").use {
        ClassReader(checkNotNull(it)).accept(node, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    }
    return node.methods.filter { it.name == method }.flatMap { it.instructions.filterIsInstance<MethodInsnNode>() }
}
