package net.omori_sunny.create_waterparked.client.water.render

import kotlin.math.*

/** Seconds along a streamline. Frequencies are fixed; speed only selects the visible octaves. */
internal object LiquidAdvection {
    private const val TAU = 2*PI
    fun smooth(lo: Double,hi: Double,value: Double): Double {
        val x = ((value-lo)/(hi-lo)).coerceIn(.0,1.0)
        return x*x*(3-2*x)
    }
    fun mix(a: Double,b: Double,w: Double) = if (w==1.0) b else a+(b-a)*w
    // a,b are positive, clipped to .1 at the integration knots. x is distance / cell length.
    fun integral(h: Double,a: Double,b: Double,x: Double=1.0): Double {
        val r = (b-a)/a
        return h/a * if (r==.0) x else ln1p(r*x)/r
    }
    fun inverse(h: Double,a: Double,b: Double,dt: Double): Double {
        val r = (b-a)/a
        return if (r==.0) a*dt/h else expm1((b-a)*dt/h)/r
    }
    fun mirror(z: Double): Double {
        val m = 1-abs(z-2*floor(z*.5)-1)
        val a = min(m,1-m)
        if (a >= .04) return m
        val q = a/.04; val y = a*q*(2-q)
        return if (m<=.5) y else 1-y
    }
    private fun octave(speed: Double) = log2(speed.coerceIn(.1,204.8)/.1)
    fun high(speed: Double) = .1*(1 shl (octave(speed)+.5).toInt())
    fun weight(speed: Double): Double {
        val l = octave(speed)
        return smooth(-.25,.25,l-floor(l+.5))
    }
    fun y(transportT: Double,speed: Double,clock: Double): Double {
        val f = high(speed); val t = transportT-clock
        return mix(mirror(max(.1,f*.5)*t),mirror(f*t),weight(speed))
    }
    fun crest(z: Double,side: Double,bank: Double): Double {
        val h0 = sin(TAU*(.125*z+.25*side))
        return .62*sin(TAU*(.25*z+.10*side))+.25*sin(TAU*(.375*z-.17*side+.07*bank))+
            .13*sin(TAU*(.5*z+.23*side+.05*h0))
    }
    fun blur(v: Double,mu: Double) = mix(.55,1.0,(1/sqrt(mu)).coerceIn(.35,1.15)) *
        (.028*smooth(4.0,12.0,v)+.112*smooth(12.0,30.0,v))
    fun jetAir(distance: Double,elapsed: Double,speed: Double,fall: Double) = smooth(.0,.28,distance)*
        (.36*smooth(.12,.95,elapsed)+.42*smooth(8.0,28.0,speed)+.22*fall).coerceIn(.0,1.0)

    /** Interpolate flight by time, not distance. Split at the speed minimum so a vertical reversal
     * cannot produce a backwards fraction. Normalize against the replicated (possibly clipped) chord. */
    class Flight(val speedSquared: Double,val dot: Double,val deltaSquared: Double) {
        val apex=if (deltaSquared<1e-14) .0 else (-dot/deltaSquared).coerceIn(.0,1.0)
        fun speed(t: Double) = sqrt(max(.0,speedSquared+t*(2*dot+t*deltaSquared)))
        private fun length(a: Double,b: Double)=(b-a)*(speed(a)+4*speed(.5*(a+b))+speed(b))/6
        private val before=length(.0,apex)
        private val total=before+length(apex,1.0)
        fun fraction(t: Double) = when {
            t<=.0 -> .0
            t>=1.0 -> 1.0
            total<1e-10 -> t
            t<=apex -> length(.0,t)/total
            else -> (before+length(apex,t))/total
        }.coerceIn(.0,1.0)
        fun time(u: Double): Double {
            if (u<=.0 || u>=1.0) return u.coerceIn(.0,1.0)
            var l=.0; var r=1.0
            repeat(36) { val m=(l+r)*.5; if (fraction(m)<u) l=m else r=m }
            return (l+r)*.5
        }
    }

