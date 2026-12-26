package net.omori_sunny.create_waterparked.client.particle.slide

import kotlin.math.*

/** One reusable, camera-relative scratch quad. Vertex order is bottom-left first, then CCW.
 * No Minecraft, vector, quaternion or matrix objects are needed to build or test a face. */
class SplashSpecialGeometry {
    val x = DoubleArray(4); val y = DoubleArray(4); val z = DoubleArray(4)

    private fun axis(a: DoubleArray, right: Double, up: Double) {
        a[0] = -right-up; a[1] = right-up; a[2] = right+up; a[3] = -right+up
    }

    fun billboard(rx: Double, ry: Double, rz: Double, ux: Double, uy: Double, uz: Double, w: Double, h: Double) {
        axis(x,rx*w,ux*h); axis(y,ry*w,uy*h); axis(z,rz*w,uz*h)
    }

    /** Actual world velocity is the long axis, not its projection on the viewport. End-on: draw a bead. */
    fun ribbon(vx: Double, vy: Double, vz: Double, cx: Double, cy: Double, cz: Double, w: Double, h: Double): Boolean {
        val v2 = vx*vx+vy*vy+vz*vz
        val rx = cy*vz-cz*vy; val ry = cz*vx-cx*vz; val rz = cx*vy-cy*vx
        val r2 = rx*rx+ry*ry+rz*rz
        if (v2 < 1e-10 || r2 <= .003*v2*(cx*cx+cy*cy+cz*cz)) return false
        val a = w/sqrt(r2); val b = h/sqrt(v2)
        axis(x,rx*a,vx*b); axis(y,ry*a,vy*b); axis(z,rz*a,vz*b)
        return true
    }

    /** T and N are orthonormal on input; T × (N × T) = N even for walls or inverted banks. */
    fun surface(nx: Double, ny: Double, nz: Double, tx: Double, ty: Double, tz: Double, along: Double, across: Double) {
        billboard(tx,ty,tz, ny*tz-nz*ty,nz*tx-nx*tz,nx*ty-ny*tx, along,across)
    }

    /** Two trapezoids meet at a narrow waist. Use the water plane for foam; face the eye in flight. */
    fun neck(dx: Double, dy: Double, dz: Double, nx: Double, ny: Double, nz: Double,
             foot: Double, waist: Double, second: Boolean): Boolean {
        val rx = ny*dz-nz*dy; val ry = nz*dx-nx*dz; val rz = nx*dy-ny*dx
        val r2 = rx*rx+ry*ry+rz*rz
        if (r2 <= 1e-10 || r2 < .003*(dx*dx+dy*dy+dz*dz)*(nx*nx+ny*ny+nz*nz)) return false
        val inv = 1/sqrt(r2)
        val lo = if (second) .5 else .12; val hi = if (second) .88 else .5
        val a = if (second) waist else foot; val b = if (second) foot else waist
        neckAxis(x,dx,rx*inv,lo,hi,a,b); neckAxis(y,dy,ry*inv,lo,hi,a,b); neckAxis(z,dz,rz*inv,lo,hi,a,b)
        return true
    }

    private fun neckAxis(out: DoubleArray, d: Double, right: Double, lo: Double, hi: Double, a: Double, b: Double) {
        out[0] = d*lo - right*a; out[1] = d*lo + right*a
        out[2] = d*hi + right*b; out[3] = d*hi - right*b
    }

    /** Flared trapezoids share a lower polygon, but break apart at the crest. Tilt is measured
     * above the local impact plane. The base spreads while each lobe falls back independently. */
    fun fin(nx: Double, ny: Double, nz: Double, tx: Double, ty: Double, tz: Double,
            angle: Double, count: Int, size: Double, t: Double, variation: Double) {
        val c = cos(angle); val s = sin(angle)
        val bx = ny*tz-nz*ty; val by = nz*tx-nx*tz; val bz = nx*ty-ny*tx
        val root = size*(.23 + .35*t*(2-t))
        val height = size*(.55 + .32*variation)*SplashMotion.burst(t)
        val tilt = Math.toRadians(30 + 15*variation + 10*(1-t))
        val reach = root + height*cos(tilt); val lift = height*sin(tilt)
        val half = tan(PI/count); val foot = root*half*1.08; val tip = reach*half*(.71 + .23*variation)
        finAxis(x, tx*c+bx*s, bx*c-tx*s, nx*lift, root, reach, foot, tip)
        finAxis(y, ty*c+by*s, by*c-ty*s, ny*lift, root, reach, foot, tip)
        finAxis(z, tz*c+bz*s, bz*c-tz*s, nz*lift, root, reach, foot, tip)
    }

    private fun finAxis(a: DoubleArray, radial: Double, side: Double, lift: Double,
                        root: Double, reach: Double, foot: Double, tip: Double) {
        a[0] = radial*root-side*foot; a[1] = radial*root+side*foot
        a[2] = radial*reach+lift+side*tip; a[3] = radial*reach+lift-side*tip
    }

    /** Flip winding *and* UV order for the underside; never disable culling for other particles. */
    fun reverse(cx: Double, cy: Double, cz: Double): Boolean {
        val ax = x[1]-x[0]; val ay = y[1]-y[0]; val az = z[1]-z[0]
        val bx = x[3]-x[0]; val by = y[3]-y[0]; val bz = z[3]-z[0]
        return (ay*bz-az*by)*(cx+x[0]) + (az*bx-ax*bz)*(cy+y[0]) + (ax*by-ay*bx)*(cz+z[0]) > 0
    }
}
