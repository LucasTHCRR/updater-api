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
 * Queries the Codeberg API for a repository's newest release and takes the
 * first asset whose file name ends in {@code .jar}.
 *
 * Codeberg runs on Gitea, whose API shape is almost identical to GitHub's
 * (same response structure for releases and assets), hence this separate but
 * very similar provider — including a configurable base URL, so the same class
 * also works against other Gitea instances (self-hosted ones, for example).
 *
 * https://codeberg.org/api/swagger#/repository/repoListReleases
 *
 * Provides no hash — like GitHub releases, Gitea releases have no built-in
 * integrity hash of their own.
 */
public final class CodebergProvider implements UpdateProvider {

    private static final Pattern JAR = Pattern.compile(".*\\.jar$", Pattern.CASE_INSENSITIVE);
    private static final String DEFAULT_BASE_URL = "https://codeberg.org";

    private final String baseUrl;
    private final String owner;
    private final String repo;
    private final String userAgent;
    private final boolean includePrereleases;

    /** Uses codeberg.org itself. */
    public CodebergProvider(String owner, String repo, String userAgent) {
        this(DEFAULT_BASE_URL, owner, repo, userAgent, false);
    }

    /**
     * @param baseUrl base URL of the Gitea instance without a trailing slash,
     *                e.g. "https://codeberg.org" or your own instance
     */
    public CodebergProvider(String baseUrl, String owner, String repo, String userAgent, boolean includePrereleases) {
        this.baseUrl = baseUrl;
        this.owner = owner;
        this.repo = repo;
        this.userAgent = userAgent;
        this.includePrereleases = includePrereleases;
    }

    @Override
    public String name() {
        return baseUrl.equals(DEFAULT_BASE_URL) ? "Codeberg" : "Gitea (" + baseUrl + ")";
    }

    @Override
    public UpdateVersion fetchLatest(String minecraftVersion, Set<String> acceptedTypes) throws Exception {
        JsonArray releases = Http.getJson(
                baseUrl + "/api/v1/repos/" + owner + "/" + repo + "/releases?limit=15",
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

                return new UpdateVersion(normalizeTag(tag), fileName, downloadUrl, size, name());
            }
        }
        return null;
    }

    private static String normalizeTag(String tag) {
        return tag.toLowerCase(Locale.ROOT).startsWith("v") ? tag.substring(1) : tag;
    }
}
