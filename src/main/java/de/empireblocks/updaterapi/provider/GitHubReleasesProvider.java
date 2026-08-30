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
import de.empireblocks.updaterapi.internal.Http;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Queries the GitHub REST API for a repository's newest release and takes the
 * first asset whose file name ends in {@code .jar}.
 * https://docs.github.com/en/rest/releases/releases
 *
 * Provides no hash — GitHub releases do not carry one. Anyone needing that has
 * to publish it separately as a release asset (a "checksums.txt", say) and
 * evaluate it themselves; that is deliberately not built in here, so as not to
 * prescribe a format.
 */
public final class GitHubReleasesProvider implements UpdateProvider {

    private static final Pattern JAR = Pattern.compile(".*\\.jar$", Pattern.CASE_INSENSITIVE);

    private final String owner;
    private final String repo;
    private final String userAgent;
    private final boolean includePrereleases;

    public GitHubReleasesProvider(String owner, String repo, String userAgent) {
        this(owner, repo, userAgent, false);
    }

    public GitHubReleasesProvider(String owner, String repo, String userAgent, boolean includePrereleases) {
        this.owner = owner;
        this.repo = repo;
        this.userAgent = userAgent;
        this.includePrereleases = includePrereleases;
    }

    @Override
    public String name() {
        return "GitHub";
    }

    @Override
    public UpdateVersion fetchLatest(String minecraftVersion, Set<String> acceptedTypes) throws Exception {
        JsonArray releases = Http.getJson(
                "https://api.github.com/repos/" + owner + "/" + repo + "/releases?per_page=15",
                userAgent, null).getAsJsonArray();

        for (JsonElement el : releases) {
            JsonObject r = el.getAsJsonObject();

            boolean draft = r.has("draft") && r.get("draft").getAsBoolean();
            boolean prerelease = r.has("prerelease") && r.get("prerelease").getAsBoolean();
            if (draft) continue;
            if (prerelease && !includePrereleases) continue;

            String type = prerelease ? "beta" : "release";
            if (!acceptedTypes.contains(type)) continue;

            String tag = Http.optString(r, "tag_name", null);
            if (tag == null) continue;

            JsonArray assets = r.getAsJsonArray("assets");
            if (assets == null) continue;

            for (JsonElement a : assets) {
                JsonObject asset = a.getAsJsonObject();
                String fileName = Http.optString(asset, "name", null);
                if (fileName == null || !JAR.matcher(fileName).matches()) continue;

                String downloadUrl = Http.optString(asset, "browser_download_url", null);
                if (downloadUrl == null) continue;

                long size = asset.has("size") ? asset.get("size").getAsLong() : -1L;

                // First matching release with a .jar asset wins (releases come newest-first).
                return new UpdateVersion(normalizeTag(tag), fileName, downloadUrl, size, name());
            }
        }
        return null;
    }

    private static String normalizeTag(String tag) {
        return tag.toLowerCase(Locale.ROOT).startsWith("v") ? tag.substring(1) : tag;
    }
}
