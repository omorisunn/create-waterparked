package net.omori_sunny.create_waterparked.client.portal

import net.omori_sunny.create_waterparked.mixin.config.WaterparkedMixinPlugin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PortalDrawTest {
    private data class Target(val size: Int)

    @Test fun minecraftTargetAloneDoesNotEnableIrisHook() {
        val plugin = WaterparkedMixinPlugin()
        val target = "com.mojang.blaze3d.pipeline.RenderTarget"
        val mixin = "net.omori_sunny.create_waterparked.mixin.client.iris.IrisPortalMainTargetMixin"
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            for (installed in listOf(false, true)) {
                thread.contextClassLoader = object : ClassLoader(previous) {
                    override fun getResource(name: String) = when {
                        name.startsWith("net/irisshaders/iris/") && !installed -> null
                        else -> super.getResource("java/lang/Object.class")
                    }
                }
                assertEquals(installed, plugin.shouldApplyMixin(target, mixin))
            }
        } finally {
            thread.contextClassLoader = previous
        }
    }

    @Test fun onlyWrappedWorldTargetReceivesTheMainBinding() {
        val binding = PortalTarget<Target>()
        val main = Target(640)
        val shadow = Target(640)
        assertFalse(binding.matches(main))
        binding.during(main) {
            assertTrue(binding.matches(main))
            assertFalse(binding.matches(shadow))
        }
        assertFalse(binding.matches(main))
    }

    @Test fun nestedShaderAndPlainViewsRestoreThePreviousTarget() {
        val binding = PortalTarget<Target>()
        val outer = Target(640)
        val inner = Target(160)
        binding.during(outer) {
            binding.during(inner) {
                assertTrue(binding.matches(inner))
                assertFalse(binding.matches(outer))
            }
            assertFalse(binding.matches(inner))
            assertTrue(binding.matches(outer))
            binding.during(null) {
                assertFalse(binding.matches(outer))
                assertFalse(binding.matches(inner))
            }
            assertTrue(binding.matches(outer))
        }
        assertFalse(binding.matches(outer))
    }

    @Test fun failedViewCannotLeakIntoTheFollowingFrame() {
        val binding = PortalTarget<Target>()
        val main = Target(640)
        assertThrows(IllegalStateException::class.java) {
            binding.during(main) {
                assertTrue(binding.matches(main))
                error("failed secondary view")
            }
        }
        assertFalse(binding.matches(main))
    }
}
