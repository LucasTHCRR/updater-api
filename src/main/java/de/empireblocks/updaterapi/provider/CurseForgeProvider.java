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

import java.util.Map;
import java.util.Set;

/**
 * Queries the CurseForge API for the newest version of a project.
 * https://docs.curseforge.com/
 *
 * Requires an API key (the "x-api-key" header), which CurseForge only hands
 * out on request. When none is set ({@code apiKey} null or blank),
 * {@link #isEnabled()} reports {@code false} and
 * {@link de.empireblocks.updaterapi.UpdaterAPI} skips this provider
 * automatically - no error, no exception.
 */
public final class CurseForgeProvider implements UpdateProvider {

    private final long modId;
    private final String apiKey;
    private final String userAgent;

    /**
     * @param modId numeric CurseForge project ID (shown on the project page as "Project ID")
     */
    public CurseForgeProvider(long modId, String apiKey, String userAgent) {
        this.modId = modId;
        this.apiKey = apiKey;
        this.userAgent = userAgent;
    }

    @Override
    public String name() {
        return "CurseForge";
    }

    @Override
    public boolean isEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public UpdateVersion fetchLatest(String minecraftVersion, Set<String> acceptedTypes) throws Exception {
        if (!isEnabled()) return null; // safety net, in case it is called directly instead of through UpdaterAPI

        JsonObject response = Http.getJson(
                "https://api.curseforge.com/v1/mods/" + modId + "/files?pageSize=25",
                userAgent, Map.of("x-api-key", apiKey)).getAsJsonObject();

        JsonArray data = response.getAsJsonArray("data");
        if (data == null) return null;

        UpdateVersion best = null;

        for (JsonElement el : data) {
            JsonObject f = el.getAsJsonObject();

            // releaseType: 1 = release, 2 = beta, 3 = alpha
            int releaseType = f.has("releaseType") ? f.get("releaseType").getAsInt() : 1;
            String type = switch (releaseType) {
                case 2 -> "beta";
                case 3 -> "alpha";
                default -> "release";
            };
            if (!acceptedTypes.contains(type)) continue;

            if (minecraftVersion != null && !supportsGameVersion(f, minecraftVersion)) continue;

            String downloadUrl = Http.optString(f, "downloadUrl", null);
            String fileName = Http.optString(f, "fileName", null);
            String displayName = Http.optString(f, "displayName", fileName);
            if (downloadUrl == null || fileName == null || displayName == null) continue;

            String sha1 = extractSha1(f); // CurseForge mainly serves SHA-1, no SHA-512
            long size = f.has("fileLength") ? f.get("fileLength").getAsLong() : -1L;

            UpdateVersion candidate = new UpdateVersion(
                    displayName, fileName, downloadUrl,
                    sha1, sha1 != null ? "SHA-1" : null,
                    size, name());

            if (best == null || Versions.compare(candidate.versionNumber(), best.versionNumber()) > 0) {
                best = candidate;
            }
        }
        return best;
    }

    private static boolean supportsGameVersion(JsonObject f, String serverMc) {
        JsonArray versions = f.getAsJsonArray("gameVersions");
        if (versions == null) return true; // not stated - do not discard on it
        for (JsonElement g : versions) {
            if (g.getAsString().equalsIgnoreCase(serverMc)) return true;
        }
        return false;
    }

    /**
     * CurseForge serves hashes as an array of {algo, value} pairs, algo 1 = SHA-1.
     * No SHA-512 available; the downloader has to cope with that (see
     * {@link UpdateVersion#hasHash()}).
     */
    private static String extractSha1(JsonObject f) {
        JsonArray hashes = f.getAsJsonArray("hashes");
        if (hashes == null) return null;
        for (JsonElement h : hashes) {
            JsonObject o = h.getAsJsonObject();
            if (o.has("algo") && o.get("algo").getAsInt() == 1) {
                return Http.optString(o, "value", null);
            }
        }
        return null;
    }
}
