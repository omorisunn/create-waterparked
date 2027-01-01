package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture.*
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Static contact surfaces in model pixels, relative to the feed axis.
 * Keep the silhouettes of the supports separate from the working parts.
 * Span zero selects the small fittings used inside one microcell.
 */
internal fun WaterFixture.profile(span: Int, lift: Int = 0): List<AABB> = buildList {
    val micro = span == 0
    val n = maxOf(1,span)
    val device = this@profile
    fun box(x: Double, y: Double, z: Double, X: Double, Y: Double, Z: Double) {
        fun edge(v: Double) = round(v*4)*.25
        add(AABB(edge(x),edge(y),edge(z),edge(X),edge(Y),edge(Z)))
    }
    fun core(half: Double, bottom: Double, top: Double) = box(-half,bottom,-half,half,top,half)

    // Slice each tilted square neck in its vertical plane. The two local
    // coordinates are distance along the axis and distance across the rim.
    // Clipping both against each band keeps the outer corners of the
    // enclosing box out of the walkway.
    fun barrel(jet: Jet, radius: Double, length: Double, collar: Double = 0.0) {
        val horizontal = abs(jet.dx)+abs(jet.dz)
        val axis = sqrt(horizontal*horizontal+jet.dy*jet.dy)
        val h = horizontal/axis
        val v = jet.dy/axis
        val x = sign(jet.dx)
        val z = sign(jet.dz)
        fun section(near: Double, far: Double, w: Double) {
            val low = -far*v-h*w
            val high = -near*v+h*w
            val bands = ceil((high-low)/1.5).toInt()
            for (i in 0 until bands) {
                val a = low+(high-low)*i/bands
                val b = low+(high-low)*(i+1)/bands
                val left = (-far*v+h*w).coerceIn(a,b)
                val right = (-near*v-h*w).coerceIn(a,b)
                val start = maxOf((-far-v*left)/h,(-w+h*left)/v)
                val end = minOf((-near-v*right)/h,(w+h*right)/v)
                box(jet.x+start*x-w*z,jet.y+a,jet.z+start*z-w*x,
                    jet.x+end*x+w*z,jet.y+b,jet.z+end*z+w*x)
            }
        }
        if (collar > 0) section(0.0,collar,radius)
        section(collar,length,if (collar > 0) .77*radius else radius)
    }

    fun pipes(radius: Double, length: Double, collar: Double = 0.0) {
        if (!micro) {
            for (jet in device.jets(n)) barrel(jet,radius,length,collar)
            return
        }
        // Same launch tangent as MicroFallTracer, including the lower
        // charging pad and the single arch nozzle in the compact model.
        val y = if (device == SURF_PAD) 14.5 else 13.0
        for (jet in device.jets(1)) {
            val height = when (device) {
                BRIDGE_SPOUT -> 8.1875
                RAFT_ARCH -> 12.1875
                SURF_PAD -> 3.29375
                else -> 4.1875
            }
            val distance = when (device) {
                BRIDGE_SPOUT, SURF_PAD -> 3.0
                RAFT_ARCH -> 5.0
                else -> 2.0
            }
            val x = if (device == RAFT_ARCH) 0.0 else jet.x
            barrel(jet.copy(x=x,y=y,dx=sign(x)*distance-x/16,dy=height,
                dz=sign(jet.z)*distance-jet.z/16),radius,length,collar)
            if (device == RAFT_ARCH) break
        }
    }

    when (device) {
        BRIDGE_SPOUT -> {
            core(5.0,0.0,2.5)
            val w = 7.0*n
            val top = if (micro) 13.9 else 14.5
            val floor = if (micro) 9.8 else 10.46
            box(-w,2.5,-6.0*n,w,9.5,w)
            box(-w,9.5,0.0,w,floor,w)
            box(-w,floor,0.0,w,top,1.25)
            box(-w,floor,w-1.25,w,top,w)
            for (side in listOf(1,-1))
                box(side*(w-1.27),floor,1.25,side*w,top,w-1.25)
            val radius = if (micro) 1.33 else if (n == 1) 1.64 else 1.99
            val axle = if (micro) 11.95 else 12.65
            box(-w+1.36,axle-radius,3.72*n-.56,w-1.36,axle+radius,3.72*n+.56)
            box(-w+1.42,axle-.53,3.72*n-radius,w-1.42,axle+.53,3.72*n+radius)
            pipes(if (micro) 3.08 else 3.16+.66*(n-1),7.0,2.05)
        }
        SWITCH_SPOUT -> {
            core(4.87,0.0,2.0)
            val width = if (micro) 4.68 else 5.0+1.5*(n-1)
            val depth = if (micro) 5.0 else 5.75+.54*(n-1)
            box(-width,2.0,-depth,width,12.5,depth)
            val hand = if (micro) 2.78 else 3.33+1.28*(n-1)
            box(-hand,6.5+.2*hand,-depth-.72,-.4*hand,8.0+.4*hand,-depth)
            box(-.5*hand,6.25,-depth-.72,1.1,8.0+.2*hand,-depth)
            box(-1.06,6.19,-depth-1.36,1.06,8.31,-depth)
            val arm = if (micro) 2.71 else 2.67+.62*(n-1)
            val reach = 6.0*n+.42
            box(-reach,6.55-arm,-arm,reach,6.55+arm,arm)
            pipes(if (micro) 2.15 else 2.39+.66*(n-1),if (n == 1) 6.08 else 7.05)
        }
        SPRAY_RING -> {
            core(4.5,13.0,16.0)
            core(7.5*n,6.75,13.0)
            core(1.42*n,4.21,6.75)
            box(-1.36*n,2.5,-3.43*n,1.36*n,4.25,1.55*n)
            val width = 1.15+.42*(n-1)
            for (jet in SprayRing.jets(n)) {
                val x = sign(jet.x)
                val z = sign(jet.z)
                val reach = 5.5*n
                val inner = reach-1.75*n
                box(jet.x-width,5.0-.87*width,jet.z-width,jet.x+width,6.75,jet.z+width)
                box(inner*x-width,5.25,inner*z-width,inner*x+width,6.75,inner*z+width)
            }
        }
        BUBBLE_LIFT -> {
            val side = 8.0*n
            val rim = side-if (micro) 1.5 else n+1.0
            // The impeller is recessed half a pixel inside the raised rim.
            core(side,.0,BubbleRise.LIP)
            for (sign in listOf(-1,1)) {
                val a = if (sign < 0) -side else rim
                val b = if (sign < 0) -rim else side
                box(-side,BubbleRise.LIP,a,side,16.0,b)
                box(a,BubbleRise.LIP,-rim,b,16.0,rim)
                if (span == 2) {
                    // Fill only the two half-shafts in this pair of frame cells.
                    val low = if (sign < 0) -24.0 else side
                    val high = if (sign < 0) -side else 24.0
                    box(low,6.0,-2.0,high,10.0,2.0)
                    box(-2.0,6.0,low,2.0,10.0,high)
                }
            }
        }
        SWEEPER_JET -> {
            // Only the base and the coaxial bearing are solid. The short
            // rotating nozzle never creates a wall over the walking surface.
            core(when (span) { 0 -> 7.5; 1 -> 7.0; 2 -> 13.0; else -> 20.0 },.0,3.0)
            val r = if (micro) 2.25 else n+2.0
            core(r,3.0,4.0)
            val head = when (span) { 0 -> 3.0; 1 -> 3.5; else -> n+3.0 }
            val top = if (micro) 11.5 else 10.0+n
            core(head,4.0,top)
            core(r,top,top+2)
        }
        MOORING_JET -> {
            val front = 7.0*n-1
            val width = if (micro) 7.5 else 7.0+3*(n-1)
            val back = 6.0+2*(n-1)
            box(-width,.0,-front,width,3.0,back)
            box(-width+3,3.0,-front+4,width-3,10.0,back-1)
            if (n >= 2) {
                val z = if (n == 2) -5.0 else -8.0
                box(-width+3,10.0,z-3,width-3,15.0,z+3)
            }
            for (port in Mooring.jets(span)) {
                val y = if (micro) 7.0 else port.y
                box(port.x-3,y-3,-front,port.x+3,y+3,-front+4)
            }
            for (side in listOf(-1,1)) box((width-3)*side,3.0,-1.0,width*side,12.0,back)
            box(-2.0,10.0,1.0,2.0,12.0,5.0)
        }
        WATER_CANNON -> {
            val pivot = CannonJet.pivotZ(span)
            val rim = pivot-CannonJet.length(span)
            val base = if (micro) 7.5 else 6.0*n+1
            val w = if (micro) 7.5 else 7.0+3*(n-1)
            val rear = if (n == 1) base else base-1
            box(-w,.0,-base,w,3.0,base)
            for (side in listOf(-1,1)) {
                box(3.0*side,3.0,pivot-4,6.0*side,10.0,pivot+4)
                if (n > 1) box(6.0*side,3.0,pivot-1,8.0*side,6.0,rear-1)
            }
            // Keep the resting barrel selectable without creating an
            // invisible raised obstruction over the short discharge.
            val joint = rim+if (n == 1) 2 else 3
            box(-3.0,3.0,rim,3.0,9.0,joint)
            box(-2.0,4.0,joint,2.0,8.0,pivot+1)
            val tank = 2.0+n
            box(-tank,3.0,pivot+2,tank,if (n == 1) 8.0 else 9.0,rear)
            if (n > 1) box(-2.0,9.0,rear-7,2.0,10.0,rear-4)
        }
        POLO_GOAL -> {
            if (micro) {
                // The compact whistle hangs from the top of the micro grid.
                core(4.5,13.0,16.0)
                box(-7.5,5.5,-7.5,7.5,13.0,4.5)
                box(-4.5,5.5,-8.0,4.5,9.0,-7.5)
                box(-3.0,9.0,-7.0,3.0,15.0,-6.0)
            } else {
                val edge = 8.0*n
                box(-4.0,12.0,-5.0,4.0,16.0,5.0)
                box(-edge,13.0,-8.0,edge,16.0,-5.0)
                box(-edge,13.0,5.0,edge,15.0,7.5)
                box(-2.0,10.0,-7.0,2.0,14.0,-4.0)
                box(-edge,0.0,7.5,edge,15.0,8.0)
                // Recess the posts on a single lane. Wider frames reserve
                // two pixels for each upright directly on the scoring line.
                for (side in listOf(1,-1)) {
                    box(side*(edge-2),0.0,if (n == 1) 5.0 else -8.0,side*edge,13.0,7.5)
                    box(side*(edge-2),13.0,-5.0,side*edge,15.0,5.0)
                }
            }
        }
        WAVE_MAKER -> {
            val h = 8.0*n
            box(-h,0.0,-h+6,h,14.0,h)
            box(-h,0.0,-h,-h+2,14.0,-h+6)
            box(h-2,0.0,-h,h,14.0,-h+6)
            box(-h+1,14.0,-h+1,h-1,16.0,-h+6)
            box(-h+2,1.0,-h+2,h-2,13.0,-h+6)
        }
        WHIRLPOOL_JET -> {
            val edge = 8.0*n
            core(5.0,.0,2.0)
            box(3-edge,2.0,-edge,edge-3,9.0,edge)
            core(2.0*n+1,9.0,11.0)
            // The spindle turns continuously. Keep the centre of the dial
            // solid without reserving its entire swept square at the corners.
            core(if (n == 1) 5.0 else 5.0*n+1,11.0,14.0)
            core(1.0+n,14.0,16.0)
            for (jet in device.jets(n)) {
                val out = if (micro) jet.copy(dx=sign(jet.x)*3.25,dy=1.0) else jet
                barrel(out,2.5+.5*n,3.0)
            }
        }
        LIFT_PLATFORM -> {
            core(8.0*n,0.0,LiftPlatform.SILL.toDouble())
            // The skirt fills the space below the plate on every step.
            core(8.0*n-LiftPlatform.INSET,LiftPlatform.SILL.toDouble(),LiftPlatform.REST.toDouble()+lift)
            if (!micro) box(-1.0,4.0,-8.0*n,1.0,5.25,2-8.0*n)
        }
        BALL_SPOUT -> {
            val edge = 8.0*n
            core(5.0,0.0,2.0)
            box(-edge+1,2.0,-edge+1,edge-1,5.0,edge-1)
            val setback = if (n == 1) 6 else 8
            box(-edge+2,5.0,-edge+setback,edge-2,13.0,edge-3)
            val plate = BallServe.panelWidth(span)
            box(-plate,5.0,edge-3,plate,14.0,edge-1)
            if (span >= 2) {
                box(-6.0,13.0,-edge+9,6.0,15.0,edge-5)
                val reach = if (span == 2) 4.0 else 6.0
                for (side in listOf(-1,1)) box(side*(edge-3),5.0,-reach,side*edge,14.0,reach)
            }
            if (micro) barrel(BallStream.nozzle,3.0,6.0,2.0)
            else pipes(when(n) { 3 -> 4.5; 2 -> 4.0; else -> 3.0 },6.0+n,2.0)
        }
        DIVING_PLATFORM -> {
            val edge = 8.0*n
            core(5.0,0.0,2.0)
            core(edge-1,2.0,10.0)
            box(-3.0*n,10.0,-2.0*n,3.0*n,13.0,2.0*n)
            box(-edge+2,13.0,-edge+4,edge-2,16.0,edge-1)
            for (side in listOf(-1,1)) {
                box(side*(edge-2),10.0,edge-4,side*edge,16.0,edge)
                if (n > 1) box(side*(edge-2),10.0,-edge+4,side*edge,12.0,edge-4)
            }
            if (micro) barrel(Jet(0.0,14.0,-6.0,0.0,4.125,-1.625,2.5),1.5,5.0)
            else pipes(1.5,5.0)
        }
        SURF_PAD -> {
            core(5.0,0.0,2.5)
            core(7.5*n,2.5,11.0)
            box(-4.75*n,11.0,-.95*n,4.75*n,14.0,5.85*n)
            box(-6.75*n,14.0,-2.1*n,6.75*n,16.0,7.0*n)
            pipes(if (micro) 1.82 else 1.74,6.0)
        }
        TIMED_CURTAIN -> {
            val depth = 3.75+n*.55
            core(4.25,11.75,16.0)
            box(-7.75*n,6.25,-depth,7.75*n,11.75,depth)
            box(-7.75*n,4.0,-1.5,7.75*n,6.25,1.5)
            box(-4.75,5.0,-depth-1.54,4.75,13.75,-depth)
            box(-2.5,8.45,-depth-2.14,2.5,11.9,-depth-1.54)
        }
        ROCKING_TROUGH -> {
            box(-5.5*n,0.0,-6.0*n,5.5*n,2.0,6.0*n)
            box(-7.0*n,2.0,-2.0,7.0*n,6.0,2.0)
            val bearing = 2.5+.65*(n-1)
            for (side in listOf(1,-1))
                box(-bearing,2.0,side*4.1*n,bearing,13.0,side*6.0*n)
            box(-6.35*n,8.0,-4.1*n,6.35*n,11.5,4.1*n)
            box(-6.75*n,11.5,-4.1*n,6.75*n,13.0,4.1*n)
        }
        DRENCH_TANK -> {
            core(4.75,13.5,16.0)
            box(-7.25*n,5.0,-5.0*n,7.25*n,13.5,5.0*n)
            box(-4.25,5.0,-5.0*n-1.5,4.25,13.5,-5.0*n)
            box(-6.0*n,4.0,-1.5,6.0*n,5.0,1.5)
            box(-6.0*n,2.4,-1.25,6.0*n,4.0,1.25)
        }
        RAFT_ARCH -> {
            core(5.0,0.0,2.5)
            box(-7.0*n,2.5,-6.0*n,7.0*n,10.0,3.0*n)
            box(-3.75*n,3.0,-6.0*n-1.25,3.75*n,6.0,-6.0*n)
            pipes(if (micro) 2.88 else 2.25+.1*n,7.1)
        }
        PULSE_GEYSER -> {
            core(7.5*n,0.0,2.48)
            core(7.5*n-.83,2.48,8.57)
            core(7.5*n,8.57,11.11)
            val neck = if (micro) 3.92 else 2.57+n
            core(neck+1.69,11.11,if (micro) 13.94 else 13.32)
            core(neck,13.32,16.0)
        }
        INDEX_SPRINKLER -> {
            core(4.86,0.0,3.38)
            val w = 2.73+.84*(n-1)
            val r = 6.0*n+.42
            box(-w+.18,3.42,-r,w-.18,9.61,r)
            box(-r,3.21,-w,r,9.83,w)
            val base = if (micro) 14.05 else if (n == 1) 14.79 else 12.94
            core(if (micro) 1.25 else 1.45+.79*(n-1),9.74,base)
            val d = if (micro) 2.3 else if (n == 1) 2.41 else 2.55*n
            box(-d*.39,base,-d,d*.39,16.0,d)
            box(-d,base,-d*.39,d,16.0,d*.39)
            pipes(if (micro) 1.57 else 1.76+.78*(n-1),if (micro) 4.31 else 6.31)
        }
    }
}
