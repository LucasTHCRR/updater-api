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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Bringt nur das in die Datei, was zwischen zwei ausgelieferten Versionen neu dazukam.
// Was der Admin gelöscht hat, bleibt gelöscht, weil es in beiden Versionen steht.
public final class VersionedUpgrader {

    private static final Pattern VERSION = Pattern.compile("^version:\\s*(\\d+)", Pattern.MULTILINE);

    private VersionedUpgrader() {}

    public record Result(int fromVersion, int toVersion, List<String> added, List<String> refreshed, String failure) {
        public boolean changedAnything() {
            return !added.isEmpty() || !refreshed.isEmpty() || fromVersion < toVersion;
        }

        static Result failed(String why) {
            return new Result(0, 0, List.of(), List.of(), why);
        }
    }

    public static Result upgrade(Path userFile, Map<Integer, String> shippedByVersion) {
        return upgrade(userFile, shippedByVersion, false);
    }

    public static Result upgrade(Path userFile, Map<Integer, String> shippedByVersion, boolean refreshUntouched) {
        try {
            if (shippedByVersion == null || shippedByVersion.isEmpty() || !Files.isRegularFile(userFile)) {
                return new Result(0, 0, List.of(), List.of(), null);
            }
            NavigableMap<Integer, String> history = new TreeMap<>(shippedByVersion);
            int target = history.lastKey();

            String raw = Files.readString(userFile, StandardCharsets.UTF_8);
            boolean crlf = raw.contains("\r\n");
            String text = raw.replace("\r\n", "\n");

            // ohne Marker stammt die Datei aus der Zeit vor der ersten erfassten Version
            Matcher marker = VERSION.matcher(text);
            int from = marker.find() ? Integer.parseInt(marker.group(1)) : history.firstKey();
            if (from >= target) return new Result(from, target, List.of(), List.of(), null);

            List<String> added = new ArrayList<>();
            List<String> refreshed = new ArrayList<>();
            Integer previous = history.floorKey(from);
            if (previous == null) previous = history.firstKey();
            for (Map.Entry<Integer, String> step : history.tailMap(previous, false).entrySet()) {
                text = applyStep(text, history.get(previous), step.getValue(), refreshUntouched, added, refreshed);
                previous = step.getKey();
            }
            text = ConfigUpgrader.setVersion(text, target);

            // .bak ist immer der letzte Stand, .bak-<Version> bleibt fuer jede Ausgangsversion erhalten
            Files.copy(userFile, userFile.resolveSibling(userFile.getFileName() + ".bak"),
                    StandardCopyOption.REPLACE_EXISTING);
            Path perVersion = userFile.resolveSibling(userFile.getFileName() + ".bak-" + from);
            if (!Files.exists(perVersion)) Files.copy(userFile, perVersion);
            Files.writeString(userFile, crlf ? text.replace("\n", "\r\n") : text, StandardCharsets.UTF_8);
            return new Result(from, target, added, refreshed, null);
        } catch (IOException | RuntimeException e) {
            return Result.failed(e.toString());
        }
    }

