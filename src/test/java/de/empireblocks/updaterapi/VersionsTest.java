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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Version comparison decides whether a server downloads a new jar for itself —
 * a bug here either never picks up an update or keeps pushing an older version
 * into the update folder. The emphasis is therefore on the shapes the providers
 * actually return: git tags with a "v", Modrinth version numbers with a suffix,
 * and numbers of differing length.
 */
class VersionsTest {

    @Test
    void sameNumberIsNotAnUpdate() {
        assertEquals(0, Versions.compare("2.7.1", "2.7.1"));
        assertFalse(Versions.isNewer("2.7.1", "2.7.1"));
    }

    @Test
    void leadingVAndSuffixAreIgnored() {
        assertEquals(0, Versions.compare("v2.7.1-RELEASE", "2.7.1"));
        assertEquals(0, Versions.compare("V2.7.1", "2.7.1"));
        assertTrue(Versions.isNewer("v2.8.0", "2.7.9"));
    }

    @Test
    void missingComponentsCountAsZero() {
        assertEquals(0, Versions.compare("2.7", "2.7.0"));
        assertTrue(Versions.isNewer("2.7.1", "2.7"));
    }

    @Test
    void numericNotLexicographic() {
        // "10" < "9" is lexicographically right and completely wrong here
        assertTrue(Versions.isNewer("2.10.0", "2.9.0"));
        assertTrue(Versions.isNewer("1.100", "1.99"));
    }

    @Test
    void lexicographicFallbackWithoutDigits() {
        // No numeric head: do not guess, compare as-is
        assertTrue(Versions.compare("beta", "alpha") > 0);
        assertFalse(Versions.isNewer("alpha", "beta"));
    }

    @Test
    void nullIsInert() {
        assertEquals(0, Versions.compare(null, "1.0.0"));
        assertEquals(0, Versions.compare("1.0.0", null));
        assertFalse(Versions.isNewer(null, "1.0.0"));
    }
}
