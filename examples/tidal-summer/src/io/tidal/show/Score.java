package io.tidal.show;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Local stage props. No player positions, route interpolation or shot clock. */
final class Score {
    record Room(String name, AABB bounds) {}
    record Machine(BlockPos pos, String id, int delay) {}
    record Station(String kind, BlockPos start, BlockPos end, String item, int length, int speed) {}
    record Cue(Vec3 near, Vec3 p, String kind) {}
    record Look(Vec3 near, Vec3 target, double weight, double reach) {}
    record Gate(Vec3 p, BlockPos drive, JsonArray parts) {}

    final int scenery;
    final JsonArray actors, rides, pods;
    final List<Machine> machines = new ArrayList<>();
    final List<Station> stations = new ArrayList<>();
    final List<Cue> cues = new ArrayList<>();
    final List<Look> looks = new ArrayList<>();
    final List<Gate> gates = new ArrayList<>();
    final List<Room> rooms = new ArrayList<>();

    static Score load(Path where) throws IOException {
        if (!Files.isRegularFile(where, LinkOption.NOFOLLOW_LINKS) || Files.size(where) > 4*1024*1024)
            return null;
        try (var f = Files.newBufferedReader(where, StandardCharsets.UTF_8)) {
            var data = JsonParser.parseReader(f).getAsJsonObject();
            if (data.get("format").getAsInt() != 3) return null;
            return new Score(data);
        }
    }

    static Score packaged() throws IOException {
        try (var stream = Score.class.getResourceAsStream("scenery.json")) {
            if (stream == null) return null;
            var d = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            return d.get("format").getAsInt() == 3 ? new Score(d) : null;
        }
    }

    private Score(JsonObject o) {
        scenery = Objects.hash(o.get("rooms"), o.get("actors"), o.get("rides"), o.get("pods"),
            o.get("triggers"), o.get("gates"));
        actors = o.getAsJsonArray("actors");
        rides = o.getAsJsonArray("rides");
        pods = o.getAsJsonArray("pods");
        for (var e : o.getAsJsonArray("rooms")) {
            var r = e.getAsJsonObject();
            rooms.add(new Room(r.get("name").getAsString(), new AABB(vec(r.get("lo")), vec(r.get("hi")))));
        }
        for (var e : o.getAsJsonArray("looks")) {
            var r = e.getAsJsonObject();
            double reach = r.get("reach").getAsDouble(), weight = r.get("weight").getAsDouble();
            if (!(reach > 0 && reach < 128 && weight >= 0 && weight <= 1))
                throw new IllegalArgumentException("Invalid subject");
            looks.add(new Look(vec(r.get("near")), vec(r.get("target")), weight, reach));
        }
        for (var e : o.getAsJsonArray("machines")) {
            var r = e.getAsJsonObject();
            machines.add(new Machine(pos(r.get("p")), r.get("name").getAsString(),
                r.has("delay") ? r.get("delay").getAsInt() : -1));
        }
        for (var e : o.getAsJsonArray("stations")) {
            var r = e.getAsJsonObject();
            stations.add(new Station(r.get("kind").getAsString(), pos(r.get("start")), pos(r.get("end")),
                r.get("item").getAsString(), r.get("length").getAsInt(), r.get("speed").getAsInt()));
        }
        for (var e : o.getAsJsonArray("triggers")) {
            var r = e.getAsJsonObject();
            cues.add(new Cue(vec(r.get("near")), vec(r.get("p")), r.get("kind").getAsString()));
        }
        for (var e : o.getAsJsonArray("gates")) {
            var r = e.getAsJsonObject();
            gates.add(new Gate(vec(r.get("p")), pos(r.get("drive")), r.getAsJsonArray("blocks")));
        }
    }

    static Vec3 vec(JsonElement xyz) {
        var a = xyz.getAsJsonArray();
        if (a.size() != 3) throw new IllegalArgumentException("Expected xyz");
        var v = new Vec3(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
        if (!(v.lengthSqr() < 30000.0 * 30000.0)) throw new IllegalArgumentException("Bad location");
        return v;
    }

    static BlockPos pos(JsonElement xyz) { return BlockPos.containing(vec(xyz)); }

    Room room(Vec3 p) {
        for (var r : rooms) if (r.bounds.contains(p)) return r;
        return null;
    }

    boolean near(String name, Vec3 p, double distance) {
        for (var r : rooms) if (name.equals(r.name)) return r.bounds.distanceToSqr(p) <= distance*distance;
        return false;
    }
}
