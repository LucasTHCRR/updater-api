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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Entry point of the library. Bundles several {@link UpdateProvider}s
 * (Modrinth, Hangar, CurseForge, GitHub, Codeberg, Maven, ...) behind a single
 * {@link #checkForUpdates()} call, so a plugin does not have to build the
 * "which platform, which type, which version is newer" logic itself.
 *
 * Typical use, at server start in {@code onEnable()}:
 * <pre>{@code
 * UpdaterAPI updater = UpdaterAPI.builder("2.7.0", "MyPlugin/2.7.0 (contact@example.com)")
 *         .addProvider(new ModrinthProvider("abcd1234", userAgent))
 *         .addProvider(new HangarProvider("MyAuthor", "MyPlugin", userAgent))
 *         .addProvider(new CurseForgeProvider(123456, curseForgeApiKeyOrNull, userAgent))
 *         .addProvider(new CodebergProvider("myuser", "myrepo", userAgent))
 *         .minecraftVersion("1.21.4")
 *         .build();
 *
 * // run asynchronously - this blocks on network!
 * scheduler.runAsync(() -> {
 *     UpdateCheckResult result = updater.checkForUpdates();
 *     if (result.updateAvailable()) {
 *         // e.g. hand it to AutoUpdater for downloading:
 *         new AutoUpdater(updater, userAgent).stage(result.best(), ownJarFile, updateFolder);
 *     }
 * });
 * }</pre>
 *
 * Every network access blocks - {@link #checkForUpdates()} must therefore
 * always be called asynchronously, never on the server main thread.
 */
public final class UpdaterAPI {

    private final List<UpdateProvider> providers;
    private final String currentVersion;
    private final String minecraftVersion;
    private final Set<String> acceptedTypes;
    private final Logger logger;

    private volatile UpdateCheckResult lastResult;

    private UpdaterAPI(Builder b) {
        this.providers = List.copyOf(b.providers);
        this.currentVersion = b.currentVersion;
        this.minecraftVersion = b.minecraftVersion;
        this.acceptedTypes = Set.copyOf(b.acceptedTypes);
        this.logger = b.logger;
    }

    public static Builder builder(String currentVersion, String userAgent) {
        return new Builder(currentVersion, userAgent);
    }

    /**
     * Queries every enabled provider (those answering {@link UpdateProvider#isEnabled()}
     * with true) and picks the highest version across all results.
     *
     * A single provider that throws or returns nothing is logged and skipped -
     * it does not fail the overall check as long as at least one other provider
     * answers.
     *
     * Blocking - to be run asynchronously by the caller.
     */
    public UpdateCheckResult checkForUpdates() {
        UpdateVersion best = null;

        for (UpdateProvider provider : providers) {
            if (!provider.isEnabled()) continue;

            try {
                UpdateVersion candidate = provider.fetchLatest(minecraftVersion, acceptedTypes);
                if (candidate == null) continue;

                // A version with a file wins a tie against one that is only announced
                int order = best == null ? 1 : Versions.compare(candidate.versionNumber(), best.versionNumber());
                if (order > 0 || (order == 0 && !best.isDownloadable() && candidate.isDownloadable())) {
                    best = candidate;
                }
            } catch (Exception e) {
                logger.log(Level.WARNING, "Update check via " + provider.name() + " failed: " + e);
            }
        }

        boolean newer = best != null && Versions.isNewer(best.versionNumber(), currentVersion);
        UpdateCheckResult result = new UpdateCheckResult(best, currentVersion, newer);
        this.lastResult = result;
        return result;
    }

    /** Non-blocking variant; invokes {@code callback} once finished. */
    public void checkForUpdatesAsync(java.util.concurrent.Executor asyncExecutor, Consumer<UpdateCheckResult> callback) {
        asyncExecutor.execute(() -> callback.accept(checkForUpdates()));
    }

    /** Result of the last check, or {@code null} if none has run yet. */
    public UpdateCheckResult lastResult() {
        return lastResult;
    }

    public String currentVersion() {
        return currentVersion;
    }

    Logger logger() {
        return logger;
    }

    /** Result of a {@link #checkForUpdates()} call. */
    public record UpdateCheckResult(UpdateVersion best, String currentVersion, boolean updateAvailable) {
        public boolean found() {
            return best != null;
        }
    }

    public static final class Builder {
        private final List<UpdateProvider> providers = new ArrayList<>();
        private final String currentVersion;
        private final String userAgent;
        private String minecraftVersion = null;
        private Set<String> acceptedTypes = Set.of("release");
        private Logger logger = Logger.getLogger("UpdaterAPI");

        private Builder(String currentVersion, String userAgent) {
            this.currentVersion = currentVersion;
            this.userAgent = userAgent;
        }

        public Builder addProvider(UpdateProvider provider) {
            providers.add(provider);
            return this;
        }

        /** Server Minecraft version used for filtering, e.g. "1.21.4". Null = no filtering. */
        public Builder minecraftVersion(String minecraftVersion) {
            this.minecraftVersion = minecraftVersion;
            return this;
        }

        /** Takes the Minecraft version from the running Bukkit server, works on Paper and Spigot. */
        public Builder detectMinecraftVersion() {
            this.minecraftVersion = de.empireblocks.updaterapi.internal.ServerVersion.detect();
            return this;
        }

        /** Accepted version types, {"release"} by default. */
        public Builder acceptedTypes(Set<String> acceptedTypes) {
            this.acceptedTypes = acceptedTypes;
            return this;
        }

        public Builder logger(Logger logger) {
            this.logger = logger;
            return this;
        }

        /**
         * The user agent passed to {@link #builder(String, String)}. Providers
         * each take their own, so this is exposed mainly to let calling code
         * build them from one place without repeating the string.
         */
        public String userAgent() {
            return userAgent;
        }

        public UpdaterAPI build() {
            if (providers.isEmpty()) {
                throw new IllegalStateException("at least one UpdateProvider must be added");
            }
            return new UpdaterAPI(this);
        }
    }
}
