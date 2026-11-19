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

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Minimal HTTP GET helper for JSON APIs. Internal - providers use it,
 * consumers of the API never see it.
 */
public final class Http {

    private Http() {}

    /** GET on {@code url}, returns the parsed JSON body. Throws on HTTP != 200. */
    public static JsonElement getJson(String url, String userAgent, Map<String, String> headers) throws Exception {
        HttpURLConnection conn = open(url, userAgent, headers);
        try {
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException(url + " responded with HTTP " + code);
            }
            String body = readBody(conn);
            return JsonParser.parseString(body);
        } finally {
            conn.disconnect();
        }
    }

    /** GET on {@code url}, returns the body as text. Throws on HTTP != 200. */
    public static String getText(String url, String userAgent) throws Exception {
        HttpURLConnection conn = open(url, userAgent, null);
        try {
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException(url + " responded with HTTP " + code);
            }
            return readBody(conn);
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection open(String url, String userAgent, Map<String, String> headers) throws Exception {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalStateException("only https is allowed, got: " + uri.getScheme());
        }
        HttpURLConnection conn = (HttpURLConnection) uri.toURL().openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", userAgent);
        conn.setRequestProperty("Accept", "application/json");
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
        }
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(10000);
        conn.setInstanceFollowRedirects(true);
        return conn;
    }

    private static String readBody(HttpURLConnection conn) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    public static String optString(com.google.gson.JsonObject o, String key, String fallback) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? fallback : e.getAsString();
    }
}
