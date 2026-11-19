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

import com.google.gson.JsonParser;
import de.empireblocks.updaterapi.AutoUpdater;
import de.empireblocks.updaterapi.UpdateProvider;
import de.empireblocks.updaterapi.UpdateVersion;
import de.empireblocks.updaterapi.UpdaterAPI;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpigotProviderTest {

    private static UpdateProvider fixed(String name, UpdateVersion version) {
        return new UpdateProvider() {
            public String name() { return name; }
            public UpdateVersion fetchLatest(String mc, Set<String> types) { return version; }
        };
    }

    @Test
    void legacyAnswerIsTheVersion() {
        assertEquals("2.3.1", SpigotProvider.parseLegacy("2.3.1\n"));
        assertEquals("2.3.1", SpigotProvider.parseLegacy("v2.3.1"));
    }

    @Test
    void legacyErrorSentenceIsNotAVersion() {
        assertNull(SpigotProvider.parseLegacy("Invalid resource"));
        assertNull(SpigotProvider.parseLegacy(""));
        assertNull(SpigotProvider.parseLegacy("<html>blocked</html>"));
    }

    @Test
    void spigetNameIsTheVersion() {
        assertEquals("1.4.0", SpigotProvider.parseSpiget(JsonParser.parseString("{\"id\":5,\"name\":\"v1.4.0\"}")));
        assertNull(SpigotProvider.parseSpiget(JsonParser.parseString("{\"id\":5}")));
    }

    @Test
    void spigotVersionHasNoFile() {
        UpdateVersion version = new UpdateVersion("1.0", null, "https://www.spigotmc.org/resources/1/", -1L, "SpigotMC");
        assertFalse(version.isDownloadable());
        AutoUpdater.Result result = new AutoUpdater(
                UpdaterAPI.builder("0.9", "t").addProvider(fixed("s", version)).build(), "t")
                .stage(version, new File("a.jar"), new File("up"));
        assertEquals(AutoUpdater.Status.NOTIFY_ONLY, result.status());
    }

    @Test
    void aVersionWithAFileWinsATie() {
        UpdateVersion announced = new UpdateVersion("1.0", null, "https://www.spigotmc.org/resources/1/", -1L, "SpigotMC");
        UpdateVersion real = new UpdateVersion("1.0", "p.jar", "https://x/p.jar", 10L, "Modrinth");
        for (UpdateProvider[] order : new UpdateProvider[][] {
                {fixed("s", announced), fixed("m", real)}, {fixed("m", real), fixed("s", announced)}}) {
            UpdaterAPI.Builder builder = UpdaterAPI.builder("0.9", "t");
            for (UpdateProvider provider : order) builder.addProvider(provider);
            assertTrue(builder.build().checkForUpdates().best().isDownloadable());
        }
    }
}
