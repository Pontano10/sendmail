package es.construk.sendmail;

/**
 * When {@link DefaultEmailClient} stops calling an SMTP server that keeps
 * failing. After {@code failureThreshold} consecutive attempts that fail at the
 * network level or with an SMTP 4xx reply, the circuit opens: for
 * {@code openDurationMs} every send returns at once with
 * {@link DefaultEmailClient#CIRCUIT_OPEN} instead of waiting for timeouts and
 * piling up retries. Then one trial attempt is let through; success closes the
 * circuit, another failure reopens it. Any reply showing the server is reachable
 * (success, or a 5xx rejection of one message) resets the count.
 */
public final class CircuitBreakerPolicy {
    private static final CircuitBreakerPolicy DEFAULTS = new Builder().build();
    private static final CircuitBreakerPolicy DISABLED = new Builder().enabled(false).build();

    private final boolean enabled;
    private final int failureThreshold;
    private final long openDurationMs;

    private CircuitBreakerPolicy(Builder builder) {
        this.enabled = builder.enabled;
        this.failureThreshold = builder.failureThreshold;
        this.openDurationMs = builder.openDurationMs;
    }

    /** @return the client default: open after 5 consecutive failures, for 30 s */
    public static CircuitBreakerPolicy defaults() {
        return DEFAULTS;
    }

    /** @return policy that never opens the circuit */
    public static CircuitBreakerPolicy disabled() {
        return DISABLED;
    }

    /** @return builder starting from {@link #defaults()} */
    public static Builder builder() {
        return new Builder();
    }

    /** @return whether the circuit can open at all */
    public boolean isEnabled() {
        return enabled;
    }

    /** @return consecutive failing attempts that open the circuit */
    public int getFailureThreshold() {
        return failureThreshold;
    }

    /** @return how long the circuit stays open before a trial attempt, in milliseconds */
    public long getOpenDurationMs() {
        return openDurationMs;
    }

    /** Builder for CircuitBreakerPolicy. */
    public static final class Builder {
        private boolean enabled = true;
        private int failureThreshold = 5;
        private long openDurationMs = 30000;

        private Builder() { }

        /** @param enabled false never opens the circuit
         * @return this builder */
        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        /** @param failureThreshold consecutive failing attempts that open the circuit, at least 1
         * @return this builder */
        public Builder failureThreshold(int failureThreshold) {
            this.failureThreshold = failureThreshold;
            return this;
        }

        /** @param openDurationMs time the circuit stays open, at least 1 ms
         * @return this builder */
        public Builder openDurationMs(long openDurationMs) {
            this.openDurationMs = openDurationMs;
            return this;
        }

        /** @return immutable policy */
        public CircuitBreakerPolicy build() {
            if (failureThreshold < 1) {
                throw new IllegalArgumentException("Circuit breaker failureThreshold must be at least 1");
            }
            if (openDurationMs < 1) {
                throw new IllegalArgumentException("Circuit breaker openDurationMs must be at least 1");
            }
            return new CircuitBreakerPolicy(this);
        }
    }
}
