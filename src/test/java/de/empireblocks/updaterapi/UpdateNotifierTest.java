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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The notifier: when it checks, and how often it is willing to say the same thing.
 *
 * The interesting behaviour is the quiet part. A notifier that reports the same version on
 * every interval trains an admin to ignore it, and then the one that matters goes unread too.
 */
class UpdateNotifierTest {

    /** A provider that hands back whatever version the test wants, counting its calls. */
    private static final class FakeProvider implements UpdateProvider {
        String version;
        final AtomicInteger calls = new AtomicInteger();

        FakeProvider(String version) { this.version = version; }

        @Override public String name() { return "fake"; }
        @Override public boolean isEnabled() { return true; }
        @Override public UpdateVersion fetchLatest(String minecraftVersion, Set<String> acceptedTypes) {
            calls.incrementAndGet();
            return version == null ? null
                    : new UpdateVersion(version, "release", "https://example.invalid/" + version,
                                        "notes", null, 0L, "fake");
        }
    }

    private static UpdaterAPI updater(FakeProvider provider, String current) {
        return UpdaterAPI.builder(current, "test/1.0").addProvider(provider).build();
    }

    @Test
    @DisplayName("a newer version is announced exactly once")
    void announcedOnce() {
        FakeProvider provider = new FakeProvider("2.0.0");
        List<String> seen = new ArrayList<>();
        UpdateNotifier notifier = UpdateNotifier.builder(updater(provider, "1.0.0"))
                .initialDelay(Duration.ZERO)
                .interval(Duration.ofMillis(1))
                .onUpdate(v -> seen.add(v.versionNumber()))
                .build();

        notifier.checkNow();
        notifier.checkNow();
        notifier.checkNow();

        assertEquals(List.of("2.0.0"), seen, "the same version must not be announced repeatedly");
        assertEquals(3, provider.calls.get(), "it should still be checking, just not repeating itself");
    }

    @Test
    @DisplayName("a further version is announced again")
    void newVersionIsAnnouncedAgain() {
        FakeProvider provider = new FakeProvider("2.0.0");
        List<String> seen = new ArrayList<>();
        UpdateNotifier notifier = UpdateNotifier.builder(updater(provider, "1.0.0"))
                .initialDelay(Duration.ZERO)
                .onUpdate(v -> seen.add(v.versionNumber()))
                .build();

        notifier.checkNow();
        provider.version = "3.0.0";
        notifier.checkNow();

        assertEquals(List.of("2.0.0", "3.0.0"), seen);
    }

    @Test
    @DisplayName("nothing is announced when the current version is already the latest")
    void nothingWhenUpToDate() {
        FakeProvider provider = new FakeProvider("1.0.0");
        List<String> seen = new ArrayList<>();
        AtomicInteger upToDate = new AtomicInteger();
        UpdateNotifier notifier = UpdateNotifier.builder(updater(provider, "1.0.0"))
                .initialDelay(Duration.ZERO)
                .onUpdate(v -> seen.add(v.versionNumber()))
                .onUpToDate(upToDate::incrementAndGet)
                .build();

        notifier.checkNow();
        assertTrue(seen.isEmpty());
        assertEquals(1, upToDate.get());
        assertNull(notifier.lastAnnounced());
    }

    @Test
    @DisplayName("running ahead of the published version is not an update")
    void newerThanPublished() {
        FakeProvider provider = new FakeProvider("1.0.0");
        List<String> seen = new ArrayList<>();
        UpdateNotifier notifier = UpdateNotifier.builder(updater(provider, "2.0.0"))
                .initialDelay(Duration.ZERO)
                .onUpdate(v -> seen.add(v.versionNumber()))
                .build();

        notifier.checkNow();
        assertTrue(seen.isEmpty(), "a dev build must not be told to downgrade");
    }

    @Test
    @DisplayName("tick honours the initial delay, then the interval")
    void tickRespectsTheSchedule() throws Exception {
        FakeProvider provider = new FakeProvider("2.0.0");
        UpdateNotifier notifier = UpdateNotifier.builder(updater(provider, "1.0.0"))
                .initialDelay(Duration.ofMillis(120))
                .interval(Duration.ofHours(6))
                .build();

        assertFalse(notifier.tick(), "too early");
        assertEquals(0, provider.calls.get());
        assertTrue(notifier.millisUntilNextCheck() > 0);

        Thread.sleep(150);
        assertTrue(notifier.tick(), "the delay has passed");
        assertEquals(1, provider.calls.get());

        assertFalse(notifier.tick(), "the interval starts now");
        assertEquals(1, provider.calls.get());
    }

    @Test
    @DisplayName("reset makes it willing to repeat itself")
    void resetAllowsRepeat() {
        FakeProvider provider = new FakeProvider("2.0.0");
        List<String> seen = new ArrayList<>();
        UpdateNotifier notifier = UpdateNotifier.builder(updater(provider, "1.0.0"))
                .initialDelay(Duration.ZERO)
                .onUpdate(v -> seen.add(v.versionNumber()))
                .build();

        notifier.checkNow();
        notifier.reset();
        notifier.checkNow();

        assertEquals(List.of("2.0.0", "2.0.0"), seen);
    }

    @Test
    @DisplayName("a callback that throws does not stop later checks")
    void throwingCallbackIsContained() {
        FakeProvider provider = new FakeProvider("2.0.0");
        UpdateNotifier notifier = UpdateNotifier.builder(updater(provider, "1.0.0"))
                .initialDelay(Duration.ZERO)
                .onUpdate(v -> { throw new IllegalStateException("bad consumer"); })
                .build();

        notifier.checkNow();
        assertFalse(notifier.isChecking(), "the in-flight flag must be cleared even after a throw");

        provider.version = "3.0.0";
        notifier.checkNow();
        assertEquals(2, provider.calls.get(), "a broken callback must not end the schedule");
    }

    @Test
    @DisplayName("deferring pushes the next check out by a full interval")
    void defer() {
        UpdateNotifier notifier = UpdateNotifier.builder(updater(new FakeProvider("2.0.0"), "1.0.0"))
                .initialDelay(Duration.ZERO)
                .interval(Duration.ofHours(1))
                .build();

        notifier.deferFullInterval();
        assertTrue(notifier.millisUntilNextCheck() > Duration.ofMinutes(59).toMillis());
        assertFalse(notifier.tick());
    }

    @Test
    @DisplayName("nonsensical schedules are refused at build time")
    void scheduleIsValidated() {
        UpdaterAPI api = updater(new FakeProvider("2.0.0"), "1.0.0");
        assertThrows(IllegalArgumentException.class,
                () -> UpdateNotifier.builder(api).interval(Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> UpdateNotifier.builder(api).interval(Duration.ofSeconds(-1)));
        assertThrows(IllegalArgumentException.class,
                () -> UpdateNotifier.builder(api).initialDelay(Duration.ofSeconds(-1)));
    }
}
