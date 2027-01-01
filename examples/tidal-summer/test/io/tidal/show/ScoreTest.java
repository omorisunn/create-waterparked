package io.tidal.show;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.omori_sunny.create_waterparked.client.SlideClientSession.RideView;

/** Standalone checks of the packaged companion against an exported, unplayed world. */
public final class ScoreTest {
    private static void check(boolean passes, String message) {
        if (!passes) throw new AssertionError(message);
    }

    private static void close(double actual, double expected) {
        check(Math.abs(actual - expected) < 1e-5, "Expected " + expected + ", got " + actual);
    }

    private static void rejectLegacy() throws IOException {
        var old = Files.createTempFile("tidal-legacy-", ".json");
        try {
            Files.writeString(old, """
                    {"format":2,"sections":[{"frames":[[1,2,3,0,0,0,0]]}]}
                    """);
            check(Score.load(old) == null, "Loaded a legacy playback guide");
        } finally {
            Files.deleteIfExists(old);
        }
    }

    private static void noPlayback(JsonElement node) {
        if (node.isJsonArray()) {
            node.getAsJsonArray().forEach(ScoreTest::noPlayback);
        } else if (node.isJsonObject()) {
            for (var field : node.getAsJsonObject().entrySet()) {
                switch (field.getKey()) {
                    case "sections", "frames", "frequency", "total", "track", "camera", "rider", "player" ->
                        throw new AssertionError("Found playback field " + field.getKey());
                }
                noPlayback(field.getValue());
            }
        }
    }

    private static void checkRooms(Score score) {
        Set<String> names = new HashSet<>();
        for (var room : score.rooms) {
            var box = room.bounds();
            check(names.add(room.name()), "Duplicate room " + room.name());
            check(box.getXsize() > 0 && box.getYsize() > 0 && box.getZsize() > 0, "Empty room");
            check(score.room(box.getCenter()) == room, "Wrong room at centre of " + room.name());
            for (var other : score.rooms) {
                if (room != other) check(!box.intersects(other.bounds()), "Ambiguous room " + room.name());
            }
            // Virtual eyes through a portal can be outside the event room.
            double radius = switch (room.name()) {
                case "factory" -> 36;
                case "ocean" -> 18;
                default -> 0;
            };
            if (radius > 0) {
                var centre = box.getCenter();
                var edge = new Vec3(box.maxX, centre.y, centre.z);
                check(score.near(room.name(), edge.add(radius - 1, 0, 0), radius), "Lost portal fog");
                check(!score.near(room.name(), edge.add(radius + 1, 0, 0), radius), "Fog outside room");
            }
        }
        check(names.containsAll(Set.of("home", "resort", "factory", "ocean")), "Missing key locations");
        check(!score.looks.isEmpty() && !score.cues.isEmpty(), "No spatial guide or effects");
        for (var look : score.looks) {
            check(score.room(look.near()) != null, "Focus trigger outside every room");
            check(look.near().distanceToSqr(look.target()) >= 1, "Focus target is on the lens");
        }
        for (var cue : score.cues) {
            check(score.room(cue.near()) != null && cue.p().distanceToSqr(cue.near()) < 75 * 75,
                    "Unreachable " + cue.kind() + " effect at " + cue.p());
        }
    }

