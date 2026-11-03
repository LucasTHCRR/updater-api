package de.empireblocks.updaterapi.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Topping up an old config.yml without destroying it.
 *
 * This writes to a file the server owner tuned by hand, so the tests care as much about what
 * it leaves alone as about what it adds: existing values, their comments, and anything the
 * plugin does not know about all have to survive untouched.
 */
class ConfigUpgraderTest {

    /** Stands in for the bundled file: two known blocks, each with its comments. */
    private static final String SHIPPED = """
            # The file version, checked on load.
            version: 2

            # Whether the plugin does anything at all.
            enabled: true

            # Tells you when a new version exists. Never installs anything.
            update-notify: true

            # Builds terrain ahead of time while nobody is online.
            idle-pregeneration:
              enabled: false
              # How far out to build, in chunks.
              radius: 250

            # Loads chunks ahead of fast-moving players.
            predictive-preloading:
              enabled: false
              lookahead-chunks: 4
            """;

    /** A config from an older build: no pre-generation, no pre-loading, version 1, tuned. */
    private static final String OLD_USER_CONFIG = """
            version: 1

            # I turned this off on purpose, do not touch it.
            enabled: false

            update-notify: false

            # my own note that no version of the plugin ever wrote
            some-setting-the-plugin-forgot: 42
            """;

    private Path write(Path dir, String content) throws Exception {
        Path f = dir.resolve("config.yml");
        Files.writeString(f, content, StandardCharsets.UTF_8);
        return f;
    }

    @Test
    @DisplayName("missing blocks are appended with their comments, and nothing else moves")
    void appendsMissingBlocksAndKeepsTheRest(@TempDir Path dir) throws Exception {
        Path file = write(dir, OLD_USER_CONFIG);

        var result = ConfigUpgrader.upgrade(file, SHIPPED, 2);
        String after = Files.readString(file, StandardCharsets.UTF_8);

        assertEquals(java.util.List.of("idle-pregeneration", "predictive-preloading"), result.added());
        assertTrue(result.versionBumped());

        // What the user had is still exactly what the user has.
        assertTrue(after.contains("enabled: false"), "their value must survive");
        assertTrue(after.contains("# I turned this off on purpose, do not touch it."),
                "and so must their comment");
        assertTrue(after.contains("update-notify: false"), "an option they set stays set");
        assertTrue(after.contains("some-setting-the-plugin-forgot: 42"),
                "a key the plugin knows nothing about must not be dropped");

        // And the new blocks arrived, explanations included.
        assertTrue(after.contains("idle-pregeneration:"), after);
        assertTrue(after.contains("# How far out to build, in chunks."),
                "an appended block keeps the comments that explain it");
        assertTrue(after.contains("predictive-preloading:"), after);
        assertEquals(2, ConfigUpgrader.readVersion(after), "the version marker moved up");
    }

    @Test
    @DisplayName("the previous file is kept as a backup before anything is written")
    void keepsABackup(@TempDir Path dir) throws Exception {
        Path file = write(dir, OLD_USER_CONFIG);
        ConfigUpgrader.upgrade(file, SHIPPED, 2);

        Path backup = dir.resolve("config.yml.bak");
        assertTrue(Files.exists(backup), "a backup must exist");
        assertEquals(OLD_USER_CONFIG, Files.readString(backup, StandardCharsets.UTF_8),
                "and it must be the file as it was before the upgrade");
    }

    @Test
    @DisplayName("a file that is already current is left completely alone")
    void currentFileIsUntouched(@TempDir Path dir) throws Exception {
        Path file = write(dir, SHIPPED);
        byte[] before = Files.readAllBytes(file);

        var result = ConfigUpgrader.upgrade(file, SHIPPED, 2);

        assertFalse(result.changedAnything(), "nothing to do");
        assertArrayEquals(before, Files.readAllBytes(file), "and so nothing was written");
        assertFalse(Files.exists(dir.resolve("config.yml.bak")),
                "no backup either, because there was no write to protect against");
    }

