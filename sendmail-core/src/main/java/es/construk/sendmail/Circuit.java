package es.construk.sendmail;

import es.construk.sendmail.internal.LocalFailure;
import java.util.function.LongSupplier;

/** Mutable circuit-breaker state of one client; see {@link CircuitBreakerPolicy}. */
final class Circuit {
    private final CircuitBreakerPolicy policy;
    private final LongSupplier nanoClock;
    private int consecutiveFailures;
    private boolean open;
    private long openedAtNanos;
    private boolean trialInFlight;

    Circuit(CircuitBreakerPolicy policy) {
        this(policy, System::nanoTime);
    }

    Circuit(CircuitBreakerPolicy policy, LongSupplier nanoClock) {
        this.policy = policy;
        this.nanoClock = nanoClock;
    }

    /** @return false while the circuit is open; one caller gets the trial attempt afterwards */
    synchronized boolean allowAttempt() {
        if (!policy.isEnabled() || !open) {
            return true;
        }
        long elapsedMs = (nanoClock.getAsLong() - openedAtNanos) / 1_000_000L;
        if (elapsedMs < policy.getOpenDurationMs() || trialInFlight) {
            return false;
        }
        trialInFlight = true;
        return true;
    }

    synchronized void record(EmailResult result) {
        if (!policy.isEnabled()) {
            return;
        }
        if (isLocalFailure(result)) {
            // The server was never contacted: neither evidence of health nor of failure.
            // A trial that failed locally must not close the circuit; allow another trial.
            trialInFlight = false;
            return;
        }
        if (!isServerFailure(result)) {
            consecutiveFailures = 0;
            open = false;
            trialInFlight = false;
            return;
        }
        consecutiveFailures++;
        if (trialInFlight || consecutiveFailures >= policy.getFailureThreshold()) {
            open = true;
            openedAtNanos = nanoClock.getAsLong();
            trialInFlight = false;
        }
    }

    /** Frees the trial slot when the trial attempt ended without a result to record. */
    synchronized void abandonTrial() {
        trialInFlight = false;
    }

    synchronized boolean isOpen() {
        return open;
    }

    /** SMTP 4xx replies and network errors (an IOException anywhere in the cause chain),
     * except failures the transport marked as {@link LocalFailure}. */
    static boolean isLocalFailure(EmailResult result) {
        if (result == null || result.isSuccess()) {
            return false;
        }
        Throwable cause = result.getCause();
        for (int depth = 0; cause != null && depth < 32; depth++, cause = cause.getCause()) {
            if (cause instanceof LocalFailure) {
                return true;
            }
        }
        return false;
    }

    static boolean isServerFailure(EmailResult result) {
        if (result == null || result.isSuccess()) {
            return false;
        }
        boolean networkError = false;
        Throwable cause = result.getCause();
        for (int depth = 0; cause != null && depth < 32; depth++, cause = cause.getCause()) {
            if (cause instanceof LocalFailure) {
                return false;
            }
            networkError |= cause instanceof java.io.IOException;
        }
        return networkError || RetryPolicy.isTransientFailure(result);
    }
}
