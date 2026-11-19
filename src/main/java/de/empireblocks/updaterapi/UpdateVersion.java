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
package de.empireblocks.updaterapi;

/**
 * One concrete, downloadable version of a plugin, independent of the platform
 * it came from (Modrinth, Hangar, CurseForge, GitHub, Codeberg/Gitea, Maven, ...).
 *
 * {@code hash}/{@code hashAlgorithm} are optional (may be {@code null}),
 * because not every platform publishes hashes (Maven does not, by default)
 * and those that do use different algorithms - Modrinth SHA-512, Hangar
 * SHA-256, CurseForge SHA-1. {@link de.empireblocks.updaterapi.internal.Downloader}
 * reads {@code hashAlgorithm} to pick the matching {@link java.security.MessageDigest}.
 * Without a hash, verification falls back to HTTPS plus the expected content length.
 *
 * @param versionNumber e.g. "2.7.1"
 * @param fileName      name the file is served under
 * @param downloadUrl   direct https URL to the file
 * @param hash          hex-encoded hash of the file, or {@code null}
 * @param hashAlgorithm {@link java.security.MessageDigest} algorithm name, e.g. "SHA-512" or "SHA-1"; {@code null} when no hash is available
 * @param fileSize      size in bytes, or {@code -1} when unknown
 * @param sourceName    display name of the source, e.g. "Modrinth", "Codeberg"
 */
public record UpdateVersion(
        String versionNumber,
        String fileName,
        String downloadUrl,
        String hash,
        String hashAlgorithm,
        long fileSize,
        String sourceName
) {
    /** Convenience constructor for providers without a hash (Maven, GitHub, Codeberg). */
    public UpdateVersion(String versionNumber, String fileName, String downloadUrl, long fileSize, String sourceName) {
        this(versionNumber, fileName, downloadUrl, null, null, fileSize, sourceName);
    }

    /** False for versions that are only announced, like the ones from SpigotMC: there is no file to fetch. */
    public boolean isDownloadable() {
        return fileName != null && !fileName.isBlank() && downloadUrl != null && !downloadUrl.isBlank();
    }

    public boolean hasHash() {
        return hash != null && !hash.isBlank() && hashAlgorithm != null && !hashAlgorithm.isBlank();
    }
}
