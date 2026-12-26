package net.omori_sunny.create_waterparked.game.water;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;

/** One query owner per grid. A trajectory often stays in one cell for dozens of steps. */
final class WaterSegmentGrid<T> {
    private static final class Line<T> {
        final T value;
        final double x, y, z, dx, dy, dz, lengthSq;
        long seen;

        Line(T value, double x, double y, double z, double u, double v, double w) {
            this.value = value;
            this.x = x; this.y = y; this.z = z;
            dx = u - x; dy = v - y; dz = w - z;
            lengthSq = dx * dx + dy * dy + dz * dz;
        }
    }

    private final Long2ObjectOpenHashMap<ArrayList<Line<T>>> buckets = new Long2ObjectOpenHashMap<>();
    private final ArrayList<Line<T>> candidates = new ArrayList<>();
    private long previous = Long.MIN_VALUE;
    private long generation;

    static int cell(double x) { return (int) Math.floor(x / 8.0); }
    static long key(int x, int y, int z) {
        return ((x & 0x1fffffL) << 42) | ((y & 0x1fffffL) << 21) | (z & 0x1fffffL);
    }

    void add(T value, double x, double y, double z, double u, double v, double w, double radius) {
        var line = new Line<>(value, x, y, z, u, v, w);
        if (line.lengthSq < 1e-12) return;
        previous = Long.MIN_VALUE;
        double r = radius + .5;
        for (int i = cell(Math.min(x,u)-r); i <= cell(Math.max(x,u)+r); i++) {
            for (int j = cell(Math.min(y,v)-r); j <= cell(Math.max(y,v)+r); j++) {
                for (int k = cell(Math.min(z,w)-r); k <= cell(Math.max(z,w)+r); k++) {
                    long key = key(i,j,k);
                    var list = buckets.get(key);
                    if (list == null) buckets.put(key, list = new ArrayList<>());
                    list.add(line);
                }
            }
        }
    }

    T nearest(double x, double y, double z) {
        int cx = cell(x), cy = cell(y), cz = cell(z);
        long current = key(cx,cy,cz);
        if (current != previous) {
            previous = current;
            candidates.clear();
            generation++;
            // First occurrence in the original 27-cell traversal wins exact ties at joints.
            for (int i = cx-1; i <= cx+1; i++) for (int j = cy-1; j <= cy+1; j++) {
                for (int k = cz-1; k <= cz+1; k++) {
                    var list = buckets.get(key(i,j,k));
                    if (list == null) continue;
                    for (int n = 0; n < list.size(); n++) {
                        var line = list.get(n);
                        if (line.seen == generation) continue;
                        line.seen = generation;
                        candidates.add(line);
                    }
                }
            }
        }
        return closest(candidates, x,y,z);
    }

    // Player probes use a separate grid expanded by the largest possible wet radius.
    // Every possible hit AND every closer (including dry) line is in this cell, in insertion order.
    T nearestInCell(double x, double y, double z) {
        var list = buckets.get(key(cell(x),cell(y),cell(z)));
        return list == null ? null : closest(list, x,y,z);
    }

    private T closest(ArrayList<Line<T>> lines, double x, double y, double z) {
        double best = Double.MAX_VALUE;
        T result = null;
        for (int i = 0; i < lines.size(); i++) {
            var s = lines.get(i);
            double dot = (x-s.x)*s.dx + (y-s.y)*s.dy + (z-s.z)*s.dz;
            double t = Math.clamp(dot / s.lengthSq, 0.0, 1.0);
            double a = x-(s.x+s.dx*t), b = y-(s.y+s.dy*t), c = z-(s.z+s.dz*t);
            double d = a*a + b*b + c*c;
            if (d < best) { result = s.value; best = d; }
        }
        return result;
    }
}
