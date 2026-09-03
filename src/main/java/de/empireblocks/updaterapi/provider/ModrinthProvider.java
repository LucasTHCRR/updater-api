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

    private static final List<String> ACCEPTED_LOADERS =
            List.of("paper", "bukkit", "spigot", "folia", "purpur");

    private final String projectId;
    private final String userAgent;
    private final boolean requireMatchingGameVersion;

    public ModrinthProvider(String projectId, String userAgent) {
        this(projectId, userAgent, true);
    }

    public ModrinthProvider(String projectId, String userAgent, boolean requireMatchingGameVersion) {
        this.projectId = projectId;
        this.userAgent = userAgent;
        this.requireMatchingGameVersion = requireMatchingGameVersion;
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

    private static boolean hasAcceptedLoader(JsonObject v) {
        JsonArray loaders = v.getAsJsonArray("loaders");
        if (loaders == null) return false;
        for (JsonElement l : loaders) {
            if (ACCEPTED_LOADERS.contains(l.getAsString().toLowerCase(Locale.ROOT))) return true;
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
