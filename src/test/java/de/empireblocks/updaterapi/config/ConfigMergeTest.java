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
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigMergeTest {

    private static final String OLD = """
            # Main settings
            prefix: "[Plugin]"
            debug: false

            messages:
              hello: "Hi"
              bye: "Bye"
            """;

    private static final String NEW = """
            # Main settings
            prefix: "[Plugin]"
            debug: false
            language: en

            messages:
              hello: "Hi"
              bye: "Bye"
              # shown on join
              welcome: "Welcome"

            limits:
              max: 5
            """;

    @TempDir
    Path dir;

    private Path write(String text) throws Exception {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    private static String read(Path file) throws Exception {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    @Test
    void addsNewKeysOnEveryLevelAndKeepsComments() throws Exception {
        Path file = write("""
                # my own comment
                prefix: "[Mine]"
                debug: true
                messages:
                  hello: "Hello there"
                  bye: "Bye"
                """);
        MergeResult result = ConfigMerge.merge(file, OLD, NEW, MergeOptions.defaults());
        assertNull(result.failure());
        assertEquals(List.of("language", "messages.welcome", "limits"), result.added());
        String text = read(file);
        assertTrue(text.contains("# my own comment"));
        assertTrue(text.contains("prefix: \"[Mine]\""));
        assertTrue(text.contains("debug: true"));
        assertTrue(text.contains("# shown on join\n  welcome: \"Welcome\""));
        assertTrue(text.contains("limits:\n  max: 5"));
        assertFalse(text.contains("version:"));
    }

    @Test
    void deletedEntryDoesNotComeBack() throws Exception {
        Path file = write("prefix: \"[Plugin]\"\nmessages:\n  hello: \"Hi\"\n");
        MergeResult result = ConfigMerge.merge(file, OLD, NEW, MergeOptions.defaults());
        assertFalse(read(file).contains("debug"));
        assertFalse(read(file).contains("bye"));
        assertTrue(result.added().contains("messages.welcome"));
    }

    @Test
    void missingParentIsSkippedWithReason() throws Exception {
        Path file = write("prefix: \"[Plugin]\"\ndebug: false\n");
        MergeResult result = ConfigMerge.merge(file, OLD, NEW, MergeOptions.defaults());
        assertTrue(result.skipped().stream().anyMatch(s -> s.path().equals("messages.welcome")
                && s.reason().equals("parent section missing")));
        assertFalse(read(file).contains("welcome"));
    }

    @Test
    void dryRunWritesNothing() throws Exception {
        Path file = write("prefix: x\nmessages:\n  hello: a\n");
        String before = read(file);
        MergeResult result = ConfigMerge.merge(file, OLD, NEW, MergeOptions.preview());
        assertTrue(result.dryRun());
        assertFalse(result.added().isEmpty());
        assertEquals(before, read(file));
        assertNull(result.backup());
        try (var files = Files.list(dir)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void backupGoesToChosenDirectory() throws Exception {
        Path file = write("prefix: x\nmessages:\n  hello: a\n");
        String before = read(file);
        Path backups = dir.resolve("backups").resolve("Plugin");
        MergeResult result = ConfigMerge.merge(file, OLD, NEW, MergeOptions.defaults().withBackupDir(backups));
        assertNotNull(result.backup());
        assertEquals(backups, result.backup().getParent());
        assertEquals(before, read(result.backup()));
        assertFalse(Files.exists(dir.resolve("config.yml.bak")));
    }

    @Test
    void excludedKeysAreSkipped() throws Exception {
        Path file = write("prefix: x\nmessages:\n  hello: a\n");
        MergeResult result = ConfigMerge.merge(file, OLD, NEW,
                MergeOptions.defaults().withExcludeKeys(Set.of("messages", "limits")));
        assertEquals(List.of("language"), result.added());
        assertEquals(2, result.skipped().size());
        assertFalse(read(file).contains("welcome"));
    }

    @Test
    void secondRunAddsNothing() throws Exception {
        Path file = write("prefix: x\nmessages:\n  hello: a\n");
        ConfigMerge.merge(file, OLD, NEW, MergeOptions.defaults());
        String after = read(file);
        MergeResult again = ConfigMerge.merge(file, OLD, NEW, MergeOptions.defaults());
        assertTrue(again.added().isEmpty());
        assertEquals(after, read(file));
    }

    @Test
    void foreignVersionKeyIsLeftAlone() throws Exception {
        String oldDefault = "version: 1\nname: a\n";
        String newDefault = "version: 2\nname: a\nextra: true\n";
        Path file = write("version: 7\nname: mine\n");
        MergeResult result = ConfigMerge.merge(file, oldDefault, newDefault, MergeOptions.defaults());
        assertEquals(List.of("extra"), result.added());
        assertTrue(read(file).startsWith("version: 7\n"));
    }

    @Test
    void keepsWindowsLineEndings() throws Exception {
        Path file = write("prefix: x\r\nmessages:\r\n  hello: a\r\n");
        ConfigMerge.merge(file, OLD, NEW, MergeOptions.defaults());
        String text = read(file);
        assertTrue(text.contains("\r\n"));
        assertFalse(text.replace("\r\n", "").contains("\n"));
        assertTrue(text.contains("language: en"));
    }

    @Test
    void handlesFourSpaceIndentAndLists() throws Exception {
        String oldDefault = "worlds:\n  - world\nmessages:\n  hello: a\n";
        String newDefault = "worlds:\n  - world\nmessages:\n  hello: a\n  bye: b\nblocked:\n  - stone\n  - dirt\n";
        Path file = write("worlds:\n- nether\n- end\nmessages:\n    hello: custom\n");
        MergeResult result = ConfigMerge.merge(file, oldDefault, newDefault, MergeOptions.defaults());
        assertEquals(List.of("messages.bye", "blocked"), result.added());
        String text = read(file);
        assertTrue(text.contains("worlds:\n- nether\n- end\n"));
        assertTrue(text.contains("    hello: custom\n    bye: b"));
        assertTrue(text.contains("blocked:\n  - stone\n  - dirt"));
    }

    @Test
    void multilineValuesStayIntact() throws Exception {
        String oldDefault = "a: 1\n";
        String newDefault = "a: 1\nmotd: |\n  line one\n  line two: x\nb: 2\n";
        Path file = write("text: |\n  keep: this\n  and this\na: 5\n");
        MergeResult result = ConfigMerge.merge(file, oldDefault, newDefault, MergeOptions.defaults());
        assertEquals(List.of("motd", "b"), result.added());
        String text = read(file);
        assertTrue(text.contains("text: |\n  keep: this\n  and this\n"));
        assertTrue(text.contains("motd: |\n  line one\n  line two: x\n"));
    }

    @Test
    void failuresAreResultsNotExceptions() {
        MergeResult missing = ConfigMerge.merge(dir.resolve("nope.yml"), OLD, NEW, MergeOptions.defaults());
        assertTrue(missing.failed());
        MergeResult nullDefault = ConfigMerge.merge(dir.resolve("nope.yml"), null, NEW, null);
        assertTrue(nullDefault.failed());
    }
}
