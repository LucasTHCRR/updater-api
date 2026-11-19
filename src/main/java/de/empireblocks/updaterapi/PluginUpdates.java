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

import de.empireblocks.updaterapi.provider.CodebergProvider;
import de.empireblocks.updaterapi.provider.HangarProvider;
import de.empireblocks.updaterapi.provider.ModrinthProvider;
import de.empireblocks.updaterapi.provider.SpigotProvider;

import java.io.File;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.logging.Logger;

/**
 * The whole auto-update of a plugin in one call. It builds the user agent without a contact
 * address, takes the Minecraft version from the server, follows only releases when the running
 * build is a release (a beta build follows both), checks, stages and logs the result.
 *
 * <pre>{@code
 * PluginUpdates.autoUpdate(PluginUpdates.of("MyPlugin", "Author", getDescription().getVersion(),
 *                 getFile(), Bukkit.getUpdateFolderFile(), getLogger())
 *         .modrinth("AANobbMI").hangar("Author", "MyPlugin"),
 *         command -> Bukkit.getScheduler().runTaskAsynchronously(this, command));
 * }</pre>
 */
public final class PluginUpdates {

    private PluginUpdates() {}

    public static Options of(String pluginName, String author, String version, File ownJar, File updateFolder,
                             Logger logger) {
        return new Options(pluginName, author, version, ownJar, updateFolder, logger);
    }

    public static final class Options {
        private final String pluginName;
        private final String author;
        private final String version;
        private final File ownJar;
        private final File updateFolder;
        private final Logger logger;
        private String contactUrl;
        private String modrinthId;
        private String[] hangar;
        private String[] codeberg;
        private String spigotId;

        private Options(String pluginName, String author, String version, File ownJar, File updateFolder, Logger logger) {
            this.pluginName = pluginName;
            this.author = author;
            this.version = version;
            this.ownJar = ownJar;
            this.updateFolder = updateFolder;
            this.logger = logger;
        }

        /** SpigotMC resource ID. Only the version is read, a file is never downloaded from there. */
        public Options spigot(String resourceId) {
            this.spigotId = resourceId;
            return this;
        }

        /** A website for the user agent, never a private mail address. */
        public Options contactUrl(String contactUrl) {
            this.contactUrl = contactUrl;
            return this;
        }

        public Options modrinth(String projectId) {
            this.modrinthId = projectId;
            return this;
        }

        public Options hangar(String owner, String slug) {
            this.hangar = new String[] {owner, slug};
            return this;
        }

        public Options codeberg(String owner, String repo) {
            this.codeberg = new String[] {owner, repo};
            return this;
        }

        /** Exposed for tests, the run itself builds it internally. */
        public String userAgentForTest() {
            return userAgent();
        }

        String userAgent() {
            return author + "/" + pluginName + "/" + version + (contactUrl == null ? "" : " (" + contactUrl + ")");
        }

        /** A release build follows releases only, anything else (beta, alpha) follows both. */
        Set<String> acceptedTypes() {
            return version.toUpperCase(Locale.ROOT).endsWith("-RELEASE") ? Set.of("release") : Set.of("release", "beta");
        }
    }

    /** Blocking. {@code autoUpdate} runs it on the executor you pass, never call this on the main thread. */
    public static AutoUpdater.Result checkAndStage(Options options) {
        String agent = options.userAgent();
        UpdaterAPI.Builder builder = UpdaterAPI.builder(options.version, agent)
                .detectMinecraftVersion()
                .acceptedTypes(options.acceptedTypes())
                .logger(options.logger);
        if (options.modrinthId != null) builder.addProvider(new ModrinthProvider(options.modrinthId, agent));
        if (options.hangar != null) builder.addProvider(new HangarProvider(options.hangar[0], options.hangar[1], agent));
        if (options.spigotId != null) builder.addProvider(new SpigotProvider(options.spigotId, agent));
        if (options.codeberg != null) builder.addProvider(new CodebergProvider(options.codeberg[0], options.codeberg[1], agent));

        AutoUpdater updater = new AutoUpdater(builder.build(), agent);
        AutoUpdater.Result result = updater.checkAndStage(options.ownJar, options.updateFolder);
        updater.logResult(result, options.logger, options.pluginName);
        return result;
    }

    public static void autoUpdate(Options options, Executor async) {
        async.execute(() -> {
            try {
                checkAndStage(options);
            } catch (RuntimeException e) {
                options.logger.warning("Auto update failed: " + e.getMessage());
            }
        });
    }
}
