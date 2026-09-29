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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Brings a user's config.yml up to what the current build ships, without losing their
 * settings or the comments around them.
 *
 * Works on the file as text rather than through a YAML parser. A parse-and-rewrite hands
 * back a valid file with every explanation stripped out, and an admin who opens it
 * afterwards finds their own notes gone.
 *
 * What it does:
 * <ul>
 *   <li>appends top-level sections the file does not have, with their shipped comments</li>
 *   <li>splices options added inside a section the file already has, at that file's own
 *       indentation</li>
 *   <li>raises the version marker, and takes a .bak before writing anything</li>
 * </ul>
 *
 * The candidates come from the shipped file itself, not from a list kept alongside it.
 * That is deliberate: a hand-maintained list is one someone forgets to update, and the
 * failure is silent in the worst way - the section never reaches existing installs while
 * the version marker is raised regardless, after which the upgrade has nothing left to
 * say about it. The option then runs on its code default and cannot be found in the file.
 *
 * Typical use from a plugin's onEnable, before reading the config:
 * <pre>
 *   Path file = new File(getDataFolder(), "config.yml").toPath();
 *   saveDefaultConfig();
 *   ConfigUpgrader.Result r = ConfigUpgrader.upgrade(file, resourceAsString("config.yml"), 3);
 *   if (!r.added().isEmpty()) getLogger().info("config.yml: added " + r.added());
 *   if (r.failure() != null) getLogger().warning("config.yml not upgraded: " + r.failure());
 *   reloadConfig();
 * </pre>
 *
 * An upgrade that cannot be completed never stops the plugin: the failure is reported in
 * the result and the server keeps running on the config it already had.
 */
public final class ConfigUpgrader {

    private ConfigUpgrader() {}

    /** Top-level blocks worth naming to an admin, in the order they appear in the file. */
    /** What an upgrade did, so the caller can report it and tests can assert on it. */
    public record Result(List<String> added, boolean versionBumped, String failure) {
        public boolean changedAnything() { return !added.isEmpty() || versionBumped; }
        public static Result nothing()          { return new Result(List.of(), false, null); }
        public static Result failed(String why) { return new Result(List.of(), false, why); }
    }

    /**
     * Appends whatever the user's file is missing and brings its version marker up to date.
     *
     * @param userConfig   the config.yml in the plugin's data folder
     * @param shippedYaml  the bundled config.yml, read as text so its comments survive
     * @param targetVersion the version the current build ships
     */
    /**
     * Reads the shipped config from a stream, which is what a plugin has: the copy inside
     * its own jar. The stream is closed here.
     *
     * @param shipped e.g. {@code getResource("config.yml")}; null means nothing to compare
     *                against, so nothing is changed
     */
    public static Result upgrade(Path userConfig, InputStream shipped, int targetVersion) {
        return upgrade(userConfig, shipped, targetVersion, Set.of());
    }

    /** As above, ignoring the given top-level keys. */
    public static Result upgrade(Path userConfig, InputStream shipped, int targetVersion,
                                 Set<String> skip) {
        if (shipped == null) return Result.nothing();
        try (InputStream in = shipped) {
            return upgrade(userConfig, new String(in.readAllBytes(), StandardCharsets.UTF_8),
                    targetVersion, skip);
        } catch (IOException e) {
            return Result.failed(e.toString());
        }
    }

    public static Result upgrade(Path userConfig, String shippedYaml, int targetVersion) {
        return upgrade(userConfig, shippedYaml, targetVersion, Set.of());
    }

    /**
     * As above, ignoring the given top-level keys.
     *
     * For keys a release deliberately dropped: without this they would be re-added from the
     * shipped file on every start, because "missing here, present there" cannot tell the
     * difference between an option that is new and one that is gone.
     */
    public static Result upgrade(Path userConfig, String shippedYaml, int targetVersion,
                                 Set<String> skip) {
        try {
            if (!Files.isRegularFile(userConfig)) return Result.nothing();

            String existing = Files.readString(userConfig, StandardCharsets.UTF_8);
            Map<String, String> shippedBlocks = topLevelBlocks(shippedYaml);

            // "version" is not a block to add: it is already raised below by setVersion(),
            // regardless of whether the shipped file declares it. Treating it as a candidate
            // too meant a file that predated the marker got it twice - once from setVersion()
            // and once appended as its own "missing" block, with whatever comment happened to
            // sit above it in the shipped file (often a file header) coming along as if it
            // explained the version marker.
            List<String> missing = new ArrayList<>();
            for (String key : shippedBlocks.keySet()) {
                if (key.equals("version") || skip.contains(key)) continue;
                if (!declaresKey(existing, key)) missing.add(key);
            }

            // Only whole top-level blocks were ever considered, so an option added INSIDE a block the file
            // already has could never arrive.
            List<String> addedKeys = new ArrayList<>(missing);
            String merged = mergeMissingChildren(existing, shippedYaml, addedKeys);

            boolean needsVersion = readVersion(existing) < targetVersion;
            if (missing.isEmpty() && !needsVersion && merged.equals(existing)) return Result.nothing();

            // One backup per upgrade, taken before anything is written.
            Files.copy(userConfig, userConfig.resolveSibling(userConfig.getFileName() + ".bak"),
                    StandardCopyOption.REPLACE_EXISTING);

            StringBuilder out = new StringBuilder(setVersion(merged, targetVersion));
            if (!missing.isEmpty()) {
                if (out.charAt(out.length() - 1) != '\n') out.append('\n');
                out.append("\n\n# ============================================================\n");
                out.append("#   ADDED BY AN UPDATE\n");
                out.append("#   These blocks were missing from this file and were running on\n");
                out.append("#   built-in defaults. They are appended here with their original\n");
                out.append("#   comments; move them wherever you like.\n");
                out.append("# ============================================================\n");
                for (String key : missing) {
                    out.append('\n').append(shippedBlocks.get(key));
                    if (out.charAt(out.length() - 1) != '\n') out.append('\n');
                }
            }

            Files.writeString(userConfig, out.toString(), StandardCharsets.UTF_8);
            return new Result(addedKeys, needsVersion, null);
        } catch (IOException | RuntimeException e) {
            // An upgrade that cannot be completed must not stop the plugin from starting on
            // the config the server already has.
            return Result.failed(e.toString());
        }
    }

