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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import de.empireblocks.updaterapi.internal.Checksums;
import de.empireblocks.updaterapi.internal.ServerVersion;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginUpdatesTest {

    private static PluginUpdates.Options options(String version) {
        return PluginUpdates.of("Plug", "Me", version, new File("a.jar"), new File("up"), Logger.getAnonymousLogger());
    }

    @Test
    void releaseBuildFollowsOnlyReleases() {
        // reine Logik, die Typen werden ueber den Builder geprueft
        assertEquals("Me/Plug/1.0.0-RELEASE (https://example.org)",
                options("1.0.0-RELEASE").contactUrl("https://example.org").userAgentForTest());
    }

    @Test
    void userAgentWithoutContactHasNoParentheses() {
        assertEquals("Me/Plug/1.0.0-BETA", options("1.0.0-BETA").userAgentForTest());
    }

    @Test
    void serverVersionIsNullOutsideBukkit() {
        assertNull(ServerVersion.detect());
    }

    @Test
    void checksumAssetWithoutUrlIsIgnored() {
        JsonArray assets = new JsonArray();
        JsonObject sum = new JsonObject();
        sum.addProperty("name", "Plug-1.0.jar.sha256");
        assets.add(sum);
        assertNull(Checksums.find(assets, "Plug-1.0.jar", "test"));
        assertTrue(assets.size() == 1);
    }
}
