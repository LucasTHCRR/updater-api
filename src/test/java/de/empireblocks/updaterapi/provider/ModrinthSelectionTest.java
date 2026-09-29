/*
 * Copyright 2026 LucasTHCR
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.empireblocks.updaterapi.provider;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import de.empireblocks.updaterapi.UpdateVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * What the provider decides to hand back, which is what ends up in a plugins folder.
 *
 * Driven through pickBest so no network is involved: the filters are the interesting part,
 * and each one is here because the alternative is a download that does not fit the server
 * asking for it.
 */
class ModrinthSelectionTest {

    /** One Modrinth version entry, shaped like the real API answer. */
    private static String version(String number, String type, String loaders,
                                  String gameVersions, String hash) {
        String hashes = hash == null ? "{}" : "{\"sha512\":\"" + hash + "\"}";
        return """
            {"version_number":"%s","version_type":"%s","loaders":[%s],
             "game_versions":[%s],
             "files":[{"primary":true,"filename":"p-%s.jar",
                       "url":"https://example.invalid/p-%s.jar","size":123,"hashes":%s}]}
            """.formatted(number, type, loaders, gameVersions, number, number, hashes);
    }

    private static JsonArray array(String... entries) {
        return JsonParser.parseString("[" + String.join(",", entries) + "]").getAsJsonArray();
    }

    private static final String SHA = "a".repeat(128);

    @Test
    @DisplayName("the highest accepted version wins")
    void highestWins() {
        UpdateVersion best = ModrinthProvider.builder("x").build().pickBest(array(
                version("1.0.0", "release", "\"paper\"", "\"1.21.1\"", SHA),
                version("1.2.0", "release", "\"paper\"", "\"1.21.1\"", SHA),
                version("1.1.0", "release", "\"paper\"", "\"1.21.1\"", SHA)),
                "1.21.1", Set.of("release"));

        assertNotNull(best);
        assertEquals("1.2.0", best.versionNumber());
        assertEquals("SHA-512", best.hashAlgorithm());
    }

    @Test
    @DisplayName("a channel the server did not ask for is skipped")
    void unacceptedChannelSkipped() {
        UpdateVersion best = ModrinthProvider.builder("x").build().pickBest(array(
                version("2.0.0", "beta", "\"paper\"", "\"1.21.1\"", SHA),
                version("1.0.0", "release", "\"paper\"", "\"1.21.1\"", SHA)),
                "1.21.1", Set.of("release"));

        assertEquals("1.0.0", best.versionNumber(), "the higher one is a beta nobody asked for");
    }

    @Test
    @DisplayName("a version that does not list this Minecraft version is skipped")
    void gameVersionMustMatch() {
        JsonArray versions = array(
                version("2.0.0", "release", "\"paper\"", "\"1.21.1\"", SHA),
                version("1.0.0", "release", "\"paper\"", "\"26.3\"", SHA));

        assertEquals("1.0.0",
                ModrinthProvider.builder("x").build().pickBest(versions, "26.3", Set.of("release"))
                        .versionNumber());

        assertEquals("2.0.0",
                ModrinthProvider.builder("x").requireMatchingGameVersion(false).build()
                        .pickBest(versions, "26.3", Set.of("release")).versionNumber(),
                "with the check off the highest wins regardless");
    }

    /**
     * The file is about to replace the plugin itself. Without a hash a truncated download
     * cannot be told from a complete one, and the next restart installs whatever arrived.
     */
    @Test
    @DisplayName("a version without a hash is skipped by default")
    void hashRequiredByDefault() {
        JsonArray versions = array(
                version("2.0.0", "release", "\"paper\"", "\"1.21.1\"", null),
                version("1.0.0", "release", "\"paper\"", "\"1.21.1\"", SHA));

        assertEquals("1.0.0",
                ModrinthProvider.builder("x").build().pickBest(versions, "1.21.1", Set.of("release"))
                        .versionNumber(),
                "the higher one carries no hash");

        UpdateVersion loose = ModrinthProvider.builder("x").requireHash(false).build()
                .pickBest(versions, "1.21.1", Set.of("release"));
        assertEquals("2.0.0", loose.versionNumber(), "unless the caller opts out");
        assertNull(loose.hashAlgorithm());
    }

    /**
     * The default loader set is the Bukkit family. A proxy plugin publishes against
     * bungeecord or velocity and would otherwise never find its own releases.
     */
    @Test
    @DisplayName("a proxy plugin finds nothing until it says which loaders it means")
    void proxyLoadersMustBeDeclared() {
        JsonArray versions = array(
                version("1.0.0", "release", "\"velocity\",\"bungeecord\"", "\"1.21.1\"", SHA));

        assertNull(ModrinthProvider.builder("x").build().pickBest(versions, "1.21.1", Set.of("release")),
                "default is server platforms, and this is neither");

        assertEquals("1.0.0",
                ModrinthProvider.builder("x").loaders(ModrinthProvider.PROXY_LOADERS).build()
                        .pickBest(versions, "1.21.1", Set.of("release")).versionNumber());
    }

    @Test
    @DisplayName("a release outranks the pre-release sharing its number")
    void channelBreaksTheTie() {
        UpdateVersion best = ModrinthProvider.builder("x").build().pickBest(array(
                version("2.0.0-ALPHA", "alpha", "\"paper\"", "\"1.21.1\"", SHA),
                version("2.0.0-RELEASE", "release", "\"paper\"", "\"1.21.1\"", SHA)),
                "1.21.1", Set.of("release", "alpha"));

        assertEquals("2.0.0-RELEASE", best.versionNumber());
    }

    @Test
    @DisplayName("nothing usable means nothing, not a broken candidate")
    void emptyAndUnusable() {
        ModrinthProvider p = ModrinthProvider.builder("x").build();
        assertNull(p.pickBest(array(), "1.21.1", Set.of("release")));
        assertNull(p.pickBest(array("{\"version_number\":\"1.0\",\"loaders\":[\"paper\"],"
                + "\"game_versions\":[\"1.21.1\"],\"files\":[]}"), "1.21.1", Set.of("release")),
                "a version with no file is not a candidate");
    }
}