    @Test
    @DisplayName("a complete file with an old marker only gets the marker")
    void onlyTheVersionMoves(@TempDir Path dir) throws Exception {
        Path file = write(dir, SHIPPED.replace("version: 2", "version: 1"));

        var result = ConfigUpgrader.upgrade(file, SHIPPED, 2);

        assertTrue(result.added().isEmpty(), "nothing was missing");
        assertTrue(result.versionBumped());
        assertEquals(2, ConfigUpgrader.readVersion(Files.readString(file, StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("running it twice adds nothing the second time")
    void isIdempotent(@TempDir Path dir) throws Exception {
        Path file = write(dir, OLD_USER_CONFIG);
        ConfigUpgrader.upgrade(file, SHIPPED, 2);
        String afterFirst = Files.readString(file, StandardCharsets.UTF_8);

        var second = ConfigUpgrader.upgrade(file, SHIPPED, 2);

        assertFalse(second.changedAnything(), "the second pass has nothing left to do");
        assertEquals(afterFirst, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("a commented-out key does not count as set")
    void commentedOutKeyIsStillMissing() {
        assertFalse(ConfigUpgrader.declaresKey("# idle-pregeneration:\n  enabled: true", "idle-pregeneration"),
                "a key that is commented out is not configured");
        assertTrue(ConfigUpgrader.declaresKey("idle-pregeneration:\n  enabled: true", "idle-pregeneration"));
        assertFalse(ConfigUpgrader.declaresKey("  idle-pregeneration: true", "idle-pregeneration"),
                "a nested key of the same name is not the top-level block");
    }

    @Test
    @DisplayName("a file with no version marker at all gets one")
    void versionIsIntroducedWhenAbsent() {
        String out = ConfigUpgrader.setVersion("enabled: true\n", 2);
        assertTrue(out.startsWith("version: 2"), out);
        assertTrue(out.contains("enabled: true"), "and the rest is still there");
    }

    @Test
    @DisplayName("blocks are split with the comments that introduce them")
    void blocksCarryTheirComments() {
        var blocks = ConfigUpgrader.topLevelBlocks(SHIPPED);
        assertTrue(blocks.containsKey("idle-pregeneration"), blocks.keySet().toString());

        String block = blocks.get("idle-pregeneration");
        assertTrue(block.startsWith("# Builds terrain ahead of time"), block);
        assertTrue(block.contains("radius: 250"), block);
        assertFalse(block.contains("predictive-preloading"), "and stop before the next key: " + block);
        assertFalse(block.contains("# Loads chunks ahead"),
                "the next key's comments belong to it, not to this block: " + block);
    }

    // -------------------------------------------------------------------------
    // Options added inside a block the file already has
    // -------------------------------------------------------------------------

    /** A shipped file whose existing block grew a new option since the user's copy. */
    private static final String SHIPPED_GREW = """
            version: 2

            # How the target distance is worked out.
            proactive-mode-settings:
              # Chunks the whole server may tick.
              global-ticking-chunk-count-target: 5780
              # Weigh chunks by what is in them.
              use-complexity-weighting: false
              complexity-weights:
                HOPPER: 0.05
                SPAWNER: 0.2
            """;

    /** The same block from an older build: the first option only. */
    private static final String USER_GREW = """
            version: 2

            # How the target distance is worked out.
            proactive-mode-settings:
              # I raised this on purpose.
              global-ticking-chunk-count-target: 9000
            """;

    @Test
    @DisplayName("an option added inside an existing block is merged into that block")
    void newChildOfAnExistingBlockIsAdded(@TempDir Path dir) throws Exception {
        Path user = write(dir, USER_GREW);

        ConfigUpgrader.Result result = ConfigUpgrader.upgrade(user, SHIPPED_GREW, 2);
        String out = Files.readString(user, StandardCharsets.UTF_8);

        assertTrue(result.added().contains("proactive-mode-settings.use-complexity-weighting"),
                "the added option has to be reported by name, or the admin never learns it exists: "
                        + result.added());
        assertTrue(out.contains("use-complexity-weighting: false"), out);
        assertTrue(out.contains("HOPPER: 0.05"),
                "a value map is worth nothing half-added: " + out);

        // The option belongs INSIDE the block. Appending a second
        // "proactive-mode-settings:" at the top level would be a duplicate mapping key,
        // which is an error rather than a merge.
        assertEquals(1, out.lines().filter(l -> l.startsWith("proactive-mode-settings:")).count(),
                "the parent key must not be repeated: " + out);
        assertTrue(out.contains("  use-complexity-weighting: false"),
                "and it must be indented as a child: " + out);

        assertTrue(out.contains("global-ticking-chunk-count-target: 9000"),
                "the value the admin tuned survives untouched: " + out);
        assertTrue(out.contains("# I raised this on purpose."),
                "and so does their comment: " + out);
        assertTrue(out.contains("# Weigh chunks by what is in them."),
                "the shipped comment comes along, or the new option arrives unexplained: " + out);
    }

    @Test
    @DisplayName("merging matches the file's own indentation")
    void mergeFollowsTheUsersIndentation(@TempDir Path dir) throws Exception {
        // Siblings of one mapping must all sit at the same column. Splicing two-space
        // shipped text into a four-space file does not merely look wrong, it stops parsing.
        Path user = write(dir, USER_GREW.replace("  global-ticking", "    global-ticking"));

        ConfigUpgrader.upgrade(user, SHIPPED_GREW, 2);
        String out = Files.readString(user, StandardCharsets.UTF_8);

        assertTrue(out.contains("    use-complexity-weighting: false"),
                "added at the file's own depth: " + out);
        assertFalse(out.contains("\n  use-complexity-weighting"),
                "and not at the shipped depth beside it: " + out);
    }

    @Test
    @DisplayName("a file that already has everything is left alone")
    void completeFileIsNotRewritten(@TempDir Path dir) throws Exception {
        Path user = write(dir, SHIPPED_GREW);
        String before = Files.readString(user, StandardCharsets.UTF_8);

        ConfigUpgrader.Result result = ConfigUpgrader.upgrade(user, SHIPPED_GREW, 2);

        assertFalse(result.changedAnything(), "nothing was missing: " + result.added());
        assertEquals(before, Files.readString(user, StandardCharsets.UTF_8),
                "an upgrade with nothing to do must not touch the file at all");
    }

    @Test
    @DisplayName("upgrading twice changes nothing the second time")
    void upgradeIsIdempotent(@TempDir Path dir) throws Exception {
        Path user = write(dir, USER_GREW);

        ConfigUpgrader.upgrade(user, SHIPPED_GREW, 2);
        String afterFirst = Files.readString(user, StandardCharsets.UTF_8);
        ConfigUpgrader.Result second = ConfigUpgrader.upgrade(user, SHIPPED_GREW, 2);

        assertFalse(second.changedAnything(), "the second pass found work to do: " + second.added());
        assertEquals(afterFirst, Files.readString(user, StandardCharsets.UTF_8),
                "every restart would otherwise grow the file again");
    }

    @Test
    @DisplayName("a comment after the block key is not mistaken for an inline value")
    void trailingCommentOnTheKeyLineStillMerges(@TempDir Path dir) throws Exception {
        // "foo: bar" is a block that owns no children and must be left alone. A trailing
        // comment looks the same to a naive check and is not a value at all - and a file
        // somebody has annotated by hand is exactly the file worth topping up.
        Path user = write(dir, USER_GREW.replace(
                "proactive-mode-settings:", "proactive-mode-settings:  # my note"));

        ConfigUpgrader.Result result = ConfigUpgrader.upgrade(user, SHIPPED_GREW, 2);
        String out = Files.readString(user, StandardCharsets.UTF_8);

        assertTrue(result.added().contains("proactive-mode-settings.use-complexity-weighting"),
                "the block was skipped as if it held a value: " + result.added());
        assertTrue(out.contains("# my note"), "and the note itself survives: " + out);
    }

    @Test
    @DisplayName("a file saved with Windows line endings is merged, not silently skipped")
    void crlfFileIsMerged(@TempDir Path dir) throws Exception {
        // Java treats \r as a line terminator, so ".*$" leaves it unconsumed and matches()
        // fails on every line of a CRLF file. The merge then finds no blocks and does
        // nothing - an outcome indistinguishable from having nothing to do.
        Path user = write(dir, USER_GREW.replace("\n", "\r\n"));

        ConfigUpgrader.Result result = ConfigUpgrader.upgrade(user, SHIPPED_GREW, 2);
        String out = Files.readString(user, StandardCharsets.UTF_8);

        assertTrue(result.added().contains("proactive-mode-settings.use-complexity-weighting"),
                "nothing was merged into the CRLF file: " + result.added());
        assertFalse(out.contains("\n\n"), "and the file keeps its CRLF endings throughout");
        assertTrue(out.contains("use-complexity-weighting"), out);
    }

    private static void assertArrayEquals(byte[] a, byte[] b, String message) {
        org.junit.jupiter.api.Assertions.assertArrayEquals(a, b, message);
    }

    // -------------------------------------------------------------------------
    // "version" is a top-level key like any other now, since candidates come
    // from the shipped file's own keys instead of a hand-picked list.
    // -------------------------------------------------------------------------

    /** A file from before the version marker existed: every other block is current. */
    private static final String NO_VERSION_USER_CONFIG = """
            # I turned this off on purpose, do not touch it.
            enabled: false

            update-notify: false

            idle-pregeneration:
              enabled: false
              radius: 250

            predictive-preloading:
              enabled: false
              lookahead-chunks: 4
            """;

    @Test
    @DisplayName("a file with no version marker does not end up with two")
    void missingVersionIsNotDuplicated(@TempDir Path dir) throws Exception {
        Path file = write(dir, NO_VERSION_USER_CONFIG);

        ConfigUpgrader.upgrade(file, SHIPPED, 2);
        String after = Files.readString(file, StandardCharsets.UTF_8);

        long versionLines = after.lines().filter(l -> l.startsWith("version:")).count();
        assertEquals(1, versionLines, "a duplicate top-level key is invalid YAML: " + after);
    }

    @Test
    @DisplayName("the shipped header comment does not get filed as an explanation for a re-added version")
    void headerAboveTheFirstKeyIsNotAppendedAsIfItExplainedVersion(@TempDir Path dir) throws Exception {
        // SHIPPED's very first key is "version", so topLevelBlocks() cannot tell a header
        // banner above it from a comment that explains it - both simply sit right above
        // the first match.
        String shippedWithHeader = """
                # ===================================
                #   MyPlugin config - do not remove
                # ===================================
                version: 2

                enabled: true
                """;
        Path file = write(dir, "enabled: true\n");

        ConfigUpgrader.upgrade(file, shippedWithHeader, 2);
        String after = Files.readString(file, StandardCharsets.UTF_8);

        assertEquals(1, after.lines().filter(l -> l.startsWith("version:")).count(),
                "duplicate version marker: " + after);
        assertFalse(after.contains("do not remove\n# ==="),
                "the file banner ended up inside the \"ADDED BY AN UPDATE\" section: " + after);
    }

    private static final String NESTED_USER = """
            version: 1
            settings:
              remember-state: true
              darkness-trigger:
                enabled: true
                # my own value
                light-level: 7
              world-blacklist:
                - "lobby"
            """;

    private static final String NESTED_SHIPPED = """
            version: 2
            settings:
              remember-state: true
              darkness-trigger:
                enabled: false
                light-level: 4
                # Stay on until this many levels above light-level.
                hysteresis: 2
                deeper:
                  more:
                    flag: true
              world-blacklist:
                - "example_world"
            """;

    @Test
    @DisplayName("an option added two levels below a top-level key is merged in")
    void deeplyNestedOptionIsAdded(@TempDir Path dir) throws Exception {
        Path user = write(dir, NESTED_USER);

        ConfigUpgrader.Result result = ConfigUpgrader.upgrade(user, NESTED_SHIPPED, 2);
        String out = Files.readString(user, StandardCharsets.UTF_8);

        assertTrue(result.added().contains("settings.darkness-trigger.hysteresis"), result.added().toString());
        assertTrue(result.added().contains("settings.darkness-trigger.deeper"), result.added().toString());
        assertTrue(out.contains("    hysteresis: 2"), "indented as a sibling of light-level: " + out);
        assertTrue(out.contains("# Stay on until this many levels above light-level."), out);
        assertTrue(out.contains("        flag: true"), "a whole new subtree keeps its own nesting: " + out);
        assertTrue(out.contains("light-level: 7") && out.contains("# my own value"),
                "what the admin set survives: " + out);
        assertTrue(out.contains("enabled: true"), "their value wins over the shipped one: " + out);
        assertTrue(out.contains("- \"lobby\"") && !out.contains("example_world"),
                "a list is theirs and is left alone: " + out);
        assertEquals(1, out.lines().filter(l -> l.strip().startsWith("darkness-trigger:")).count(), out);
    }

    @Test
    @DisplayName("a second run over a nested merge changes nothing")
    void nestedMergeIsIdempotent(@TempDir Path dir) throws Exception {
        Path user = write(dir, NESTED_USER);
        ConfigUpgrader.upgrade(user, NESTED_SHIPPED, 2);
        String first = Files.readString(user, StandardCharsets.UTF_8);

        ConfigUpgrader.Result again = ConfigUpgrader.upgrade(user, NESTED_SHIPPED, 2);

        assertEquals(first, Files.readString(user, StandardCharsets.UTF_8));
        assertTrue(again.added().isEmpty(), again.added().toString());
    }

    @Test
    @DisplayName("a nested merge keeps CRLF line endings")
    void nestedMergeKeepsCrlf(@TempDir Path dir) throws Exception {
        Path user = write(dir, NESTED_USER.replace("\n", "\r\n"));

        ConfigUpgrader.upgrade(user, NESTED_SHIPPED, 2);
        String out = Files.readString(user, StandardCharsets.UTF_8);

        assertTrue(out.contains("hysteresis: 2"), out);
        assertTrue(out.replace("\r\n", "").indexOf('\n') < 0, "no bare LF may appear: " + out);
    }
}
