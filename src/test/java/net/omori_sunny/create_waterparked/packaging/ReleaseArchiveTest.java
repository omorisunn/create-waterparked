package net.omori_sunny.create_waterparked.packaging;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/** Read the finished mod jar. The Gradle test classpath can otherwise hide missing resources. */
final class ReleaseArchiveTest {
    private static final String ID = "create_waterparked";
    private static final String ASSETS = "assets/" + ID + "/";
    private static final Pattern ARGUMENT = Pattern.compile("(?<!%)%(?:[0-9]+\\$)?[sd]");
    private static final Set<String> entries = new HashSet<>();
    private static final Map<String, JsonElement> json = new HashMap<>();
    private static ZipFile jar;

    @BeforeAll
    static void openArchive() throws IOException {
        jar = new ZipFile(System.getProperty("waterparked.archive"));
        var files = jar.entries();
        while (files.hasMoreElements()) {
            var entry = files.nextElement();
            var path = entry.getName();
            assertTrue(entries.add(path), "Duplicate entry " + path);
            if (entry.isDirectory() || !path.endsWith(".json")) continue;
            try (var reader = new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8)) {
                json.put(path, JsonParser.parseReader(reader));
            } catch (RuntimeException ex) {
                fail("Unreadable JSON in " + path, ex);
            }
        }
    }

    @AfterAll
    static void closeArchive() throws IOException {
        if (jar != null) jar.close();
        entries.clear();
        json.clear();
    }

    @Test
    void shipsOnlyProductionClassesAndResources() {
        for (String path : List.of("META-INF/accesstransformer.cfg", "LICENSE", "icon.png")) {
            assertTrue(entries.contains(path), path);
        }
        for (String path : entries) {
            assertFalse(path.startsWith("/") || path.contains("../") || path.contains("\\"), path);
            assertFalse(path.contains("/gametest/") || path.contains("/idleprofile/") ||
                    path.endsWith("/pool_test.nbt") || path.endsWith("log4j2-test.xml"), path);
        }
    }

    @Test
    void recipeAdvancementsUnlockPackagedRecipes() {
        String data = "data/" + ID + "/";
        int count = 0;
        for (String path : json.keySet()) {
            if (!path.startsWith(data + "advancement/recipes/")) continue;
            var rewards = object(path).getAsJsonObject("rewards");
            for (var recipe : rewards.getAsJsonArray("recipes")) {
                String name = recipe.getAsString();
                if (!name.startsWith(ID + ":")) continue;
                String resource = data + "recipe/" + name.substring(ID.length() + 1) + ".json";
                assertTrue(json.containsKey(resource), () -> path + " unlocks missing " + resource);
                count++;
            }
        }
        assertTrue(count > 0, "No recipe unlocks in the release archive");
    }

    @Test
    void modelAndTextureReferencesResolveInTheArchive() {
        assertTrue(entries.contains(ASSETS + "models/item/brass_stopwatch.json"));
        assertTrue(entries.contains(ASSETS + "blockstates/cyan_pool_tiles.json"));
        for (var entry : json.entrySet()) {
            var path = entry.getKey();
            if (path.startsWith(ASSETS + "blockstates/")) {
                verifyVariants(entry.getValue(), path);
            } else if (path.startsWith(ASSETS + "models/")) {
                var model = entry.getValue().getAsJsonObject();
                reference(model.get("parent"), "models/", ".json", path);
                if (model.has("overrides")) verifyVariants(model.get("overrides"), path);
                if (!model.has("textures")) continue;
                for (var texture : model.getAsJsonObject("textures").entrySet()) {
                    reference(texture.getValue(), "textures/", ".png", path);
                }
            }
        }
    }

    @Test
    void translationsAgreeOnKeysAndArguments() {
        var english = object(ASSETS + "lang/en_us.json");
        var chinese = object(ASSETS + "lang/zh_cn.json");
        assertEquals(english.keySet(), chinese.keySet(), "Translation keys");
        for (String key : english.keySet()) {
            String en = english.get(key).getAsString();
            String zh = chinese.get(key).getAsString();
            assertEquals(ARGUMENT.matcher(en).results().count(), ARGUMENT.matcher(zh).results().count(), key);
        }
    }

    private static JsonObject object(String path) {
        assertTrue(json.containsKey(path), path);
        return json.get(path).getAsJsonObject();
    }

    private static void verifyVariants(JsonElement node, String from) {
        if (node.isJsonObject()) {
            for (var pair : node.getAsJsonObject().entrySet()) {
                if (pair.getKey().equals("model")) reference(pair.getValue(), "models/", ".json", from);
                else verifyVariants(pair.getValue(), from);
            }
        } else if (node.isJsonArray()) {
            for (var sub : node.getAsJsonArray()) verifyVariants(sub, from);
        }
    }

    private static void reference(JsonElement target, String dir, String extension, String from) {
        if (target == null || !target.isJsonPrimitive()) return;
        String id = target.getAsString();
        if (!id.startsWith(ID + ":")) return;
        String path = ASSETS + dir + id.substring(ID.length() + 1) + extension;
        assertTrue(entries.contains(path), () -> from + " references missing " + path);
    }
}
