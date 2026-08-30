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

import de.empireblocks.updaterapi.UpdateVersion;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Downloads an {@link UpdateVersion} to {@code dest} and verifies it on the
 * way — by hash if the version carries one (the algorithm is read from
 * {@link UpdateVersion#hashAlgorithm()}, so Modrinth's SHA-512, Hangar's
 * SHA-256 and CurseForge's SHA-1 all work), otherwise only against the
 * expected file size.
 *
 * Internal — used by {@link de.empireblocks.updaterapi.AutoUpdater}.
 */
public final class Downloader {

    private static final long MAX_DOWNLOAD_BYTES = 100L * 1024 * 1024;

    private Downloader() {}

    public record Outcome(boolean success, String detail) {}

    public static Outcome download(UpdateVersion version, Path dest, String userAgent) {
        URI uri;
        try {
            uri = URI.create(version.downloadUrl());
        } catch (Exception e) {
            return new Outcome(false, "invalid download URL: " + e);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            return new Outcome(false, "refusing a non-HTTPS download URL: " + uri.getScheme());
        }

        MessageDigest digest = null;
        if (version.hasHash()) {
            try {
                digest = MessageDigest.getInstance(version.hashAlgorithm());
            } catch (Exception e) {
                return new Outcome(false, "unknown hash algorithm " + version.hashAlgorithm() + ": " + e);
            }
        }

        HttpURLConnection conn;
        try {
            conn = (HttpURLConnection) uri.toURL().openConnection();
        } catch (Exception e) {
            return new Outcome(false, String.valueOf(e));
        }

        try {
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", userAgent);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);

            int code = conn.getResponseCode();
            if (code != 200) return new Outcome(false, "download returned HTTP " + code);

            long declared = conn.getContentLengthLong();
            if (declared > MAX_DOWNLOAD_BYTES) {
                return new Outcome(false, "refusing a " + declared + " byte download");
            }

            long total = 0;
            try (InputStream in = conn.getInputStream();
                 OutputStream out = Files.newOutputStream(dest)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_DOWNLOAD_BYTES) {
                        return new Outcome(false, "download exceeded the size limit");
                    }
                    if (digest != null) digest.update(buffer, 0, read);
                    out.write(buffer, 0, read);
                }
            }

            if (version.fileSize() > 0 && total != version.fileSize()) {
                return new Outcome(false, "expected " + version.fileSize() + " bytes but received " + total);
            }

            if (digest != null) {
                String actual = HexFormat.of().formatHex(digest.digest());
                if (!version.hash().equalsIgnoreCase(actual)) {
                    return new Outcome(false, version.hashAlgorithm()
                            + " mismatch - the download was corrupted or tampered with, discarded");
                }
            }

            return new Outcome(true, null);
        } catch (Exception e) {
            return new Outcome(false, String.valueOf(e));
        } finally {
            conn.disconnect();
        }
    }

    public static String hashOf(Path file, String algorithm) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