    private static void checkLens(Score score) {
        // Stay outside all subjects' influence to test the angular filter in
        // isolation. No specific placement of scenery near spawn is required.
        var focus = new ScenicLook();
        var eye = new Vec3(0, -10000, 0);
        var view = new RideView(eye, new Vec3(.01, 0, -1).normalize(), 90, 28);
        for (int pass = 0; pass < 2; pass++) {
            focus.clear();
            float yaw = pass == 0 ? 179 : -181;
            focus.update(score, view, 0, yaw, 18);
            close(focus.yaw(yaw), yaw);
            close(focus.pitch(18), 18);
            close(focus.roll(), 0);
            close(focus.zoom(70), 70);
            for (int i = 1; i <= 30; ++i) {
                focus.update(score, view, i / 20., yaw, 18);
                check(Math.abs(focus.yaw(yaw) - yaw) < 3, "Yaw turned the long way");
                check(Math.abs(focus.roll()) <= 5.201, "Excessive camera bank");
                check(focus.zoom(70) >= 70 && focus.zoom(70) <= 84, "Unbounded lens");
            }
            check(Math.abs(focus.pitch(18)) < .01 && focus.zoom(70) > 74, "Lens never engaged");
            check(view.getEye().equals(eye), "Lens moved the eye");
        }
        for (int fps : new int[]{10, 30, 60, 144}) {
            focus.clear();
            var flat = new RideView(eye, new Vec3(0, 0, 1), 0, 40);
            focus.update(score, flat, 0, 0, 0);
            var steep = new RideView(eye, new Vec3(1, 1, 0).normalize(), 110, 35);
            for (int i = 1; i <= fps; i++) {
                float y = focus.yaw(0);
                float p = focus.pitch(0);
                focus.update(score, steep, (double)i / fps, 0, 0);
                check(Math.hypot(focus.yaw(0) - y, focus.pitch(0) - p) <= 122.001 / fps,
                        "Unbounded change at the catch");
            }
            var through = new RideView(eye.add(90, 0, -30), new Vec3(1, 0, 0), 0, 25);
            focus.update(score, through, 1, 170, 8);
            close(focus.yaw(170), 170);
            close(focus.pitch(8), 8);

            for (int rate : new int[]{-190, -150, 150, 190}) {
                focus.clear();
                focus.update(score, flat, 0, 0, 0);
                for (int i = 1; i <= 6 * fps; i++) {
                    double t = (double)i / fps, angle = Math.toRadians(rate * t);
                    var forward = new Vec3(-Math.sin(angle), -.08, Math.cos(angle)).normalize();
                    var orbit = new RideView(eye, forward, 5, 40);
                    float last = focus.yaw(0);
                    focus.update(score, orbit, t, 0, 0);
                    double delta = (focus.yaw(0) - last) * Math.signum(rate);
                    check(delta > 0 && delta <= 250.05 / fps, "Lost the direction of the helix");
                    check(Math.abs(focus.yaw(0) - rate * t) < (t < .6 ? 22 : 15),
                            "Fell behind the helix at " + fps + " fps");
                }
            }
        }
    }

    private static void checkLinks(Score score, JsonObject data) {
        var links = data.getAsJsonArray("links");
        Set<BlockPos> used = new HashSet<>();
        Set<String> seen = new HashSet<>();
        int offices = 0, galleries = 0;
        String expected = "home";
        for (var element : links) {
            var link = element.getAsJsonObject();
            String from = link.get("fromStage").getAsString(), to = link.get("toStage").getAsString();
            if (from.equals(to)) {
                check(expected.equals("home"), "Unexpected local passage");
                if (from.equals("skyport")) galleries++;
                else {
                    check(from.equals("liminal"), "Unknown relay");
                    offices++;
                }
            } else {
                check(from.equals(expected) && seen.add(from), "Broken circuit at " + from);
                expected = to;
            }
            var ends = link.getAsJsonArray("ends");
            check(ends.size() == 2, "Bad portal pair");
            var left = ends.get(0).getAsJsonObject();
            var right = ends.get(1).getAsJsonObject();
            var a = Score.pos(left.get("host"));
            var b = Score.pos(right.get("host"));
            check(used.add(a) && used.add(b) && a.distManhattan(b) == 1, "Invalid adjacent pair at " + a);
            var source = Score.vec(left.get("p"));
            var target = Score.vec(right.get("p"));
            check(score.room(source) != null && score.room(source).name().equals(from), "Wrong exit " + from);
            check(score.room(target) != null && score.room(target).name().equals(to), "Wrong entry " + to);
            // Exercise the actual lens discontinuity on opposite sides of the
            // aperture. On arrival the engine has carried a -90 degree gaze.
            // Follow the destination from that angle without skipping the pan.
            if (source.distanceToSqr(target) > 8 * 8) {
                var before = new RideView(source, new Vec3(-1, 0, 0), 0, 18);
                var after = new RideView(target, new Vec3(1, 0, .1).normalize(), 0, 18);
                var crossing = new ScenicLook();
                var landed = new ScenicLook();
                for (int i = 0; i <= 60; ++i) crossing.update(score, before, i / 20., 90, 0);
                landed.update(score, after, 3, -90, 0);
                for (int i = 61; i <= 100; ++i) {
                    crossing.update(score, after, i / 20., -90, 0);
                    landed.update(score, after, i / 20., -90, 0);
                    close(crossing.yaw(-90), landed.yaw(-90));
                    close(crossing.pitch(0), landed.pitch(0));
                    if (i == 61) check(Math.abs(crossing.yaw(-90) + 90) < 6.11,
                            "Look skipped the aperture transport");
                }
            }
        }
        var rooms = new HashSet<String>();
        score.rooms.forEach(r -> rooms.add(r.name()));
        var circuit = new HashSet<>(rooms);
        if (rooms.contains("skyport") || rooms.contains("coastline")) {
            check(offices == 4 && galleries == 1, "Missing office or harbour passage");
            check(circuit.contains("skyport") && circuit.contains("coastline"), "Incomplete harbour");
            check(score.near("skyport", Vec3.atCenterOf(Harbour.CLOUD.above(60)), 1) &&
                  score.near("coastline", Vec3.atCenterOf(Harbour.RAIL.offset(8, 52, 80)), 1), "Misplaced departure");
        }
        check(expected.equals("home") && seen.size() == 12 && seen.equals(circuit), "Incomplete circuit");
    }

