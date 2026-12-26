package net.omori_sunny.create_waterparked.game.water;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Random;

/** Standalone JVM regression/benchmark. Run with fastutil on the classpath. */
public final class WaterSegmentGridTest {
    private record Line(double x, double y, double z, double u, double v, double w, double radius) {
        double distance(double px, double py, double pz) {
            double a = u - x, b = v - y, c = w - z, length = a*a + b*b + c*c;
            if (length < 1e-12) return Double.MAX_VALUE;
            double t = Math.clamp(((px-x)*a + (py-y)*b + (pz-z)*c) / length, 0, 1);
            double dx = px-(x+a*t), dy = py-(y+b*t), dz = pz-(z+c*t);
            return dx*dx + dy*dy + dz*dz;
        }
    }

    private final HashMap<Long, ArrayList<Line>> old = new HashMap<>();
    private final ArrayList<Line> all = new ArrayList<>();
    private final WaterSegmentGrid<Line> grid = new WaterSegmentGrid<>();
    private final WaterSegmentGrid<Line> players = new WaterSegmentGrid<>();

    private static long key(int x, int y, int z) {
        return ((x & 0x1fffffL) << 42) | ((y & 0x1fffffL) << 21) | (z & 0x1fffffL);
    }
    private static int cell(double x) { return (int) Math.floor(x / 8); }
    private void add(Line s) {
        all.add(s);
        grid.add(s, s.x,s.y,s.z,s.u,s.v,s.w,s.radius);
        players.add(s, s.x,s.y,s.z,s.u,s.v,s.w,5.0);
        double r = s.radius + .5;
        for (int i=cell(Math.min(s.x,s.u)-r); i<=cell(Math.max(s.x,s.u)+r); i++)
            for (int j=cell(Math.min(s.y,s.v)-r); j<=cell(Math.max(s.y,s.v)+r); j++)
                for (int k=cell(Math.min(s.z,s.w)-r); k<=cell(Math.max(s.z,s.w)+r); k++)
                    old.computeIfAbsent(key(i,j,k), unused -> new ArrayList<>()).add(s);
    }

    private Line reference(double x, double y, double z) {
        double best = Double.MAX_VALUE;
        Line answer = null;
        for (int i=cell(x)-1;i<=cell(x)+1;i++) for (int j=cell(y)-1;j<=cell(y)+1;j++)
            for (int k=cell(z)-1;k<=cell(z)+1;k++) {
                var lines = old.get(key(i,j,k));
                if (lines == null) continue;
                for (var line: lines) {
                    double d = line.distance(x,y,z);
                    if (d < best) { best = d; answer = line; }
                }
            }
        return answer;
    }

    private void check(double x, double y, double z) {
        if (reference(x,y,z) != grid.nearest(x,y,z)) throw new AssertionError("trajectory at " + x);
        double best = Double.MAX_VALUE;
        Line closest = null;
        for (var line: all) {
            double d = line.distance(x,y,z);
            if (d < best) { best = d; closest = line; }
        }
        var player = players.nearestInCell(x,y,z);
        if (best <= 25 && closest != player || best > 25 && player != null && player.distance(x,y,z) <= 25)
            throw new AssertionError("player at " + x);
    }

    private long bench(boolean legacy) {
        long start = System.nanoTime();
        int hits = 0;
        for (int i=0;i<100_000;i++) {
            double x = (i % 4096) * .0625 - 128;
            if ((legacy ? reference(x,-.25,0) : grid.nearest(x,-.25,0)) != null) hits++;
        }
        if (hits != 100_000) throw new AssertionError(hits);
        return System.nanoTime() - start;
    }

    public static void main(String[] args) {
        var test = new WaterSegmentGridTest();
        test.check(0,0,0);
        test.add(new Line(0,0,0,0,0,0,1));
        test.add(new Line(0,0,0,0,0,1,.5));
        test.add(new Line(0,0,0,0,0,1,4));
        test.check(0,0,0);
        Random random = new Random(49612);
        for (int i=-256;i<256;i++) {
            test.add(new Line(i*.5,0,0,(i+1)*.5,0,0,1.2));
            double x=random.nextGaussian()*40,y=random.nextGaussian()*10,z=random.nextGaussian()*10;
            test.add(new Line(x,y,z,x+random.nextGaussian(),y-.5,z+.2,random.nextDouble()*5));
        }
        for (int i=0;i<10_000;i++) test.check(random.nextGaussian()*60,random.nextGaussian()*12,random.nextGaussian()*12);
        for (int i=-256;i<=256;i++) test.check(i*.5,0,0);
        test.bench(true); test.bench(false);
        for (int i=0;i<3;i++) System.out.printf("10515 checks OK; 100k probes: reference %.1f ms, grid %.1f ms%n",test.bench(true)/1e6,test.bench(false)/1e6);
    }
}