    /** Mutable scratch per row. Never blend unfolded phases (their difference grows with time). */
    class Row {
        var x = .0; var speed = .0; var mid = .0; var fast = .0; var motion = .0
        var za = .0; var zb = .0; var weight = .0; var y = .0; var contrast = 1.0
        private var travelMinusClock = .0
        fun set(fraction: Double,t: Double,v: Double,clock: Double,mu: Double) {
            x=fraction; speed=v; mid=smooth(4.0,12.0,v); fast=smooth(12.0,30.0,v)
            motion=smooth(.1,.35,v); contrast=1-.22*blur(v,mu).coerceAtMost(.14)/.14
            val l=octave(v); val j=(l+.5).toInt(); val f=.1*(1 shl j)
            weight=smooth(-.25,.25,l-j)
            travelMinusClock=t-clock
            za=max(.1,f*.5)*travelMinusClock; zb=f*travelMinusClock
            y=mix(mirror(za),mirror(zb),weight)
            if (motion<1) y=mix(mix(mirror(max(.1,f*.5)*t),mirror(f*t),weight),y,motion)
        }
        fun wave(side: Double,bank: Double) = motion*mix(crest(za,side,bank),crest(zb,side,bank),weight)
        fun foam(u: Double,side: Double,bank: Double,slope: Double,air: Double,lip: Double,near: Boolean,water: Boolean): Double {
            if (motion==.0) return .0
            val d=1-abs(side); val outer=max(.0,side*bank); val inner=max(.0,-side*bank)
            val rush=((.42*mid+.58*fast)*(.65+.35*max(.0,slope))+.22*outer).coerceAtMost(1.0)
            fun layer(z: Double): Double {
                val h0=sin(TAU*(.75*u+.375*z+.13)); val h1=sin(TAU*(-1.25*u+.625*z+.37+.055*h0))
                val clump=smooth(-.55,.65,.64*h0+.36*h1)
                val width=((.055+.10*rush+.105*outer-.030*inner)*(.75+.45*clump)).coerceIn(.035,.30)
                val edge=(1-smooth(.45*width,width+.03,d))*(.075+.48*rush+.20*outer+.22*air)*(.38+.62*clump)
                if (!near || mid==.0 || lip>=1) return edge
                val offset=2.5*u+.19+.06*h1+.035*(1-smooth(.03,.36,d))*(.35+.65*outer)*h0
                val h2=mix(sin(TAU*(offset+.25*z)),sin(TAU*(offset+.125*z)),air)
                val h3=sin(TAU*(5*u+.5*z+.73+.07*h2))
                val streak=(.55*h2+.28*h3+.17*h1)*contrast
                val vapor=(.56*fast+.22*mid*max(.0,slope)+.38*outer*mid+.36*air*mid).coerceAtMost(1.0)
                return edge+(1-lip)*(.40*smooth(.42,.82,streak+.16*h0)*smooth(.05,.32,d)*vapor+.065*air*mid)
            }
            val value=when (weight) { .0 -> layer(za); 1.0 -> layer(zb); else -> mix(layer(za),layer(zb),weight) }
            val base=value.coerceAtMost(if (d>.32) .32 else .62)
            val flecks=if (water && near) WaterFlecks.mask(u,travelMinusClock)*(.48+.16*rush)*(1-.5*lip) else .0
            return motion*(base+(1-base)*flecks)
        }
    }

    /** Reusable ordered spatial cuts. Jet intervals instead use linear flight-time fractions. */
    class Cuts {
        private var data=DoubleArray(16)
        var size=0; private set
        operator fun get(i: Int)=data[i]
        private fun add(x: Double) {
            if (x<=1e-10 || x>=1-1e-10) return
            if (size==data.size) data=data.copyOf(size*2)
            data[size++]=x
        }
        fun set(t0: Double,t1: Double,a: Double,b: Double,h: Double,clock: Double,jet: Boolean) {
            size=2; data[0]=.0; data[1]=1.0
            if (t0==t1) return
            val la=octave(a); val lb=octave(b)
            // Split at j switches and both ends of each weight ramp. Invert smoothstep for vArt.
            for (k in (floor(min(la,lb)*4).toInt()+1)..ceil(max(la,lb)*4).toInt()-1) {
                if (k%4==0 || a==b) continue
                val u=((.1*2.0.pow(k*.25)-a)/(b-a)).coerceIn(.0,1.0)
                add(if (jet) u else .5-sin(asin(1-2*u)/3))
            }
            data.sort(0,size)
            val sign=sign(t1-t0)
            fun time(x: Double)=if (jet) mix(t0,t1,x) else t0+sign*integral(h,a,b,x)
            for (i in 1 until size) {
                val l=data[i-1]; val r=data[i]; val m=(l+r)*.5
                val f=high(mix(a,b,if (jet) m else m*m*(3-2*m)))
                val p=time(l)-clock; val q=time(r)-clock
                // The low octave's integer crossings are a subset of the high one's.
                var n=floor(min(p,q)*f)+1
                while (n<max(p,q)*f) {
                    val dt=clock+n/f-t0
                    add(if (jet) dt/(t1-t0) else inverse(h,a,b,sign*dt))
                    n++
                }
            }
            data.sort(0,size)
            var keep=1
            for (i in 1 until size) if (data[i]-data[keep-1]>1e-10) data[keep++]=data[i]
            size=keep
        }
    }

    // FullVertexView truncates UNORM8. Keep a quarter-LSB margin even through a second copy.
    fun channel(code: Int) = min(1f,(code+.25f)/255f)
    fun byte(value: Double) = (255*value.coerceIn(.0,1.0)).roundToInt()
    fun speedCode(v: Double,max: Int=32767) = if (v<=0) 0 else 1+((max-1)*octave(v)/11).roundToInt()
    fun decodeSpeed(code: Int,max: Int=32767) = if (code==0) .0 else .1*2.0.pow(11.0*(code-1)/(max-1))
    fun dtCode(dt: Double) = if (dt<=0) 0 else 1+(32766*(log2(dt).coerceIn(-24.0,6.0)+24)/30).roundToInt()
    fun slopeMu(slope: Double,mu: Double) = (((15*slope).roundToInt()+15) shl 3) or (log2(mu).roundToInt()+2).coerceIn(0,7)
    fun surface(code: Int,water: Boolean,bank: Double,lip: Double,end: Int) = code or
        (((15*bank).roundToInt()+15) shl 5) or ((7*lip).roundToInt() shl 10) or (end shl 13) or (if (water) 16384 else 0)
    fun clockCode(t: Double) = ((t-80*floor(t/80))/80*16777216).roundToInt() and 0xffffff
    fun atlasOverlay(code: Int,water: Boolean,t: Double): Int {
        val q=clockCode(t)
        return (q and 32767) or ((code or ((q ushr 15) shl 5) or (if (water) 16384 else 0)) shl 16)
    }
}
