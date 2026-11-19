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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The guard around downloading a jar and putting it where the server will install it.
 *
 * stage() is reachable both from a startup check and from a manual update command, both
 * asynchronous. Overlapping calls would write the same .part file from two threads, and the
 * hash mismatch that follows would be reported as "corrupted or tampered with" - which reads
 * as an attack rather than as the plugin racing itself.
 */
class AutoUpdaterGuardTest {

    private AutoUpdater updater() {
        // Neither field is dereferenced on the paths under test.
        return new AutoUpdater(null, null);
    }

    private AtomicBoolean runningFlag(AutoUpdater u) throws Exception {
        Field f = AutoUpdater.class.getDeclaredField("running");
        f.setAccessible(true);
        return (AtomicBoolean) f.get(u);
    }

    @Test
    @DisplayName("a second stage() while one is running is refused, not raced")
    void concurrentStageIsRefused() throws Exception {
        AutoUpdater updater = updater();
        runningFlag(updater).set(true); // a download is already under way

        AutoUpdater.Result second = updater.stage(null, new java.io.File("whatever.jar"),
                new java.io.File("update"));

        assertEquals(AutoUpdater.Status.FAILED, second.status());
        assertTrue(second.detail().contains("already in progress"), second.detail());
        assertNotEquals("SHA-512 mismatch", second.detail(),
                "the collision must not be reported as tampering");
    }

    @Test
    @DisplayName("a run that fails releases the guard too, not only a successful one")
    void guardIsReleasedAfterAFailure(@TempDir Path dir) throws Exception {
        AutoUpdater updater = updater();
        assertTrue(!runningFlag(updater).get(), "idle to begin with");

        Path ownJar = dir.resolve("plugin.jar");
        Files.writeString(ownJar, "not a real jar");
        // A regular file where the update folder should be: Files.createDirectories()
        // inside doStage() then throws, deep in the guarded try block - the path worth
        // pinning down. If the guard were released on the normal path only, one such
        // failure would block every download for the rest of the server's uptime, with
        // nothing to say why.
        Path bogusUpdateFolder = dir.resolve("update-is-a-file");
        Files.writeString(bogusUpdateFolder, "");

        AutoUpdater.Result result = updater.stage(
                new UpdateVersion("9.9.9", "plugin.jar", "https://example.invalid/plugin.jar",
                        null, null, -1, "test"),
                ownJar.toFile(), bogusUpdateFolder.toFile());

        assertEquals(AutoUpdater.Status.FAILED, result.status());
        assertTrue(!runningFlag(updater).get(),
                "a failure deep inside stage() must still release the guard, or nothing "
                        + "downloads again this session");
    }
}
