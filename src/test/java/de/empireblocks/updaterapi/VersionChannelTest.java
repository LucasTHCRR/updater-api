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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A numeric tie is broken by the channel, the way semantic versioning breaks it.
 *
 * Without this, a release and the pre-release carrying the same numbers compare equal:
 * nobody running the alpha is ever offered the finished build, and the project cannot
 * publish a stable under the number its own pre-release already used. It cost the plugin
 * this library was extracted from a patch number before it was found.
 */
class VersionChannelTest {

    @Test
    @DisplayName("a release outranks the pre-release with the same numbers")
    void releaseBeatsPreRelease() {
        assertTrue(Versions.isNewer("2.11.0-RELEASE", "2.11.0-ALPHA"));
        assertTrue(Versions.isNewer("2.11.0-RELEASE", "2.11.0-BETA"));
        assertTrue(Versions.isNewer("2.11.0-RELEASE", "2.11.0-RC1"));
        assertTrue(Versions.isNewer("2.11.0", "2.11.0-SNAPSHOT"));
    }

    @Test
    @DisplayName("the channels rank alpha, beta, rc, release")
    void channelOrder() {
        assertTrue(Versions.isNewer("1.0-BETA", "1.0-ALPHA"));
        assertTrue(Versions.isNewer("1.0-RC1", "1.0-BETA"));
        assertTrue(Versions.isNewer("1.0-RELEASE", "1.0-RC1"));
        assertEquals(0, Versions.compare("1.0-ALPHA", "1.0-alpha"), "case does not matter");
    }

    @Test
    @DisplayName("numbers still decide first, so an alpha of a higher version wins")
    void numbersOutrankChannel() {
        assertTrue(Versions.isNewer("2.11.0-ALPHA", "2.10.8-RELEASE"),
                "otherwise a new alpha would never reach people who asked for alphas");
        assertFalse(Versions.isNewer("2.10.8-RELEASE", "2.11.0-ALPHA"));
    }

    @Test
    @DisplayName("an unknown suffix counts as a release, which can only withhold an update")
    void unknownSuffixIsConservative() {
        assertEquals(3, Versions.channelRank("1.0-CUSTOMBUILD"));
        assertEquals(3, Versions.channelRank("1.0"));
        assertEquals(0, Versions.compare("1.0-CUSTOMBUILD", "1.0-RELEASE"),
                "an unrecognised scheme keeps behaving exactly as it did");
    }

    @Test
    @DisplayName("build metadata carries no precedence")
    void buildMetadataIgnored() {
        assertEquals(0, Versions.compare("1.0-RELEASE+build7", "1.0-RELEASE+build9"));
        assertEquals(3, Versions.channelRank("1.0+build9"));
        assertTrue(Versions.isNewer("1.0-RELEASE+b1", "1.0-BETA+b9"));
    }

    @Test
    @DisplayName("separators and a leading v do not change the channel")
    void separatorsAndPrefix() {
        assertEquals(0, Versions.channelRank("v1.0-ALPHA"));
        assertEquals(1, Versions.channelRank("1.0_BETA"));
        assertEquals(0, Versions.channelRank("1.0.ALPHA"));
        assertEquals(3, Versions.channelRank(null), "no version is not a downgrade");
    }
}
