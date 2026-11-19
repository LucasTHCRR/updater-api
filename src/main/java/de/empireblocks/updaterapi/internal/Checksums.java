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
package de.empireblocks.updaterapi.internal;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.regex.Pattern;

/**
 * Release assets on GitHub and Codeberg carry no hash of their own. A file named
 * {@code <jar>.sha256} or {@code <jar>.sha512} next to the jar fills that gap: its first
 * token is the hex digest, the usual {@code sha256sum} output works as it is.
 */
public final class Checksums {

    private static final Pattern HEX = Pattern.compile("^[0-9a-fA-F]{64}$|^[0-9a-fA-F]{128}$");

    private Checksums() {}

    /** The digest and its algorithm name, or {@code null} when the release has no usable checksum asset. */
    public static String[] find(JsonArray assets, String jarName, String userAgent) {
        String[][] candidates = {{".sha512", "SHA-512"}, {".sha256", "SHA-256"}};
        for (String[] candidate : candidates) {
            for (JsonElement element : assets) {
                JsonObject asset = element.getAsJsonObject();
                if (!jarName.concat(candidate[0]).equalsIgnoreCase(Http.optString(asset, "name", null))) continue;
                String url = Http.optString(asset, "browser_download_url", null);
                if (url == null) continue;
                try {
                    String[] tokens = Http.getText(url, userAgent).trim().split("\\s+");
                    if (tokens.length > 0 && HEX.matcher(tokens[0]).matches()) {
                        return new String[] {tokens[0].toLowerCase(java.util.Locale.ROOT), candidate[1]};
                    }
                } catch (Exception ignored) {
                    // ohne lesbare Pruefsumme bleibt es bei der Groessenpruefung
                }
            }
        }
        return null;
    }
}
