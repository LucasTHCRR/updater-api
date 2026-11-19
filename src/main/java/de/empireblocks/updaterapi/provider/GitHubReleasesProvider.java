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
import de.empireblocks.updaterapi.internal.Checksums;
import de.empireblocks.updaterapi.internal.Http;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Queries the GitHub REST API for a repository's newest release and takes the
 * first asset whose file name ends in {@code .jar}.
 * https://docs.github.com/en/rest/releases/releases
 *
 * Provides no hash - GitHub releases do not carry one. Anyone needing that has
 * to publish it separately as a release asset (a "checksums.txt", say) and
 * evaluate it themselves; that is deliberately not built in here, so as not to
 * prescribe a format.
 */
public final class GitHubReleasesProvider implements UpdateProvider {

    private static final Pattern JAR = Pattern.compile(".*\\.jar$", Pattern.CASE_INSENSITIVE);

    /**
     * Release assets that are not the plugin itself. A release commonly ships
     * {@code -sources.jar} and {@code -javadoc.jar} next to the plugin jar, and
     * the platform does not order assets in any meaningful way - taking the
     * first {@code .jar} would happily stage a javadoc archive as the plugin.
     */
    private static final Pattern SIDE_ARTIFACT =
            Pattern.compile(".*-(sources|javadoc|tests?)\\.jar$", Pattern.CASE_INSENSITIVE);


    private final String owner;
    private final String repo;
    private final String userAgent;
    private final boolean includePrereleases;
    private final Pattern assetNamePattern;

    public GitHubReleasesProvider(String owner, String repo, String userAgent) {
        this(owner, repo, userAgent, false);
    }

    public GitHubReleasesProvider(String owner, String repo, String userAgent, boolean includePrereleases) {
        this(owner, repo, userAgent, includePrereleases, null);
    }

    /**
     * @param assetNamePattern matched against the full asset file name to pick the
     *                         plugin jar out of a release. Pass {@code null} to use
     *                         the default rule (any {@code .jar} that is not a
     *                         sources/javadoc/tests artifact, shortest name first),
     *                         or something like
     *                         {@code Pattern.compile("MyPlugin-\\d.*\\.jar")} when a
     *                         release carries several plugin jars.
     */
    public GitHubReleasesProvider(String owner, String repo, String userAgent,
                                  boolean includePrereleases, Pattern assetNamePattern) {
        this.owner = owner;
        this.repo = repo;
        this.userAgent = userAgent;
        this.includePrereleases = includePrereleases;
        this.assetNamePattern = assetNamePattern;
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

            JsonObject asset = pickAsset(assets);
            if (asset != null) {
                String fileName = Http.optString(asset, "name", null);
                String downloadUrl = Http.optString(asset, "browser_download_url", null);
                if (downloadUrl == null) continue;

                long size = asset.has("size") ? asset.get("size").getAsLong() : -1L;

                // First matching release with a .jar asset wins (releases come newest-first).
                String[] checksum = Checksums.find(assets, fileName, userAgent);
                if (checksum != null) {
                    return new UpdateVersion(normalizeTag(tag), fileName, downloadUrl, checksum[0], checksum[1], size, name());
                }
                return new UpdateVersion(normalizeTag(tag), fileName, downloadUrl, size, name());
            }
        }
        return null;
    }

    /**
     * Picks the asset holding the plugin. With an explicit
     * {@code assetNamePattern} only assets matching it qualify; otherwise every
     * {@code .jar} that is not a recognised side artifact does, and the
     * shortest name wins - a plugin jar is named {@code Plugin-1.2.3.jar} while
     * anything alongside it carries an extra classifier, so it is never longer.
     */
    private JsonObject pickAsset(JsonArray assets) {
        JsonObject bestAsset = null;
        String bestName = null;

        for (JsonElement a : assets) {
            JsonObject asset = a.getAsJsonObject();
            String fileName = Http.optString(asset, "name", null);
            if (fileName == null || !JAR.matcher(fileName).matches()) continue;

            if (assetNamePattern != null) {
                if (!assetNamePattern.matcher(fileName).matches()) continue;
            } else if (SIDE_ARTIFACT.matcher(fileName).matches()) {
                continue;
            }

            if (bestName == null || fileName.length() < bestName.length()) {
                bestAsset = asset;
                bestName = fileName;
            }
        }
        return bestAsset;
    }

    private static String normalizeTag(String tag) {
        return tag.toLowerCase(Locale.ROOT).startsWith("v") ? tag.substring(1) : tag;
    }
}
