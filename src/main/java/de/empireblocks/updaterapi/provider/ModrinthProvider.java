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
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.empireblocks.updaterapi.UpdateProvider;
import de.empireblocks.updaterapi.UpdateVersion;
import de.empireblocks.updaterapi.Versions;
import de.empireblocks.updaterapi.internal.Http;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Queries the Modrinth API (v2) for the newest matching version of a project.
 * https://docs.modrinth.com/api/operations/getprojectversions/
 *
 * {@code projectId} must be the fixed, alphanumeric project ID (e.g.
 * "AANobbMI"), not the slug from the URL. The slug can change and is not
 * necessarily unique - two plugins can be named alike, so a name-based call
 * could in the worst case hit the wrong project. The ID is on the Modrinth
 * project page under "..." -&gt; "Copy ID", or in the response of
 * {@code https://api.modrinth.com/v2/project/<slug-or-id>} as field "id".
 */
public final class ModrinthProvider implements UpdateProvider {

    /** Server platforms, the default. A proxy plugin has to say so, see {@link Builder#loaders}. */
    public static final Set<String> SERVER_LOADERS =
            Set.of("paper", "bukkit", "spigot", "folia", "purpur");

    /** For plugins published against BungeeCord or Velocity. */
    public static final Set<String> PROXY_LOADERS = Set.of("bungeecord", "velocity", "waterfall");

    private final String projectId;
    private final String userAgent;
    private final boolean requireMatchingGameVersion;
    private final boolean requireHash;
    private final Set<String> acceptedLoaders;

    public ModrinthProvider(String projectId, String userAgent) {
        this(projectId, userAgent, true);
    }

    public ModrinthProvider(String projectId, String userAgent, boolean requireMatchingGameVersion) {
        this(builder(projectId).userAgent(userAgent).requireMatchingGameVersion(requireMatchingGameVersion));
    }

    private ModrinthProvider(Builder b) {
        this.projectId = b.projectId;
        this.userAgent = b.userAgent;
        this.requireMatchingGameVersion = b.requireMatchingGameVersion;
        this.requireHash = b.requireHash;
        this.acceptedLoaders = Set.copyOf(b.loaders);
    }

    public static Builder builder(String projectId) {
        return new Builder(projectId);
    }

    public static final class Builder {
        private final String projectId;
        private String userAgent = "updater-api";
        private boolean requireMatchingGameVersion = true;
        private boolean requireHash = true;
        private Set<String> loaders = SERVER_LOADERS;

        private Builder(String projectId) { this.projectId = projectId; }

        public Builder userAgent(String userAgent) { this.userAgent = userAgent; return this; }

        /**
         * Skip versions that do not list the running Minecraft version. On by default.
         *
         * Matching is by exact string, deliberately: guessing that "1.21.x" covers 1.21.4
         * would offer downloads nobody tested. The cost is that a release which forgets a
         * game version is invisible to every server on it, without a word in any log.
         */
        public Builder requireMatchingGameVersion(boolean v) { this.requireMatchingGameVersion = v; return this; }

        /**
         * Skip versions whose file carries no hash. On by default.
         *
         * This file is about to be staged as the plugin's own replacement. Without a hash
         * there is no way to tell a complete download from a truncated one, and the next
         * restart installs whatever arrived. Turn it off only for a source that never
         * publishes hashes and that you trust for other reasons.
         */
        public Builder requireHash(boolean v) { this.requireHash = v; return this; }

        /** Which loaders count as "for this plugin" - {@link #SERVER_LOADERS} by default. */
        public Builder loaders(Set<String> loaders) { this.loaders = Set.copyOf(loaders); return this; }

        public ModrinthProvider build() { return new ModrinthProvider(this); }
    }

    @Override
    public String name() {
        return "Modrinth";
    }

    @Override
    public UpdateVersion fetchLatest(String minecraftVersion, Set<String> acceptedTypes) throws Exception {
        JsonArray versions = Http.getJson(
                "https://api.modrinth.com/v2/project/" + projectId + "/version",
                userAgent, null).getAsJsonArray();
        return pickBest(versions, minecraftVersion, acceptedTypes);
    }

    /**
     * Picks the highest version this server could actually install.
     *
     * Separated from the request so the decision can be tested without a network. It is the
     * part that decides what lands in a plugins folder, and every filter in it is there
     * because the alternative is a download that does not fit.
     */
    UpdateVersion pickBest(JsonArray versions, String minecraftVersion, Set<String> acceptedTypes) {
        UpdateVersion best = null;

        for (JsonElement el : versions) {
            if (!el.isJsonObject()) continue;
            JsonObject v = el.getAsJsonObject();

            String type = Http.optString(v, "version_type", "release").toLowerCase(Locale.ROOT);
            if (!acceptedTypes.contains(type)) continue;
            if (!hasAcceptedLoader(v)) continue;
            if (requireMatchingGameVersion && !supportsGameVersion(v, minecraftVersion)) continue;

            JsonArray files = v.getAsJsonArray("files");
            if (files == null || files.isEmpty()) continue;

            JsonObject file = primaryFile(files);
            if (file == null) continue;

            JsonObject hashes = file.getAsJsonObject("hashes");
            String sha512 = hashes == null ? null : Http.optString(hashes, "sha512", null);
            if (requireHash && (sha512 == null || sha512.isEmpty())) continue;

            String versionNumber = Http.optString(v, "version_number", null);
            String downloadUrl = Http.optString(file, "url", null);
            String fileName = Http.optString(file, "filename", null);
            if (versionNumber == null || downloadUrl == null || fileName == null) continue;

            UpdateVersion candidate = new UpdateVersion(
                    versionNumber, fileName, downloadUrl,
                    sha512, sha512 != null ? "SHA-512" : null,
                    file.has("size") ? file.get("size").getAsLong() : -1L,
                    name());

            if (best == null || Versions.compare(candidate.versionNumber(), best.versionNumber()) > 0) {
                best = candidate;
            }
        }
        return best;
    }

    private static JsonObject primaryFile(JsonArray files) {
        for (JsonElement f : files) {
            JsonObject o = f.getAsJsonObject();
            if (o.has("primary") && o.get("primary").getAsBoolean()) return o;
        }
        return files.get(0).getAsJsonObject();
    }

    private boolean hasAcceptedLoader(JsonObject v) {
        JsonArray loaders = v.getAsJsonArray("loaders");
        if (loaders == null) return false;
        for (JsonElement l : loaders) {
            if (acceptedLoaders.contains(l.getAsString().toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    private static boolean supportsGameVersion(JsonObject v, String serverMc) {
        if (serverMc == null) return true;
        JsonArray gameVersions = v.getAsJsonArray("game_versions");
        if (gameVersions == null) return false;
        for (JsonElement g : gameVersions) {
            if (g.getAsString().equalsIgnoreCase(serverMc)) return true;
        }
        return false;
    }
}
