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

import de.empireblocks.updaterapi.internal.Downloader;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Downloads a newer version found through {@link UpdaterAPI} and stages it for
 * the next server start. Provider-independent - it works the same whether the
 * version came from Modrinth, Hangar, CurseForge, GitHub, Codeberg or Maven.
 *
 * It never touches the running jar. Bukkit has an update folder for exactly
 * this purpose: a file in {@code plugins/update/} named like the installed
 * plugin jar is moved into place on the next start, before anything is loaded.
 * Swapping a jar while its classes are loaded would at best do nothing and at
 * worst break the plugin mid-flight - "download now, apply on restart" is
 * therefore the only safe shape for this.
 *
 * The only file ever written here carries the name of this plugin's own jar,
 * so it cannot replace, damage or stage anything belonging to another plugin,
 * even if the source serves something unexpected.
 */
public final class AutoUpdater {

    public enum Status { DISABLED, UP_TO_DATE, ALREADY_STAGED, STAGED, NOTIFY_ONLY, FAILED }

    /** Outcome of one run, plus a line suitable for a command sender. */
    public record Result(Status status, String version, String detail) {}

    private final UpdaterAPI api;
    private final String userAgent;

    /**
     * Guards against two concurrent downloads.
     *
     * stage() is reachable both from the start-up check and from a manual
     * update command, both asynchronous. Overlapping calls wrote the same
     * .part file from two threads, and the resulting hash mismatch was
     * reported as "corrupted or tampered with" - an admin reading that thinks
     * of an attack, when it is just the plugin racing against itself.
     */
    private final AtomicBoolean running = new AtomicBoolean(false);

    public AutoUpdater(UpdaterAPI api, String userAgent) {
        this.api = api;
        this.userAgent = userAgent;
    }

    /**
     * Downloads {@code version} into the update folder. Blocking - call
     * asynchronously.
     *
     * @param version      the version to stage, typically {@code api.checkForUpdates().best()}
     * @param ownJar       this plugin's own jar file, used only for its file name
     * @param updateFolder the Bukkit update folder, e.g. {@code Bukkit.getUpdateFolderFile()}
     */
    public Result stage(UpdateVersion version, File ownJar, File updateFolder) {
        if (!running.compareAndSet(false, true)) {
            return new Result(Status.FAILED, null, "a download is already in progress");
        }
        try {
            return doStage(version, ownJar, updateFolder);
        } finally {
            running.set(false);
        }
    }

    /** Convenience: runs {@link UpdaterAPI#checkForUpdates()} first, then stages. */
    public Result checkAndStage(File ownJar, File updateFolder) {
        UpdaterAPI.UpdateCheckResult check = api.checkForUpdates();
        if (!check.found()) {
            return new Result(Status.FAILED, null, "no version information available");
        }
        if (!check.updateAvailable()) {
            return new Result(Status.UP_TO_DATE, check.currentVersion(), null);
        }
        return stage(check.best(), ownJar, updateFolder);
    }

    private Result doStage(UpdateVersion version, File ownJar, File updateFolder) {
        if (version == null) {
            return new Result(Status.FAILED, null, "no version information available (run the check first)");
        }
        if (!version.isDownloadable()) {
            // SpigotMC only tells the version, the file has to be fetched by hand
            return new Result(Status.NOTIFY_ONLY, version.versionNumber(), version.downloadUrl());
        }
        if (ownJar == null || !ownJar.isFile()) {
            return new Result(Status.FAILED, version.versionNumber(),
                    "could not locate this plugin's own jar file");
        }

        try {
            Path updateDir = updateFolder.toPath().toAbsolutePath().normalize();
            Path jarDir = ownJar.getAbsoluteFile().toPath().normalize().getParent();

            // An empty settings.update-folder in bukkit.yml resolves to the plugins
            // folder itself. Staging under our own file name would then land ON the
            // running jar instead of next to it - exactly what the update folder is
            // there to prevent. Refuse instead.
            if (jarDir != null && updateDir.equals(jarDir)) {
                return new Result(Status.FAILED, version.versionNumber(),
                        "the update folder resolves to the plugins folder itself - check "
                        + "settings.update-folder in bukkit.yml; refusing to overwrite the running jar");
            }

            Files.createDirectories(updateDir);

            // Must match the installed jar's name - that is how Bukkit pairs the two.
            Path staged = updateDir.resolve(ownJar.getName());

            if (Files.exists(staged) && version.hasHash()
                    && version.hash().equalsIgnoreCase(Downloader.hashOf(staged, version.hashAlgorithm()))) {
                return new Result(Status.ALREADY_STAGED, version.versionNumber(), staged.toAbsolutePath().toString());
            }

            Path part = updateDir.resolve(ownJar.getName() + ".part");
            Files.deleteIfExists(part);

            // Only the hash-mismatch branch used to clean up. A dropped connection or
            // an oversized file left the partial download sitting in the update folder,
            // where only the next attempt would have removed it - and if auto-update was
            // switched off in the meantime, it simply stayed. Bukkit ignores it (only an
            // exact name match gets staged), but leaving junk in a folder that installs
            // things at start-up is not something to shrug at.
            try {
                Downloader.Outcome outcome = Downloader.download(version, part, userAgent);
                if (!outcome.success()) {
                    return new Result(Status.FAILED, version.versionNumber(), outcome.detail());
                }
                Files.move(part, staged, StandardCopyOption.REPLACE_EXISTING);
                return new Result(Status.STAGED, version.versionNumber(), staged.toAbsolutePath().toString());
            } finally {
                Files.deleteIfExists(part); // no-op once the move above succeeded
            }

        } catch (Exception e) {
            return new Result(Status.FAILED, version.versionNumber(), String.valueOf(e));
        }
    }

    /** Logs the outcome of an automatic (not command-triggered) run. */
    public void logResult(Result result, java.util.logging.Logger logger, String pluginDisplayName) {
        switch (result.status()) {
            case STAGED -> {
                logger.warning("=====================================");
                logger.warning("Downloaded " + pluginDisplayName + " " + result.version() + ".");
                logger.warning("It will be installed on the next server restart.");
                logger.warning("=====================================");
            }
            case ALREADY_STAGED -> logger.info(pluginDisplayName + " " + result.version()
                    + " is already waiting in the update folder - restart to apply it.");
            case NOTIFY_ONLY -> logger.info(pluginDisplayName + " " + result.version()
                    + " is available, it cannot be downloaded automatically: " + result.detail());
            case FAILED -> logger.log(Level.WARNING, "Auto-update failed: " + result.detail());
            default -> { /* UP_TO_DATE and DISABLED are not worth a line */ }
        }
    }
}
