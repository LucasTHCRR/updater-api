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
import java.util.List;

public record MergeResult(boolean dryRun, List<String> added, List<Skip> skipped, Path backup, String failure) {

    public record Skip(String path, String reason) {}

    public boolean failed() {
        return failure != null;
    }

    public boolean changedAnything() {
        return failure == null && !added.isEmpty();
    }

    static MergeResult failed(boolean dryRun, String message) {
        return new MergeResult(dryRun, List.of(), List.of(), null, message);
    }
}
