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
import java.util.List;
import java.util.Map;

public final class ConfigMerge {

    private ConfigMerge() {}

    public static MergeResult merge(Path configFile, String oldDefault, String newDefault, MergeOptions options) {
        MergeOptions opts = options == null ? MergeOptions.defaults() : options;
        try {
            if (configFile == null || !Files.isRegularFile(configFile)) {
                return MergeResult.failed(opts.dryRun(), "config file missing");
            }
            if (oldDefault == null || newDefault == null) {
                return MergeResult.failed(opts.dryRun(), "default config missing");
            }
            String raw = Files.readString(configFile, StandardCharsets.UTF_8);
            boolean crlf = raw.contains("\r\n");
            String original = raw.replace("\r\n", "\n");

            List<String> oldLines = VersionedUpgrader.lines(oldDefault);
            List<String> newLines = VersionedUpgrader.lines(newDefault);
            List<VersionedUpgrader.Addition> additions = new ArrayList<>();
            VersionedUpgrader.diff(VersionedUpgrader.parse(oldLines, 0, oldLines.size()), oldLines,
                    VersionedUpgrader.parse(newLines, 0, newLines.size()), newLines,
                    new ArrayList<>(), false, false, additions, new ArrayList<>());

            List<String> lines = VersionedUpgrader.lines(original);
            List<String> added = new ArrayList<>();
            List<MergeResult.Skip> skipped = new ArrayList<>();
            for (VersionedUpgrader.Addition addition : additions) {
                String path = VersionedUpgrader.path(addition.parent(), addition.node().key);
                if (excluded(path, opts)) {
                    skipped.add(new MergeResult.Skip(path, "excluded"));
                    continue;
                }
                String reason = VersionedUpgrader.insert(lines, addition);
                if (reason == null) added.add(path);
                else skipped.add(new MergeResult.Skip(path, reason));
            }

            String merged = String.join("\n", lines);
            String problem = added.isEmpty() ? null : verify(original, merged);
            if (problem != null) return MergeResult.failed(opts.dryRun(), "merge check failed: " + problem);
            if (added.isEmpty() || opts.dryRun()) {
                return new MergeResult(opts.dryRun(), added, skipped, null, null);
            }

            Path backup = backup(configFile, opts.backupDir());
            Files.writeString(configFile, crlf ? merged.replace("\n", "\r\n") : merged, StandardCharsets.UTF_8);
            return new MergeResult(false, added, skipped, backup, null);
        } catch (IOException | RuntimeException e) {
            return MergeResult.failed(opts.dryRun(), e.toString());
        }
    }

    private static boolean excluded(String path, MergeOptions opts) {
        for (String key : opts.excludeKeys()) {
            if (path.equals(key) || path.startsWith(key + ".")) return true;
        }
        return false;
    }

    // Nach dem Merge muss jeder vorhandene Schluessel mit gleichem Wert noch da sein
    private static String verify(String before, String after) {
        List<String> a = VersionedUpgrader.lines(before);
        List<String> b = VersionedUpgrader.lines(after);
        return compare(VersionedUpgrader.parse(a, 0, a.size()), a, VersionedUpgrader.parse(b, 0, b.size()), b, "");
    }

    private static String compare(Map<String, VersionedUpgrader.Node> before, List<String> beforeLines,
                                  Map<String, VersionedUpgrader.Node> after, List<String> afterLines, String prefix) {
        for (VersionedUpgrader.Node node : before.values()) {
            VersionedUpgrader.Node other = after.get(node.key);
            String path = prefix + node.key;
            if (other == null) return "lost key " + path;
            if (node.isLeaf()) {
                if (!VersionedUpgrader.value(node, beforeLines).equals(VersionedUpgrader.value(other, afterLines))) {
                    return "changed value of " + path;
                }
            } else {
                String inner = compare(node.children, beforeLines, other.children, afterLines, path + ".");
                if (inner != null) return inner;
            }
        }
        return null;
    }

    private static Path backup(Path file, Path backupDir) throws IOException {
        Path target;
        if (backupDir == null) {
            target = file.resolveSibling(file.getFileName() + ".bak");
        } else {
            Files.createDirectories(backupDir);
            target = backupDir.resolve(file.getFileName() + "." + System.currentTimeMillis() + ".bak");
        }
        Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
        return target;
    }
}
