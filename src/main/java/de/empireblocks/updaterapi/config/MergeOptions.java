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

import java.nio.file.Path;
import java.util.Set;

public record MergeOptions(boolean dryRun, Set<String> excludeKeys, Path backupDir) {

    public MergeOptions {
        excludeKeys = excludeKeys == null ? Set.of() : Set.copyOf(excludeKeys);
    }

    public static MergeOptions defaults() {
        return new MergeOptions(false, Set.of(), null);
    }

    public static MergeOptions preview() {
        return new MergeOptions(true, Set.of(), null);
    }

    public MergeOptions withExcludeKeys(Set<String> keys) {
        return new MergeOptions(dryRun, keys, backupDir);
    }

    public MergeOptions withBackupDir(Path dir) {
        return new MergeOptions(dryRun, excludeKeys, dir);
    }
}
