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

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Turns one-off update checks into a standing notification: check on a schedule, tell the
 * consumer once per version, and stay quiet the rest of the time.
 *
 * <h2>Why this is not just a loop around checkForUpdates()</h2>
 * <p>Everyone who wires that loop themselves ends up writing the same three things, and
 * usually gets the third one wrong:
 * <ul>
 *   <li><b>When to check.</b> Once at startup is too rarely; every few minutes is rude to the
 *       provider. An interval with a first check shortly after start is what nearly every
 *       plugin wants.</li>
 *   <li><b>Where to run.</b> The check blocks on network I/O, so it must not run on a server's
 *       main thread. That is the caller's executor, not this class's business.</li>
 *   <li><b>How often to say it.</b> A notifier that reports the same version every interval
 *       trains admins to ignore it. This fires once per version - and again only when a newer
 *       one appears, or after {@link #reset()}.</li>
 * </ul>
 *
 * <h2>Deliberately not tied to a platform</h2>
 * <p>There is no notion of a player, a permission or a chat message here, because this library
 * has no server API in it and that is worth keeping. The consumer is handed the version and
 * decides what to do - log it, message operators on join, post it somewhere. Scheduling is the
 * caller's too: hand it a {@link Executor} and call {@link #tick()} from whatever clock the
 * platform already has, rather than starting a thread nobody asked for.
 */
public final class UpdateNotifier {

    private final UpdaterAPI updater;
    private final Executor executor;
    private final Consumer<UpdateVersion> onUpdate;
    private final Runnable onUpToDate;
    private final long intervalMillis;
    private final long initialDelayMillis;

    /** Version already announced, so the same one is not reported twice. */
    private volatile String announced;
    private volatile long nextCheckAt;
    private volatile boolean checking;

    private UpdateNotifier(Builder b) {
        this.updater = b.updater;
        this.executor = b.executor;
        this.onUpdate = b.onUpdate;
        this.onUpToDate = b.onUpToDate;
        this.intervalMillis = b.interval.toMillis();
        this.initialDelayMillis = b.initialDelay.toMillis();
        this.nextCheckAt = System.currentTimeMillis() + initialDelayMillis;
    }

    public static Builder builder(UpdaterAPI updater) {
        return new Builder(updater);
    }

    /**
     * Runs a check if one is due. Cheap to call often - it compares two longs and returns.
     *
     * <p>Call it from whatever tick or timer the platform already provides. A check that is
     * still running does not start a second one, so a slow provider cannot pile up requests.
     *
     * @return true if a check was started by this call
     */
    public boolean tick() {
        long now = System.currentTimeMillis();
        if (now < nextCheckAt || checking) return false;
        checkNow();
        return true;
    }

    /** Runs a check immediately, regardless of the schedule. */
    public void checkNow() {
        if (checking) return;
        checking = true;
        nextCheckAt = System.currentTimeMillis() + intervalMillis;
        try {
            updater.checkForUpdatesAsync(executor, this::handle);
        } catch (RuntimeException e) {
            // A rejected execution - a shutting-down executor, say - must not leave the
            // notifier permanently mid-check and silent from then on.
            checking = false;
            updater.logger().log(Level.FINE, "Update check could not be scheduled", e);
        }
    }

    private void handle(UpdaterAPI.UpdateCheckResult result) {
        try {
            if (result != null && result.updateAvailable() && result.best() != null) {
                String version = result.best().versionNumber();
                // Once per version. Announcing the same one every interval is how a
                // notification becomes noise that gets filtered out.
                if (!version.equals(announced)) {
                    announced = version;
                    onUpdate.accept(result.best());
                }
            } else if (onUpToDate != null) {
                onUpToDate.run();
            }
        } catch (RuntimeException e) {
            // The consumer's callback is not allowed to break the schedule.
            updater.logger().log(Level.WARNING, "Update notification callback threw", e);
        } finally {
            checking = false;
        }
    }

    /** Milliseconds until the next scheduled check; 0 when one is due or running. */
    public long millisUntilNextCheck() {
        return Math.max(0L, nextCheckAt - System.currentTimeMillis());
    }

    /** Whether a check is in flight. */
    public boolean isChecking() {
        return checking;
    }

    /** The version last announced, or null if none has been. */
    public String lastAnnounced() {
        return announced;
    }

    /** Forgets what was announced, so the next check reports again even for the same version. */
    public void reset() {
        announced = null;
    }

    /** Puts the next check back to a full interval from now. */
    public void deferFullInterval() {
        nextCheckAt = System.currentTimeMillis() + intervalMillis;
    }

    public static final class Builder {

        private final UpdaterAPI updater;
        private Executor executor = Runnable::run;
        private Consumer<UpdateVersion> onUpdate = version -> { };
        private Runnable onUpToDate;
        private Duration interval = Duration.ofHours(6);
        private Duration initialDelay = Duration.ofSeconds(30);

        private Builder(UpdaterAPI updater) {
            this.updater = Objects.requireNonNull(updater, "updater");
        }

        /**
         * Where the blocking check runs. Defaults to the calling thread, which is only
         * sensible in a test - give it a real off-thread executor on a server.
         */
        public Builder executor(Executor executor) {
            this.executor = Objects.requireNonNull(executor, "executor");
            return this;
        }

        /** Called once per newly discovered version. */
        public Builder onUpdate(Consumer<UpdateVersion> onUpdate) {
            this.onUpdate = Objects.requireNonNull(onUpdate, "onUpdate");
            return this;
        }

        /** Optional: called after a check that found nothing newer. */
        public Builder onUpToDate(Runnable onUpToDate) {
            this.onUpToDate = onUpToDate;
            return this;
        }

        /** How long between checks. Must be positive; six hours by default. */
        public Builder interval(Duration interval) {
            if (interval == null || interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("interval must be positive, got " + interval);
            }
            this.interval = interval;
            return this;
        }

        /**
         * How long to wait before the first check. Zero is allowed and means "on the first
         * tick" - useful for a manual trigger, less so at startup, where a server has better
         * things to do than a network round trip.
         */
        public Builder initialDelay(Duration initialDelay) {
            if (initialDelay == null || initialDelay.isNegative()) {
                throw new IllegalArgumentException("initialDelay must not be negative, got " + initialDelay);
            }
            this.initialDelay = initialDelay;
            return this;
        }

        public UpdateNotifier build() {
            return new UpdateNotifier(this);
        }
    }
}