    /**
     * Splits a YAML document into its top-level blocks, each carrying the comment lines
     * written directly above it.
     *
     * The comments are the reason this works on text rather than through the YAML API: a
     * parse-and-rewrite would hand back a valid file with every explanation stripped out.
     */
    static Map<String, String> topLevelBlocks(String yaml) {
        Map<String, String> blocks = new LinkedHashMap<>();
        String[] lines = yaml.split("\n", -1);

        Pattern topLevel = Pattern.compile("^([A-Za-z0-9_-]+):.*$");
        int i = 0;
        while (i < lines.length) {
            Matcher m = topLevel.matcher(lines[i]);
            if (!m.matches()) { i++; continue; }

            String key = m.group(1);
            // Walk back over the comment block that introduces this key, stopping at a
            // blank line or at another key's content.
            int start = i;
            while (start > 0 && lines[start - 1].startsWith("#")) start--;

            int end = i + 1;
            while (end < lines.length && !topLevel.matcher(lines[end]).matches()) end++;
            // Trailing comments belong to whatever comes next, not to this block.
            int stop = end;
            while (stop > i + 1 && (lines[stop - 1].isBlank() || lines[stop - 1].startsWith("#"))) stop--;

            blocks.put(key, String.join("\n", java.util.Arrays.copyOfRange(lines, start, stop)));
            i = end;
        }
        return blocks;
    }