    private static void checkWaterworks(Score score) {
        Set<BlockPos> positions = new HashSet<>();
        Set<Integer> offsets = new HashSet<>();
        boolean spillway = false;
        for (var m : score.machines) {
            check(positions.add(m.pos()), "Duplicate fixture " + m.pos());
            spillway |= m.id().startsWith("flume_spillway_");
            if (!m.id().startsWith("fountain_nozzle_")) {
                check(m.delay() == -1, "Continuous pump uses the fountain clock");
                continue;
            }
            int d = m.delay();
            offsets.add(d);
            check(d >= 0 && d % 4 == 0 && !Waterworks.fountainOpen(d - 1, d), "Premature fountain");
            check(Waterworks.fountainOpen(d, d) && !Waterworks.fountainOpen(d + 40, d) &&
                    Waterworks.fountainOpen(d + 60, d) && !Waterworks.fountainOpen(d + 84, d) &&
                    Waterworks.fountainOpen(d + 104, d), "Broken pulse at " + m.pos());
        }
        check(spillway && offsets.size() > 1, "Missing waterfall or staggered fountain banks");
        check(!score.gates.isEmpty(), "No resort gate");
        for (var gate : score.gates) {
            Set<Integer> leaves = new HashSet<>();
            int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (var part : gate.parts()) {
                int z = (int) Score.vec(part.getAsJsonObject().get("p")).z;
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
            for (var part : gate.parts()) {
                int z = (int) Score.vec(part.getAsJsonObject().get("p")).z;
                int side = part.getAsJsonObject().get("sign").getAsInt();
                check(side * (2 * z - minZ - maxZ) > 0, "Gate would open inward at " + z);
                check(z + 7 * side < minZ || z + 7 * side > maxZ, "Gate pocket too short");
                leaves.add(side);
            }
            check(leaves.equals(Set.of(-1, 1)), "Missing gate leaf at " + gate.drive());
        }
        Set<String> stations = new HashSet<>();
        for (var s : score.stations) stations.add(s.kind());
        check(stations.containsAll(Set.of("press", "deck", "freight")), "Workshop is incomplete");
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Pass the world directory");
        rejectLegacy();
        var file = Path.of(args[0], "tidal-show.json");
        Score score = Score.load(file);
        check(score != null, "Missing, obsolete or oversized score");
        var data = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        check(data.get("format").getAsInt() == 3 && "public".equals(data.get("edition").getAsString()),
                "Expected the public spatial guide");
        noPlayback(data);
        check(!score.actors.isEmpty() && !score.rides.isEmpty() && !score.pods.isEmpty(), "Missing guests");
        Score packaged = Score.packaged();
        check(packaged != null && packaged.scenery == score.scenery, "Packaged scenery does not match");
        check(packaged.machines.isEmpty() && packaged.stations.isEmpty() && packaged.looks.isEmpty(),
                "Playback scenery may not control the world or camera");
        checkRooms(score);
        checkLens(score);
        checkLinks(score, data);
        checkWaterworks(score);
        System.out.printf("OK: %d rooms, %d focus subjects, %d effects, %d fixtures and a free entrance%n",
                score.rooms.size(), score.looks.size(), score.cues.size(), score.machines.size());
    }
}
