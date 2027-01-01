package net.omori_sunny.create_waterparked.client

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.client.event.ViewportEvent
import net.omori_sunny.create_waterparked.client.attachment.GrabBarHoldClient
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform.Action
import net.omori_sunny.create_waterparked.network.SpringboardInputPayload
import org.lwjgl.glfw.GLFW

/** Sneak toggles control of the deck. Forward charges it and releasing forward
 * launches. Read mappings instead of hard-coded keys, including quick taps
 * that start and finish between movement ticks. Never synthesize a velocity. */
internal object ClientSpringboardCharge {
    private var nextId = 0
    private var keys = SpringboardKeys()
    private var charging = false
    private var approach: SpringboardApproach? = null

    fun progress(player: LocalPlayer, partialTick: Float) = DivingPlatform.localProgress(player,partialTick)

    fun key(event: InputEvent.Key) {
        if (event.action != GLFW.GLFW_REPEAT)
            button(InputConstants.getKey(event.key,event.scanCode), event.action)
    }

    fun mouse(event: InputEvent.MouseButton.Post) {
        button(InputConstants.Type.MOUSE.getOrCreate(event.button), event.action)
    }

    private fun button(key: InputConstants.Key, action: Int) {
        if (SlideClientSession.isReplayView()) return
        val mc = Minecraft.getInstance()
        // Key-up can arrive over a screen or after releasing a modifier.
        if (action == GLFW.GLFW_RELEASE) {
            if (mc.options.keyShift.key == key) keys.releaseShift()
            return
        }
        if (action != GLFW.GLFW_PRESS || mc.screen != null || mc.player == null || !mc.isWindowActive) return
        when {
            mc.options.keyShift.isActiveAndMatches(key) -> keys.pressShift()
            mc.options.keyUp.isActiveAndMatches(key) -> keys.pressForward()
        }
    }

    fun reset() {
        approach = null
        SpringboardPoses.clear()
        keys = SpringboardKeys()
        charging = false
    }

    fun end(id: Int) {
        if (SlideClientSession.isReplayView()) return
        val player = Minecraft.getInstance().player ?: return
        if (DivingPlatform.session(player) != id) return
        DivingPlatform.input(player,id,Action.CANCEL,player.level().gameTime)
        SpringboardPoses.local(player,id,Action.CANCEL)
        keys.end()
        approach = null
        charging = false
    }

    fun cancel() {
        if (SlideClientSession.isReplayView()) return
        keys.cancel()
        val player = Minecraft.getInstance().player ?: return
        val id = DivingPlatform.session(player) ?: return
        send(player,id,Action.CANCEL)
    }

    private fun send(player: LocalPlayer, id: Int, action: Action): Boolean {
        val accepted = DivingPlatform.input(player,id,action,player.level().gameTime)
        if (!accepted && action == Action.ENTER) return false
        val edge = if (accepted) action else Action.CANCEL
        if (edge == Action.CANCEL) keys.end()
        charging = edge == Action.CHARGE
        SpringboardPoses.local(player, id, edge)
        when (edge) {
            Action.ENTER -> approach = DivingPlatform.target(player)?.let { SpringboardApproach(player, it) }
            Action.CANCEL, Action.RELEASE -> approach = null
            Action.CHARGE -> Unit
        }
        PacketDistributor.sendToServer(SpringboardInputPayload(id,edge))
        return accepted
    }

    fun camera(event: ViewportEvent.ComputeCameraAngles) {
        val current = approach ?: return
        val mc = Minecraft.getInstance()
        if (event.camera.entity === mc.player) current.interpolate(event, mc.options.cameraType.isMirrored)
    }

    fun move(event: MovementInputUpdateEvent) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        if (player !== event.entity || SlideClientSession.isReplayView()) return
        val input = event.input
        val toggle = keys.sample(input.shiftKeyDown, input.up)
        var id = DivingPlatform.session(player)
        if (id != null || toggle) {
            if (mc.screen != null || !mc.isWindowActive || player.isPassenger ||
                SlideClientSession.isSliding() || GrabBarHoldClient.isHolding(player.id)) {
                if (id != null) send(player,id,Action.CANCEL)
            } else if (toggle) {
                if (id == null) {
                    val next = ++nextId
                    if (send(player,next,Action.ENTER)) {
                        keys.capture(enter = true, up = input.up)
                        id = next
                    }
                } else {
                    keys.capture(enter = false, up = input.up)
                    send(player,id,Action.CANCEL)
                }
            }
        }

        // Keep consuming only the press the board accepted, even after exit.
        // Clear vanilla's toggle latch without changing the accessibility option.
        if (keys.ownsShift || id != null) {
            if (mc.options.toggleCrouch().get() && mc.options.keyShift.isDown)
                mc.options.keyShift.setDown(true)
            input.shiftKeyDown = false
        }
        if (keys.blockForward && input.up) {
            input.up = false
            input.forwardImpulse = if (input.down) -1f else 0f
        }
        if (id == null || DivingPlatform.session(player) != id) return
        input.forwardImpulse = 0f
        input.leftImpulse = 0f
        input.up = false
        input.down = false
        input.left = false
        input.right = false
        input.jumping = false
        if (keys.forward != charging) send(player,id,if (keys.forward) Action.CHARGE else Action.RELEASE)
        if (approach?.advance(player) == false) approach = null
    }
}