    /** Adds options the shipped file has inside a block the user's file already declares. */
    static String mergeMissingChildren(String userYaml, String shippedYaml, List<String> addedKeys) {
        Map<String, String> shippedBlocks = topLevelBlocks(shippedYaml);
        // A file saved on Windows keeps a \r at the end of every line, and Java counts
        // \r as a line terminator - so ".*$" left it unconsumed and matches() failed on every
        // single line. The whole merge then found no blocks at all and quietly did nothing,
        // which is the one outcome indistinguishable from "there was nothing to add".
        // The endings are stripped for matching and put back when the file is rebuilt.
        boolean crlf = userYaml.contains("\r\n");
        String[] lines = userYaml.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].endsWith("\r")) lines[i] = lines[i].substring(0, lines[i].length() - 1);
        }

        // Splices are collected first and applied back to front, so that an insertion never
        // shifts the line numbers of one still to be made.
        List<int[]> at = new ArrayList<>();
        List<List<String>> insert = new ArrayList<>();

        for (Map.Entry<String, int[]> block : topLevelRanges(lines).entrySet()) {
            String shipped = shippedBlocks.get(block.getKey());
            if (shipped == null) continue;

            int start = block.getValue()[0], stop = block.getValue()[1];
            // A block written inline ("foo: {}" or "foo: bar") owns no child lines, and
            // hanging children off it would contradict the value already there.
            // a trailing comment is not a value. "proactive-mode-settings:  # my note"
            // was read as an inline mapping and the whole block skipped, so a hand-annotated
            // config - exactly the kind someone has tuned and wants topped up - got nothing.
            String afterColon = lines[start].replaceFirst("^[^:]*:", "").trim();
            if (!afterColon.isEmpty() && !afterColon.startsWith("#")) continue;

            Map<String, String> want = childBlocks(shipped);
            if (want.isEmpty()) continue;
            Map<String, String> have = childBlocks(String.join("\n",
                    java.util.Arrays.copyOfRange(lines, start, stop)));

            // Match the file's own indentation: siblings of one mapping must all sit at the
            // same column, so shipped text indented differently would not merely look odd,
            // it would not parse.
            int targetIndent = have.isEmpty() ? indentOf(want.values().iterator().next())
                                              : indentOf(have.values().iterator().next());

            List<String> add = new ArrayList<>();
            for (Map.Entry<String, String> child : want.entrySet()) {
                if (have.containsKey(child.getKey())) continue;
                addedKeys.add(block.getKey() + "." + child.getKey());
                add.add(reindent(child.getValue(), targetIndent));
            }
            if (add.isEmpty()) continue;

            at.add(new int[]{stop});
            insert.add(add);
        }

        if (at.isEmpty()) return userYaml;

        List<String> out = new ArrayList<>(java.util.Arrays.asList(lines));
        for (int i = at.size() - 1; i >= 0; i--) {
            List<String> block = new ArrayList<>();
            for (String text : insert.get(i)) {
                block.add("");
                block.addAll(java.util.Arrays.asList(text.split("\n", -1)));
            }
            out.addAll(at.get(i)[0], block);
        }
        return String.join(crlf ? "\r\n" : "\n", out);
    }

    /** Every top-level key in the document, mapped to {firstLine, lineAfterItsContent}. */
    static Map<String, int[]> topLevelRanges(String[] lines) {
        Map<String, int[]> ranges = new LinkedHashMap<>();
        Pattern topLevel = Pattern.compile("^([A-Za-z0-9_-]+):.*$");
        int i = 0;
        while (i < lines.length) {
            if (!topLevel.matcher(lines[i]).matches()) { i++; continue; }
            int end = i + 1;
            while (end < lines.length && !topLevel.matcher(lines[end]).matches()) end++;
            // Trailing blanks and comments introduce whatever comes next, so the block's own
            // content ends before them - which is also where anything added to it belongs.
            int stop = end;
            while (stop > i + 1 && (lines[stop - 1].isBlank() || lines[stop - 1].strip().startsWith("#"))) stop--;
            ranges.put(topLevel.matcher(lines[i]).replaceFirst("$1"), new int[]{i, stop});
            i = end;
        }
        return ranges;
    }

    /**
     * The direct children of one block, each with the comment lines above it.
     *
     * "Direct" means at the shallowest indentation the block uses; anything deeper travels
     * along inside its parent's text rather than being listed separately.
     */
    static Map<String, String> childBlocks(String blockText) {
        Map<String, String> children = new LinkedHashMap<>();
        String[] lines = blockText.split("\n", -1);
        Pattern child = Pattern.compile("^(\\s+)([A-Za-z0-9_-]+):.*$");

        int depth = Integer.MAX_VALUE;
        for (String line : lines) {
            Matcher m = child.matcher(line);
            if (m.matches()) depth = Math.min(depth, m.group(1).length());
        }
        if (depth == Integer.MAX_VALUE) return children;

        int i = 0;
        while (i < lines.length) {
            Matcher m = child.matcher(lines[i]);
            if (!m.matches() || m.group(1).length() != depth) { i++; continue; }

            int start = i;
            while (start > 0 && lines[start - 1].strip().startsWith("#")) start--;

            int end = i + 1;
            while (end < lines.length) {
                Matcher next = child.matcher(lines[end]);
                if (next.matches() && next.group(1).length() == depth) break;
                end++;
            }
            int stop = end;
            while (stop > i + 1 && (lines[stop - 1].isBlank() || lines[stop - 1].strip().startsWith("#"))) stop--;

            children.put(m.group(2), String.join("\n", java.util.Arrays.copyOfRange(lines, start, stop)));
            i = end;
        }
        return children;
    }

    /** Indentation of the first key line in a block of text. */
    private static int indentOf(String text) {
        for (String line : text.split("\n", -1)) {
            if (line.isBlank() || line.strip().startsWith("#")) continue;
            return line.length() - line.stripLeading().length();
        }
        return 2;
    }

    /** Shifts a block of text so its first key line sits at {@code indent} columns. */
    private static String reindent(String text, int indent) {
        int shift = indent - indentOf(text);
        if (shift == 0) return text;
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            if (out.length() > 0) out.append('\n');
            if (line.isBlank()) { out.append(line); continue; }
            if (shift > 0) out.append(" ".repeat(shift)).append(line);
            else {
                int drop = Math.min(-shift, line.length() - line.stripLeading().length());
                out.append(line.substring(drop));
            }
        }
        return out.toString();
    }

    /** Whether the document sets this key at the top level, ignoring commented-out copies. */
    static boolean declaresKey(String yaml, String key) {
        return Pattern.compile("^" + Pattern.quote(key) + ":", Pattern.MULTILINE)
                .matcher(yaml).find();
    }

    static int readVersion(String yaml) {
        Matcher m = Pattern.compile("^version:\\s*(\\d+)", Pattern.MULTILINE).matcher(yaml);
        return m.find() ? Integer.parseInt(m.group(1)) : 1;
    }

    /** Replaces the version marker, or introduces one when the file predates it entirely. */
    static String setVersion(String yaml, int version) {
        Matcher m = Pattern.compile("^version:\\s*\\d+.*$", Pattern.MULTILINE).matcher(yaml);
        if (m.find()) return m.replaceFirst(Matcher.quoteReplacement("version: " + version));
        return "version: " + version + "\n" + yaml;
    }
}
