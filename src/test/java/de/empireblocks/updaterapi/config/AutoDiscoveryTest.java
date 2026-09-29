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
package de.empireblocks.updaterapi.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sections are found in the shipped file, not in a list kept beside it.
 *
 * The plugin this was taken from kept the candidates in a hand-maintained constant, and a
 * section missing from it never reached an existing install while the version marker was
 * raised anyway - after which the upgrade had nothing left to say about it. Taking the
 * candidates from the shipped file removes the step someone can forget.
 */
class AutoDiscoveryTest {

    private Path write(Path dir, String name, String content) throws Exception {
        Path f = dir.resolve(name);
        Files.writeString(f, content, StandardCharsets.UTF_8);
        return f;
    }

    @Test
    @DisplayName("a section nobody registered anywhere still arrives")
    void brandNewSectionIsFound(@TempDir Path dir) throws Exception {
        Path user = write(dir, "config.yml", "version: 1\n\nalpha:\n  a: 1\n");
        String shipped = "version: 2\n\nalpha:\n  a: 1\n\n# what this does\nbrand-new:\n  b: 2\n";

        ConfigUpgrader.Result r = ConfigUpgrader.upgrade(user, shipped, 2);

        assertTrue(r.added().contains("brand-new"), "found from the shipped file itself");
        String after = Files.readString(user);
        assertTrue(after.contains("brand-new:"), "the section is in the file now");
        assertTrue(after.contains("# what this does"), "and keeps the comment that explains it");
        assertTrue(after.startsWith("version: 2"), "version marker raised");
    }

    @Test
    @DisplayName("a top-level option, not just a section, is added too")
    void scalarKeyIsAdded(@TempDir Path dir) throws Exception {
        Path user = write(dir, "config.yml", "version: 1\nalpha:\n  a: 1\n");

        ConfigUpgrader.Result r = ConfigUpgrader.upgrade(
                user, "version: 2\nalpha:\n  a: 1\nnew-switch: false\n", 2);

        assertTrue(r.added().contains("new-switch"),
                "a missing single option runs on its code default just like a missing section");
    }

    @Test
    @DisplayName("a key the release dropped can be skipped, or it comes back every start")
    void skippedKeyIsNotReAdded(@TempDir Path dir) throws Exception {
        Path user = write(dir, "config.yml", "version: 2\nalpha:\n  a: 1\n");
        String shipped = "version: 2\nalpha:\n  a: 1\nretired:\n  old: true\n";

        ConfigUpgrader.Result r = ConfigUpgrader.upgrade(user, shipped, 2, Set.of("retired"));

        assertFalse(r.changedAnything(), "nothing to do once the dropped key is excluded");
        assertFalse(Files.readString(user).contains("retired"), "and it stays out of the file");
    }

    @Test
    @DisplayName("the stream overload closes what it was given and handles null")
    void streamOverload(@TempDir Path dir) throws Exception {
        Path user = write(dir, "config.yml", "version: 1\nalpha:\n  a: 1\n");

        ConfigUpgrader.Result r = ConfigUpgrader.upgrade(user,
                new ByteArrayInputStream("version: 2\nalpha:\n  a: 1\nbeta:\n  b: 2\n"
                        .getBytes(StandardCharsets.UTF_8)), 2);

        assertTrue(r.added().contains("beta"));
        assertEquals(ConfigUpgrader.Result.nothing().added(),
                ConfigUpgrader.upgrade(user, (java.io.InputStream) null, 2).added(),
                "no shipped file means nothing to compare against, not a crash");
    }

    @Test
    @DisplayName("an unchanged file is left alone entirely")
    void nothingToDo(@TempDir Path dir) throws Exception {
        String same = "version: 2\nalpha:\n  a: 1\n";
        Path user = write(dir, "config.yml", same);

        assertFalse(ConfigUpgrader.upgrade(user, same, 2).changedAnything());
        assertEquals(same, Files.readString(user), "not even rewritten");
        assertFalse(Files.exists(dir.resolve("config.yml.bak")), "and no backup litter");
    }
}
