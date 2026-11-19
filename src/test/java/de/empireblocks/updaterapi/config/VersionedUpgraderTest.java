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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionedUpgraderTest {

    private static final String V1 = """
            # Header of the file.
            economy:
              backend: vault

            jobs:
              hunter:
                display-name: "Hunter"
                titles:
                  "10": { short: "Slayer", name: "Monster Slayer" }
                actions:
                  kill:
                    ZOMBIE: { money: 3.0, xp: 6 }
                    WITHER: { money: 200.0, xp: 400 }
              cook:
                display-name: "Cook"
                actions:
                  smelt:
                    ANY: { money: 1.0, xp: 2 }
            """;

    private static final String V2 = """
            # Header of the file.
            version: 2
            economy:
              backend: vault

            jobs:
              hunter:
                display-name: "Hunter"
                titles:
                  "10": { short: "Slayer", name: "Monster Slayer" }
                  "25": { short: "Hunter", name: "Seasoned Hunter" }
                actions:
                  kill:
                    ZOMBIE: { money: 3.0, xp: 6 }
                    WITHER: { money: 200.0, xp: 400 }
                    COW: { money: 1.0, xp: 2 }
                    PIG: { money: 1.0, xp: 2 }
              cook:
                display-name: "Cook"
                actions:
                  smelt:
                    ANY: { money: 1.0, xp: 2 }

            # Points the player at the nearest structure.
            structure-ping:
              radius: 1500
              cooldown-minutes: 30
            """;

    private static final String V3 = V2.replace("version: 2", "version: 3") + """

            # Third release.
            contests:
              enabled: true
            """;

    private Path write(Path dir, String content) throws Exception {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private String read(Path file) throws Exception {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    @Test
    void addsOnlyWhatTheNewVersionBrought(@TempDir Path dir) throws Exception {
        Path file = write(dir, V1);

        VersionedUpgrader.Result result = VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));

        assertNull(result.failure());
        assertEquals(1, result.fromVersion());
        assertEquals(2, result.toVersion());
        String out = read(file);
        assertTrue(out.contains("        WITHER: { money: 200.0, xp: 400 }\n        COW: { money: 1.0, xp: 2 }\n        PIG: { money: 1.0, xp: 2 }\n"), out);
        assertTrue(out.contains("      \"25\": { short: \"Hunter\", name: \"Seasoned Hunter\" }"), out);
        assertTrue(out.contains("# Points the player at the nearest structure.\nstructure-ping:\n  radius: 1500"), out);
        assertTrue(out.startsWith("version: 2\n"), out);
        assertTrue(result.added().contains("jobs.hunter.actions.kill.COW"));
        assertTrue(Files.exists(dir.resolve("config.yml.bak")));
    }

    @Test
    void doesNotBringBackWhatTheAdminDeleted(@TempDir Path dir) throws Exception {
        String user = V1.replaceAll("(?s)  cook:.*", "");
        Path file = write(dir, user);

        VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));

        String out = read(file);
        assertFalse(out.contains("cook"), out);
        assertTrue(out.contains("COW"), out);
    }

    @Test
    void skipsAdditionsWhoseParentIsGone(@TempDir Path dir) throws Exception {
        String user = V1.replaceAll("(?s)  hunter:.*?(  cook:)", "$1");
        Path file = write(dir, user);

        VersionedUpgrader.Result result = VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));

        String out = read(file);
        assertFalse(out.contains("COW"), out);
        assertFalse(out.contains("hunter"), out);
        assertTrue(out.contains("structure-ping"), out);
        assertFalse(result.added().contains("jobs.hunter.actions.kill.COW"));
    }

    @Test
    void runsOnlyOncePerVersion(@TempDir Path dir) throws Exception {
        Path file = write(dir, V1);
        VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));

        // der Admin wirft die Kuh danach wieder raus
        Files.writeString(file, read(file).replace("        COW: { money: 1.0, xp: 2 }\n", ""));
        String before = read(file);
        VersionedUpgrader.Result again = VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));

        assertFalse(again.changedAnything());
        assertEquals(before, read(file));
    }

    @Test
    void walksEveryStepInOrder(@TempDir Path dir) throws Exception {
        Path file = write(dir, V1);

        VersionedUpgrader.Result result = VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2, 3, V3));

        String out = read(file);
        assertEquals(3, result.toVersion());
        assertTrue(out.contains("COW"), out);
        assertTrue(out.contains("contests:\n  enabled: true"), out);
        assertTrue(out.startsWith("version: 3\n"), out);
    }

    @Test
    void startsFromTheMarkerTheFileCarries(@TempDir Path dir) throws Exception {
        String user = "version: 2\n" + V1;
        Path file = write(dir, user);

        VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2, 3, V3));

        String out = read(file);
        assertFalse(out.contains("COW"), out);
        assertTrue(out.contains("contests:"), out);
    }

    @Test
    void leavesNewerFilesAlone(@TempDir Path dir) throws Exception {
        String user = "version: 5\n" + V1;
        Path file = write(dir, user);

        VersionedUpgrader.Result result = VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));

        assertFalse(result.changedAnything());
        assertEquals(user, read(file));
        assertFalse(Files.exists(dir.resolve("config.yml.bak")));
    }

    @Test
    void keepsTheUsersIndentationAndComments(@TempDir Path dir) throws Exception {
        String user = """
                # my own header
                economy:
                    backend: vault   # mine
                jobs:
                    hunter:
                        display-name: "Jäger"
                        actions:
                            kill:
                                # zombies pay well here
                                ZOMBIE: { money: 9.0, xp: 6 }
                                WITHER: { money: 200.0, xp: 400 }
                """;
        Path file = write(dir, user);

        VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));

        String out = read(file);
        assertTrue(out.contains("                WITHER: { money: 200.0, xp: 400 }\n                COW: { money: 1.0, xp: 2 }\n"), out);
        assertTrue(out.contains("# zombies pay well here"), out);
        assertTrue(out.contains("display-name: \"Jäger\""), out);
        assertTrue(out.contains("backend: vault   # mine"), out);
    }

    @Test
    void doesNotHangChildrenOffAnInlineValue(@TempDir Path dir) throws Exception {
        String user = V1.replaceAll("(?s)(      kill:)\n.*?(  cook:)", "$1 {}\n$2");
        Path file = write(dir, user);

        VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));

        String out = read(file);
        assertTrue(out.contains("      kill: {}\n"), out);
        assertFalse(out.contains("COW"), out);
    }

    @Test
    void refreshesOnlyUntouchedValues(@TempDir Path dir) throws Exception {
        String oldMessages = """
                gui:
                  back: "&7Zurueck"
                  close: "&cSchliessen"
                  list:
                    - "a"
                    - "b"
                """;
        String newMessages = """
                gui:
                  back: "&7Zurück"
                  close: "&cSchließen"
                  list:
                    - "a"
                    - "c"
                """;
        String user = oldMessages.replace("&cSchliessen", "&4Zu");
        Path file = write(dir, user);

        VersionedUpgrader.Result result = VersionedUpgrader.upgrade(file, Map.of(1, oldMessages, 2, newMessages), true);

        String out = read(file);
        assertTrue(out.contains("back: \"&7Zurück\""), out);
        assertTrue(out.contains("close: \"&4Zu\""), out);
        assertTrue(out.contains("    - \"c\""), out);
        assertTrue(result.refreshed().contains("gui.back"));
        assertFalse(result.refreshed().contains("gui.close"));
    }

    @Test
    void withoutRefreshValuesStayAsTheyAre(@TempDir Path dir) throws Exception {
        String oldText = "gui:\n  back: \"&7Zurueck\"\n";
        String newText = "gui:\n  back: \"&7Zurück\"\n";
        Path file = write(dir, oldText);

        VersionedUpgrader.upgrade(file, Map.of(1, oldText, 2, newText));

        assertTrue(read(file).contains("Zurueck"));
    }

    @Test
    void keepsWindowsLineEndings(@TempDir Path dir) throws Exception {
        Path file = write(dir, V1.replace("\n", "\r\n"));

        VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));

        String out = read(file);
        assertTrue(out.contains("COW: { money: 1.0, xp: 2 }\r\n"), out);
        assertFalse(out.replace("\r\n", "").contains("\n"), out);
    }

    @Test
    void treatsListsAsValues(@TempDir Path dir) throws Exception {
        String oldText = "targets:\n  - name: a\n    level: 1\n";
        String newText = "targets:\n  - name: a\n    level: 1\n  - name: b\n    level: 2\nextra: true\n";
        Path file = write(dir, oldText);

        VersionedUpgrader.Result result = VersionedUpgrader.upgrade(file, Map.of(1, oldText, 2, newText));

        String out = read(file);
        assertFalse(out.contains("name: b"), out);
        assertTrue(out.contains("extra: true"), out);
        assertEquals(java.util.List.of("extra"), result.added());
    }

    @Test
    void readsQuotedAndDottedKeys() {
        var nodes = VersionedUpgrader.parse(java.util.List.of(
                "titles:",
                "  \"10\": { short: \"a\" }",
                "  'it''s': x",
                "permissions:",
                "  jobs.multiplier.vip: 1.25",
                "url: https://example.org"), 0, 6);

        assertTrue(nodes.get("titles").children.containsKey("10"));
        assertTrue(nodes.get("titles").children.containsKey("it''s"));
        assertTrue(nodes.get("permissions").children.containsKey("jobs.multiplier.vip"));
        assertEquals("https://example.org", nodes.get("url").inline);
    }

    @Test
    void flatListDoesNotHideTheKeysBehindIt(@TempDir Path dir) throws Exception {
        // Bukkit schreibt Listen mit dem Strich auf der Hoehe des Schluessels
        String old = "version: 1\nprefixes:\n  - a\nfeature: true\n";
        String shipped = "version: 2\nprefixes:\n  - a\nfeature: true\nnewkey: false\n";
        String user = "version: 1\nprefixes:\n- a\n- b\nfeature: true\nnewkey: true\n";
        Path file = write(dir, user);

        VersionedUpgrader.Result result = VersionedUpgrader.upgrade(file, Map.of(1, old, 2, shipped));

        assertTrue(result.added().isEmpty(), result.added().toString());
        assertEquals(1, read(file).split("newkey", -1).length - 1, read(file));
    }

    @Test
    void everyStartVersionKeepsItsOwnBackup(@TempDir Path dir) throws Exception {
        Path file = write(dir, V1);
        VersionedUpgrader.upgrade(file, Map.of(1, V1, 2, V2));
        assertTrue(Files.exists(dir.resolve("config.yml.bak-1")));
        assertTrue(Files.exists(dir.resolve("config.yml.bak")));
    }

    @Test
    void oldMarkerKeyIsRenamed(@TempDir Path dir) throws Exception {
        Path file = write(dir, V1.replace("version: 1", "config-version: 1"));
        VersionedUpgrader.Result result = VersionedUpgrader.upgradeFromResources(file,
                name -> new java.io.ByteArrayInputStream((name.equals("v1") ? V1 : V2).getBytes(StandardCharsets.UTF_8)),
                Map.of(1, "v1", 2, "v2"), "config-version");
        assertNull(result.failure());
        assertEquals(1, result.fromVersion());
        assertTrue(read(file).startsWith("version: 2"), read(file));
    }
}
