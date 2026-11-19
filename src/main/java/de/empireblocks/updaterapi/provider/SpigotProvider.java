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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.empireblocks.updaterapi.UpdateProvider;
import de.empireblocks.updaterapi.UpdateVersion;
import de.empireblocks.updaterapi.internal.Http;

import java.util.Set;

/**
 * Reads the latest version of a SpigotMC resource, to tell the user that one exists. It never
 * has a file to offer: SpigotMC does not allow automatic downloads, many resources are external
 * or paid, and there is no checksum. {@link UpdateVersion#isDownloadable()} is false for what it
 * returns, so {@code AutoUpdater} reports {@code NOTIFY_ONLY} instead of downloading.
 *
 * <p>The old {@code api.spigotmc.org/legacy/update.php} is asked first, Spiget second.
 * SpigotMC has no release channels, so the version counts as a release.
 */
public final class SpigotProvider implements UpdateProvider {

    private final String resourceId;
    private final String userAgent;

    public SpigotProvider(String resourceId, String userAgent) {
        this.resourceId = resourceId;
        this.userAgent = userAgent;
    }

    @Override
    public String name() {
        return "SpigotMC";
    }

    @Override
    public boolean isEnabled() {
        return resourceId != null && resourceId.matches("\\d+");
    }

    @Override
    public UpdateVersion fetchLatest(String minecraftVersion, Set<String> acceptedTypes) throws Exception {
        if (!acceptedTypes.contains("release")) return null;

        String version = null;
        try {
            version = parseLegacy(Http.getText("https://api.spigotmc.org/legacy/update.php?resource=" + resourceId, userAgent));
        } catch (Exception ignored) {
            // Spiget below
        }
        if (version == null) {
            JsonElement json = Http.getJson("https://api.spiget.org/v2/resources/" + resourceId + "/versions/latest", userAgent, null);
            version = parseSpiget(json);
        }
        if (version == null) return null;
        return new UpdateVersion(version, null, "https://www.spigotmc.org/resources/" + resourceId + "/", -1L, name());
    }

    /** The legacy endpoint answers with the bare version name, or with an error sentence. */
    static String parseLegacy(String body) {
        if (body == null) return null;
        String text = body.trim();
        if (text.isEmpty() || text.length() > 40 || text.contains(" ") || text.contains("<")) return null;
        return clean(text);
    }

    static String parseSpiget(JsonElement json) {
        if (json == null || !json.isJsonObject()) return null;
        JsonObject object = json.getAsJsonObject();
        String name = Http.optString(object, "name", null);
        return name == null || name.isBlank() ? null : clean(name.trim());
    }

    private static String clean(String version) {
        return version.toLowerCase().startsWith("v") && version.length() > 1 && Character.isDigit(version.charAt(1))
                ? version.substring(1) : version;
    }
}
