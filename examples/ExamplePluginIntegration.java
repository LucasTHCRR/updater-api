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
package example;

import de.empireblocks.updaterapi.AutoUpdater;
import de.empireblocks.updaterapi.UpdaterAPI;
import de.empireblocks.updaterapi.provider.CodebergProvider;
import de.empireblocks.updaterapi.provider.CurseForgeProvider;
import de.empireblocks.updaterapi.provider.HangarProvider;
import de.empireblocks.updaterapi.provider.ModrinthProvider;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Set;

/**
 * NOT part of the library — a reference only, showing how to wire it into a
 * JavaPlugin. This file lives outside src/main so the library itself stays
 * free of any Bukkit dependency; copy what you need into your own plugin.
 */
public final class ExamplePluginIntegration extends JavaPlugin {

    private UpdaterAPI updater;
    private AutoUpdater autoUpdater;

    @Override
    public void onEnable() {
        String userAgent = "MyAuthor/" + getDescription().getVersion()
                + " (contact@example.com)";

        // CurseForge needs no special case in the calling code — the provider
        // reports isEnabled() == false when no key is set and UpdaterAPI skips it.
        String curseForgeApiKey = getConfig().getString("curseforge-api-key", null);

        updater = UpdaterAPI.builder(getDescription().getVersion(), userAgent)
                // projectId = the fixed Modrinth project ID (e.g. "AANobbMI"), NOT the
                // slug/name — otherwise a name collision could hit the wrong project.
                // Found on the project page under "..." -> "Copy ID".
                .addProvider(new ModrinthProvider("AANobbMI", userAgent))
                .addProvider(new HangarProvider("YourAuthor", "YourPluginSlug", userAgent))
                .addProvider(new CurseForgeProvider(123456L, curseForgeApiKey, userAgent))
                .addProvider(new CodebergProvider("youruser", "yourrepo", userAgent))
                .minecraftVersion(serverMinecraftVersion())
                .acceptedTypes(Set.of("release"))
                .logger(getLogger())
                .build();

        autoUpdater = new AutoUpdater(updater, userAgent);

        // Bukkit's own async scheduler — no extra thread pool to shut down again.
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            AutoUpdater.Result result = autoUpdater.checkAndStage(
                    getFile(), Bukkit.getUpdateFolderFile());
            autoUpdater.logResult(result, getLogger(), getDescription().getName());
        });
    }

    /** Example command handler, e.g. for /myplugin update. */
    public void onUpdateCommand(org.bukkit.command.CommandSender sender) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            UpdaterAPI.UpdateCheckResult check = updater.checkForUpdates();
            if (!check.found()) {
                sender.sendMessage("No version information available.");
                return;
            }
            if (!check.updateAvailable()) {
                sender.sendMessage("Plugin is up to date (" + check.currentVersion() + ").");
                return;
            }
            AutoUpdater.Result result = autoUpdater.stage(check.best(), getFile(), Bukkit.getUpdateFolderFile());
            sender.sendMessage(switch (result.status()) {
                case STAGED -> "Downloaded update " + result.version()
                        + ", it will be installed on the next restart. Source: " + check.best().sourceName();
                case ALREADY_STAGED -> "Update " + result.version() + " is already waiting.";
                case FAILED -> "Update failed: " + result.detail();
                default -> "Plugin is up to date.";
            });
        });
    }

    private static String serverMinecraftVersion() {
        try {
            return (String) Bukkit.class.getMethod("getMinecraftVersion").invoke(null);
        } catch (Throwable ignored) {
            try {
                String bukkit = Bukkit.getBukkitVersion();
                int dash = bukkit.indexOf('-');
                return dash > 0 ? bukkit.substring(0, dash) : bukkit;
            } catch (Throwable t) {
                return null;
            }
        }
    }
}
