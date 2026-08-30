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

/**
 * A source the latest version of a plugin can be looked up from (Modrinth,
 * Hangar, CurseForge, GitHub, Codeberg/Gitea, a Maven repository, ...).
 *
 * Implementations block (they perform an HTTP request) and must therefore
 * always be called asynchronously — never on the server main thread.
 *
 * A provider that is not usable (CurseForge without an API key, say) should
 * not express that by throwing, but through {@link #isEnabled()} —
 * {@link UpdaterAPI} then skips it silently instead of aborting the whole
 * check.
 */
public interface UpdateProvider {

    /** Short display name, e.g. "Modrinth", "Hangar", "CurseForge", "Codeberg". */
    String name();

    /**
     * Whether this provider is currently usable. A provider missing required
     * configuration (an API key, for instance) reports {@code false} here
     * rather than throwing when called — that way it can simply stay in the
     * provider list and gets skipped automatically.
     */
    default boolean isEnabled() {
        return true;
    }

    /**
     * Asks the platform for the newest version matching {@code acceptedTypes}
     * and {@code minecraftVersion}.
     *
     * Blocking — the caller must run it asynchronously.
     *
     * @param minecraftVersion the server's Minecraft version (e.g. "1.21.4"),
     *                         or {@code null} when no filtering on it is
     *                         wanted or possible
     * @param acceptedTypes    accepted version types, e.g. {"release"} or
     *                         {"release","beta"}; the exact meaning differs
     *                         slightly per provider, but amounts to
     *                         "stability level"
     * @return the best matching version, or {@code null} if none was found
     * @throws Exception on network or parsing errors; {@link UpdaterAPI}
     *                   catches those and treats them as "this provider
     *                   returned no result"
     */
    UpdateVersion fetchLatest(String minecraftVersion, java.util.Set<String> acceptedTypes) throws Exception;
}