    /**
     * The whole upgrade of a config file in one call: reads the shipped file of every version from
     * the plugin's resources, optionally renames an older marker key to {@code version}, runs the
     * upgrade and returns the result. {@code versionToResource} maps each version number to the
     * resource that holds that release's default file, the newest one last.
     *
     * @param legacyMarker the marker key older releases used, e.g. {@code "config-version"}, or {@code null}
     */
    public static Result upgradeFromResources(Path userFile, java.util.function.Function<String, java.io.InputStream> resources,
                                              Map<Integer, String> versionToResource, String legacyMarker) {
        try {
            if (!Files.isRegularFile(userFile)) return new Result(0, 0, List.of(), List.of(), null);
            Map<Integer, String> shipped = new TreeMap<>();
            for (Map.Entry<Integer, String> entry : versionToResource.entrySet()) {
                try (java.io.InputStream in = resources.apply(entry.getValue())) {
                    if (in == null) return Result.failed("missing resource " + entry.getValue());
                    shipped.put(entry.getKey(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            if (legacyMarker != null) renameMarker(userFile, legacyMarker);
            return upgrade(userFile, shipped);
        } catch (IOException | RuntimeException e) {
            return Result.failed(e.toString());
        }
    }

    // Aeltere Versionen nannten den Marker anders, die Datei bekommt ihn unter dem Namen "version"
    static void renameMarker(Path file, String legacyKey) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        if (VERSION.matcher(text).find()) return;
        Pattern legacy = Pattern.compile("^" + Pattern.quote(legacyKey) + ":", Pattern.MULTILINE);
        if (!legacy.matcher(text).find()) return;
        Files.writeString(file, legacy.matcher(text).replaceFirst("version:"), StandardCharsets.UTF_8);
    }

    /** One log line for the outcome, nothing when the file was already current. */
    public static void log(Result result, java.util.logging.Logger logger, String fileName) {
        if (result.failure() != null) {
            logger.warning(fileName + " could not be updated (" + result.failure() + "). The file is unchanged.");
        } else if (!result.added().isEmpty() || !result.refreshed().isEmpty()) {
            logger.info("Updated " + fileName + " from version " + result.fromVersion() + " to " + result.toVersion()
                    + ": " + result.added().size() + " new entries, " + result.refreshed().size()
                    + " refreshed texts. The previous file is kept as " + fileName + ".bak.");
        } else if (result.fromVersion() < result.toVersion()) {
            logger.info(fileName + " was already complete, its version marker is now up to date.");
        }
    }

    record Addition(List<String> parent, Node node, String previousKey, List<String> shipped, boolean blankBefore) {}

    private record Refresh(List<String> path, String oldValue, Node node, List<String> shipped) {}

    static String applyStep(String userText, String oldShipped, String newShipped, boolean refreshUntouched,
                            List<String> added, List<String> refreshed) {
        List<String> oldLines = lines(oldShipped);
        List<String> newLines = lines(newShipped);
        List<Addition> additions = new ArrayList<>();
        List<Refresh> refreshes = new ArrayList<>();
        diff(parse(oldLines, 0, oldLines.size()), oldLines, parse(newLines, 0, newLines.size()), newLines,
                new ArrayList<>(), refreshUntouched, true, additions, refreshes);

        List<String> lines = lines(userText);
        for (Addition addition : additions) {
            if (insert(lines, addition) == null) added.add(path(addition.parent, addition.node.key));
        }
        for (Refresh refresh : refreshes) {
            if (replace(lines, refresh)) refreshed.add(String.join(".", refresh.path));
        }
        return String.join("\n", lines);
    }

    static void diff(Map<String, Node> oldNodes, List<String> oldLines, Map<String, Node> newNodes,
                     List<String> newLines, List<String> path, boolean refreshUntouched, boolean skipMarker,
                     List<Addition> additions, List<Refresh> refreshes) {
        String previous = null;
        for (Node node : newNodes.values()) {
            // der Marker wird am Ende gesetzt, nicht als neuer Eintrag eingefügt
            if (skipMarker && path.isEmpty() && node.key.equals("version")) {
                previous = node.key;
                continue;
            }
            Node old = oldNodes.get(node.key);
            if (old == null) {
                boolean blank = node.header > 0 && newLines.get(node.header - 1).isBlank();
                additions.add(new Addition(List.copyOf(path), node, previous, newLines, blank));
            } else if (node.isMapping() && old.isMapping()) {
                List<String> child = new ArrayList<>(path);
                child.add(node.key);
                diff(old.children, oldLines, node.children, newLines, child, refreshUntouched, skipMarker, additions, refreshes);
            } else if (refreshUntouched && node.isLeaf() && old.isLeaf()) {
                String before = value(old, oldLines);
                if (!before.equals(value(node, newLines))) {
                    List<String> child = new ArrayList<>(path);
                    child.add(node.key);
                    refreshes.add(new Refresh(child, before, node, newLines));
                }
            }
            previous = node.key;
        }
    }

    // liefert null bei Erfolg, sonst den Grund fuer das Ueberspringen
    static String insert(List<String> lines, Addition addition) {
        Map<String, Node> siblings = parse(lines, 0, lines.size());
        Node parent = null;
        for (String key : addition.parent) {
            Node next = siblings.get(key);
            if (next == null) return "parent section missing";
            if (next.inline != null || next.sequence) return "parent is not a section";
            parent = next;
            siblings = next.children;
        }
        if (siblings.containsKey(addition.node.key)) return "key already present";

        int indent;
        if (!siblings.isEmpty()) indent = siblings.values().iterator().next().indent;
        else if (parent == null) indent = 0;
        else indent = parent.indent + Math.max(2, addition.node.indent - addition.node.parentIndent);

        int at;
        Node previous = addition.previousKey != null ? siblings.get(addition.previousKey) : null;
        if (previous != null) {
            at = previous.end;
        } else if (addition.previousKey == null && !siblings.isEmpty()) {
            at = siblings.values().iterator().next().header;
        } else if (parent != null) {
            at = parent.end;
        } else {
            at = lines.size();
            while (at > 0 && lines.get(at - 1).isBlank()) at--;
        }

        List<String> block = new ArrayList<>();
        if (addition.blankBefore && at > 0 && !lines.get(at - 1).isBlank()) block.add("");
        int shift = indent - addition.node.indent;
        for (int i = addition.node.header; i < addition.node.end; i++) {
            block.add(shift(addition.shipped.get(i), shift));
        }
        lines.addAll(at, block);
        return null;
    }

    private static boolean replace(List<String> lines, Refresh refresh) {
        Map<String, Node> siblings = parse(lines, 0, lines.size());
        Node node = null;
        for (int i = 0; i < refresh.path.size(); i++) {
            node = siblings.get(refresh.path.get(i));
            if (node == null) return false;
            if (i < refresh.path.size() - 1) {
                if (!node.isMapping()) return false;
                siblings = node.children;
            }
        }
        // nur Werte, die der Admin nie angefasst hat
        if (node == null || !node.isLeaf() || !value(node, lines).equals(refresh.oldValue)) return false;

        List<String> block = new ArrayList<>();
        int shift = node.indent - refresh.node.indent;
        for (int i = refresh.node.line; i < refresh.node.end; i++) {
            block.add(shift(refresh.shipped.get(i), shift));
        }
        for (int i = node.end - 1; i >= node.line; i--) lines.remove(i);
        lines.addAll(node.line, block);
        return true;
    }

    static final class Node {
        final String key;
        final int indent;
        final int parentIndent;
        final int header;
        final int line;
        final int end;
        final String inline;
        boolean sequence;
        final Map<String, Node> children = new LinkedHashMap<>();

        Node(String key, int indent, int parentIndent, int header, int line, int end, String inline) {
            this.key = key;
            this.indent = indent;
            this.parentIndent = parentIndent;
            this.header = header;
            this.line = line;
            this.end = end;
            this.inline = inline;
        }

        boolean isMapping() {
            return inline == null && !sequence;
        }

        boolean isLeaf() {
            return inline != null || sequence || children.isEmpty();
        }
    }

    static Map<String, Node> parse(List<String> lines, int from, int to) {
        return parse(lines, from, to, -2);
    }

    private static Map<String, Node> parse(List<String> lines, int from, int to, int parentIndent) {
        Map<String, Node> nodes = new LinkedHashMap<>();
        int depth = -1;
        int i = from;
        while (i < to) {
            String line = lines.get(i);
            if (ignorable(line)) { i++; continue; }
            int indent = indentOf(line);
            if (depth < 0) depth = indent;
            String trimmed = line.strip();
            if (trimmed.startsWith("- ") || trimmed.equals("-")) return nodes;
            KeyLine key = indent == depth ? keyLine(trimmed) : null;
            if (key == null) { i++; continue; }

            // Bukkit schreibt Listen mit dem Strich auf der Höhe des Schlüssels, das gehört zu ihm
            String after = key.inline == null ? firstContent(lines, i + 1, to) : null;
            boolean flatList = after != null && isDash(after) && indentOfFirst(lines, i + 1, to) == depth;
            int next = i + 1;
            while (next < to && (ignorable(lines.get(next)) || indentOf(lines.get(next)) > depth
                    || (flatList && indentOf(lines.get(next)) == depth && isDash(lines.get(next).strip())))) next++;
            int end = next;
            while (end > i + 1 && ignorable(lines.get(end - 1))) end--;
            int header = i;
            while (header > from && lines.get(header - 1).strip().startsWith("#")) header--;

            Node node = new Node(key.key, depth, parentIndent, header, i, end, key.inline);
            if (key.inline == null) {
                String first = firstContent(lines, i + 1, end);
                if (first != null && (first.startsWith("- ") || first.equals("-"))) node.sequence = true;
                else node.children.putAll(parse(lines, i + 1, end, depth));
            }
            nodes.putIfAbsent(node.key, node);
            i = next;
        }
        return nodes;
    }

    private record KeyLine(String key, String rest, String inline) {}

    static KeyLine keyLine(String trimmed) {
        String key;
        int after;
        char first = trimmed.isEmpty() ? ' ' : trimmed.charAt(0);
        if (first == '"' || first == '\'') {
            int close = -1;
            for (int k = 1; k < trimmed.length(); k++) {
                char c = trimmed.charAt(k);
                if (first == '"' && c == '\\') { k++; continue; }
                if (c != first) continue;
                if (first == '\'' && k + 1 < trimmed.length() && trimmed.charAt(k + 1) == '\'') { k++; continue; }
                close = k;
                break;
            }
            if (close < 0) return null;
            key = trimmed.substring(1, close);
            int colon = close + 1;
            while (colon < trimmed.length() && trimmed.charAt(colon) == ' ') colon++;
            if (colon >= trimmed.length() || trimmed.charAt(colon) != ':') return null;
            after = colon + 1;
        } else {
            int colon = -1;
            for (int k = 0; k < trimmed.length(); k++) {
                char c = trimmed.charAt(k);
                if (c == '#' && k > 0 && trimmed.charAt(k - 1) == ' ') return null;
                if (c == ':' && (k + 1 == trimmed.length() || trimmed.charAt(k + 1) == ' ')) {
                    colon = k;
                    break;
                }
            }
            if (colon <= 0) return null;
            key = trimmed.substring(0, colon).strip();
            after = colon + 1;
        }
        String rest = trimmed.substring(after).strip();
        return new KeyLine(key, rest, rest.isEmpty() || rest.startsWith("#") ? null : rest);
    }

    static String value(Node node, List<String> lines) {
        StringBuilder out = new StringBuilder(keyLine(lines.get(node.line).strip()).rest);
        for (int i = node.line + 1; i < node.end; i++) {
            if (!ignorable(lines.get(i))) out.append('\n').append(lines.get(i).strip());
        }
        return out.toString();
    }

    private static boolean isDash(String trimmed) {
        return trimmed.startsWith("- ") || trimmed.equals("-");
    }

    private static int indentOfFirst(List<String> lines, int from, int to) {
        for (int i = from; i < to; i++) {
            if (!ignorable(lines.get(i))) return indentOf(lines.get(i));
        }
        return -1;
    }

    private static String firstContent(List<String> lines, int from, int to) {
        for (int i = from; i < to; i++) {
            if (!ignorable(lines.get(i))) return lines.get(i).strip();
        }
        return null;
    }

    private static boolean ignorable(String line) {
        String trimmed = line.strip();
        return trimmed.isEmpty() || trimmed.startsWith("#");
    }

    private static int indentOf(String line) {
        return line.length() - line.stripLeading().length();
    }

    private static String shift(String line, int by) {
        if (by == 0 || line.isBlank()) return line;
        if (by > 0) return " ".repeat(by) + line;
        return line.substring(Math.min(-by, indentOf(line)));
    }

    static List<String> lines(String text) {
        return new ArrayList<>(List.of(text.replace("\r\n", "\n").split("\n", -1)));
    }

    static String path(List<String> parent, String key) {
        return parent.isEmpty() ? key : String.join(".", parent) + "." + key;
    }
}
