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

import java.util.Locale;
import java.util.Set;

/**
 * Queries the Hangar API (hangar.papermc.io) for the newest version of a project.
 * https://hangar.papermc.io/api-docs
 *
 * Hangar usually exposes one "PAPER" platform file per version with a direct
 * download URL and a SHA-256 checksum in {@code fileInfo.sha256Hash}, which is
 * carried over here — making the download just as verifiable as Modrinth's.
 * If the field is missing (externally hosted versions, which only have an
 * {@code externalUrl}), the hash stays {@code null} and
 * {@link de.empireblocks.updaterapi.UpdateVersion#hasHash()} reports that correctly.
 */
public final class HangarProvider implements UpdateProvider {

    private final String author;
    private final String slug;
    private final String userAgent;

    /**
     * @param author Hangar author or organisation name, e.g. "LucasTHCR"
     * @param slug   project slug as it appears in the Hangar URL, e.g. "ViewDistanceTweaks"
     */
    public HangarProvider(String author, String slug, String userAgent) {
        this.author = author;
        this.slug = slug;
        this.userAgent = userAgent;
    }

    @Override
    public String name() {
        return "Hangar";
    }

    @Override
    public UpdateVersion fetchLatest(String minecraftVersion, Set<String> acceptedTypes) throws Exception {
        JsonObject page = Http.getJson(
                "https://hangar.papermc.io/api/v1/projects/" + author + "/" + slug + "/versions?limit=25&offset=0",
                userAgent, null).getAsJsonObject();

        JsonArray result = page.getAsJsonArray("result");
        if (result == null) return null;

        UpdateVersion best = null;

        for (JsonElement el : result) {
            JsonObject v = el.getAsJsonObject();

            String channel = optChannelName(v).toLowerCase(Locale.ROOT);
            if (!acceptedTypes.contains(channel)) continue;

            JsonObject downloads = v.getAsJsonObject("downloads");
            if (downloads == null) continue;
            JsonObject paper = downloads.getAsJsonObject("PAPER");
            if (paper == null) continue; // no file built for this platform

            // Externally hosted versions carry only externalUrl instead of
            // downloadUrl. That is not a Hangar address, but the downloader checks
            // it for https before fetching anything anyway.
            String downloadUrl = Http.optString(paper, "downloadUrl", null);
            if (downloadUrl == null) downloadUrl = Http.optString(paper, "externalUrl", null);

            String fileName = null;
            String sha256 = null;
            JsonObject fileInfo = paper.getAsJsonObject("fileInfo");
            if (fileInfo != null) {
                fileName = Http.optString(fileInfo, "name", null);
                sha256 = Http.optString(fileInfo, "sha256Hash", null);
            }
            long size = fileInfo != null && fileInfo.has("sizeBytes") ? fileInfo.get("sizeBytes").getAsLong() : -1L;

            String versionNumber = Http.optString(v, "name", null);
            if (versionNumber == null || downloadUrl == null) continue;
            if (fileName == null) fileName = slug + "-" + versionNumber + ".jar";

            UpdateVersion candidate = new UpdateVersion(
                    versionNumber, fileName, downloadUrl,
                    sha256, sha256 != null ? "SHA-256" : null,
                    size, name());

            if (best == null || Versions.compare(candidate.versionNumber(), best.versionNumber()) > 0) {
                best = candidate;
            }
        }
        return best;
    }

    private static String optChannelName(JsonObject v) {
        JsonObject channel = v.getAsJsonObject("channel");
        if (channel == null) return "release";
        return Http.optString(channel, "name", "release");
    }
}
