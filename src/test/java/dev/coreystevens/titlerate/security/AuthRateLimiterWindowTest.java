package dev.coreystevens.titlerate.security;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The sliding window itself, driven through the package-private constructor so
 * the clock can be advanced.
 *
 * The eviction sweep had never run in any test: it fires on every 256th call
 * and nothing made 256. Without it the map keeps an entry per source address
 * for the life of the process, which is what a caller rotating addresses turns
 * into a memory leak.
 */
class AuthRateLimiterWindowTest {

    private static final int SWEEP_EVERY = 256;

    private final AtomicLong now = new AtomicLong(0);

    private AuthRateLimiter limiter(int limit, Duration window) {
        return new AuthRateLimiter(limit, limit, window, window, now::get);
    }

    private void advance(Duration by) {
        now.addAndGet(by.toNanos());
    }

    @Test
    void aHitOlderThanTheWindowStopsCounting() {
        var limiter = limiter(2, Duration.ofMinutes(1));

        assertThat(limiter.allowLogin("1.2.3.4")).isTrue();
        assertThat(limiter.allowLogin("1.2.3.4")).isTrue();
        // Third inside the window is over the ceiling.
        assertThat(limiter.allowLogin("1.2.3.4")).isFalse();

        advance(Duration.ofMinutes(2));

        // Sliding, not fixed: once the old hits age out the caller recovers
        // without an operator clearing anything.
        assertThat(limiter.allowLogin("1.2.3.4")).isTrue();
    }

    @Test
    void aRejectionRecordsNothingSoARetryLoopCanStillRecover() {
        var limiter = limiter(1, Duration.ofMinutes(1));

        assertThat(limiter.allowLogin("1.2.3.4")).isTrue();
        advance(Duration.ofSeconds(30));
        assertThat(limiter.allowLogin("1.2.3.4")).isFalse();
        // Hammering during the window must not push the window forward.
        for (int i = 0; i < 10; i++) {
            limiter.allowLogin("1.2.3.4");
        }

        advance(Duration.ofSeconds(31));

        // The only hit on record is the first one, so 61s after it the caller
        // is clear. If a rejection recorded, this would still be refused.
        assertThat(limiter.allowLogin("1.2.3.4")).isTrue();
    }

    @Test
    void theSweepEvictsAnAddressThatWentQuiet() {
        var limiter = limiter(50, Duration.ofMinutes(1));

        limiter.allowLogin("went-quiet");
        advance(Duration.ofMinutes(2));

        // Drive a different address past the sweep threshold. The quiet one is
        // now older than the window and nothing will ask about it again.
        for (int i = 0; i < SWEEP_EVERY; i++) {
            limiter.allowLogin("still-talking");
        }

        assertThat(trackedAddresses(limiter)).doesNotContain("went-quiet");
        assertThat(trackedAddresses(limiter)).contains("still-talking");
    }

    @Test
    void theSweepKeepsAnAddressStillInsideItsWindow() {
        var limiter = limiter(500, Duration.ofHours(1));

        limiter.allowLogin("recent");
        for (int i = 0; i < SWEEP_EVERY; i++) {
            limiter.allowLogin("busy");
        }

        // Evicting a live window would hand a caller its budget back early,
        // which is the failure the other direction.
        assertThat(trackedAddresses(limiter)).contains("recent", "busy");
    }

    @Test
    void aZeroCeilingStoresAnEmptyWindowAndTheSweepRemovesIt() {
        var limiter = limiter(0, Duration.ofMinutes(1));

        // limit 0 refuses everything and records an empty list for the caller,
        // which is the only way an empty entry gets into the map.
        assertThat(limiter.allowLogin("blocked")).isFalse();
        assertThat(trackedAddresses(limiter)).contains("blocked");

        // Driven by a second address on purpose. Sweeping on the blocked
        // address's own call removes its entry and the same call puts it
        // straight back, so the eviction is only observable from outside when
        // someone else trips the sweep.
        for (int i = 0; i < SWEEP_EVERY; i++) {
            limiter.allowLogin("someone-else");
        }

        // The isEmpty half of the sweep predicate: an entry with no hits is
        // not evidence of recent traffic, so it goes.
        assertThat(trackedAddresses(limiter)).doesNotContain("blocked");
    }

    @Test
    void resetClearsBothWindowsIndependentlyOfTheClock() {
        var limiter = limiter(1, Duration.ofHours(1));

        assertThat(limiter.allowRegister("a")).isTrue();
        assertThat(limiter.allowRegister("a")).isFalse();

        limiter.reset();

        // The operator escape hatch for a bad lockout, which must not need an
        // hour to take effect.
        assertThat(limiter.allowRegister("a")).isTrue();
    }

    @Test
    void theTwoWindowsDoNotShareBudget() {
        var limiter = limiter(1, Duration.ofHours(1));

        assertThat(limiter.allowLogin("a")).isTrue();
        assertThat(limiter.allowLogin("a")).isFalse();

        // Register writes a row and login costs a BCrypt verification, so a
        // flood of one must not spend the other's ceiling.
        assertThat(limiter.allowRegister("a")).isTrue();
    }

    /** Reads the login window's key set without widening the production API. */
    @SuppressWarnings("unchecked")
    private static java.util.Set<String> trackedAddresses(AuthRateLimiter limiter) {
        try {
            var windowField = AuthRateLimiter.class.getDeclaredField("login");
            windowField.setAccessible(true);
            var window = windowField.get(limiter);
            var hitsField = window.getClass().getDeclaredField("hits");
            hitsField.setAccessible(true);
            return ((java.util.Map<String, ?>) hitsField.get(window)).keySet();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("the window's hits map moved", e);
        }
    }
}
