package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.world.phys.Vec3
import org.lwjgl.opengl.GL15

/** A hidden aperture still gets a depth test, without a second world draw.
 * Never wait for the GPU. Movement, a stale query or a near eye always wins. */
internal class PortalVisibility {
    private var id = 0
    private var pending = false
    // Branches skipped by the frame budget may never be sampled. Avoid
    // subtracting Long.MIN_VALUE when evicting those paths.
    private var sampled = -1L
    private var eye = Vec3.ZERO
    private var axis = Vec3.ZERO

    fun needsView(frame: Long, position: Vec3, look: Vec3): Boolean {
        if (!pending || GL15.glGetQueryObjecti(id,GL15.GL_QUERY_RESULT_AVAILABLE) == 0) return true
        pending = false
        if (frame != sampled+1 || position.distanceToSqr(eye) > .04 || look.dot(axis) < .999) return true
        return GL15.glGetQueryObjecti(id,GL15.GL_QUERY_RESULT) != 0
    }

    // Sibling depth tests can finish while the nearest world is drawn. Read
    // only the current frame; keep it pending for the usual next-frame test.
    fun visibleNow(frame: Long): Boolean =
        !pending || sampled != frame || GL15.glGetQueryObjecti(id, GL15.GL_QUERY_RESULT_AVAILABLE) == 0 ||
            GL15.glGetQueryObjecti(id, GL15.GL_QUERY_RESULT) != 0

    fun begin(frame: Long, position: Vec3, look: Vec3): Boolean {
        if (pending || sampled == frame || GL15.glGetQueryi(GL15.GL_SAMPLES_PASSED,GL15.GL_CURRENT_QUERY) != 0) return false
        if (id == 0) id = GL15.glGenQueries()
        if (id == 0) return false
        GL15.glBeginQuery(GL15.GL_SAMPLES_PASSED,id)
        sampled = frame
        eye = position
        axis = look
        return true
    }

    fun end() {
        GL15.glEndQuery(GL15.GL_SAMPLES_PASSED)
        pending = true
    }

    fun expired(frame: Long) = frame-sampled > 60

    fun free() {
        if (id != 0) GL15.glDeleteQueries(id)
        id = 0
        pending = false
    }
}
