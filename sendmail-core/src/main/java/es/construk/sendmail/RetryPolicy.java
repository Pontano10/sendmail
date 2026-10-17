package es.construk.sendmail;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * Retry rules applied by {@link DefaultEmailClient} to each request. The client
 * uses {@link #defaults()} unless told otherwise: three attempts, waiting
 * about 1 s and then 2 s (each wait varies by up to 20 % so that clients do not
 * retry in lockstep). Only failures where the server certainly did not accept
 * the message are retried: SMTP 4xx replies and refused connections.
 */
public final class RetryPolicy {
    /** Upper bound for {@link Builder#maxAttempts(int)}. */
    public static final int MAX_ATTEMPTS = 10;
    private static final RetryPolicy DEFAULTS = new Builder().build();
    private static final RetryPolicy NONE = new Builder().maxAttempts(1).build();

    private final int maxAttempts;
    private final long initialBackoffMs;
    private final long maxBackoffMs;
    private final double multiplier;
    private final double jitter;
    private final Predicate<EmailResult> retryOn;

    private RetryPolicy(Builder builder) {
        this.maxAttempts = builder.maxAttempts;
        this.initialBackoffMs = builder.initialBackoffMs;
        this.maxBackoffMs = builder.maxBackoffMs;
        this.multiplier = builder.multiplier;
        this.jitter = builder.jitter;
        this.retryOn = builder.retryOn;
    }

    /** @return the client default: three attempts, 1 s initial backoff doubling up to 30 s */
    public static RetryPolicy defaults() {
        return DEFAULTS;
    }

    /** @return policy that sends each request once */
    public static RetryPolicy none() {
        return NONE;
    }

    /** @return builder starting from {@link #defaults()} */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Default retry condition: a failed send with an SMTP 4xx status, or one
     * whose cause chain contains a {@link java.net.ConnectException}.
     *
     * @param result send result
     * @return true when the failure is transient and the message was not accepted
     */
    public static boolean isTransientFailure(EmailResult result) {
        if (result == null || result.isSuccess()) return false;
        if (result.getStatusCode() >= 400 && result.getStatusCode() < 500) return true;
        // Bounded walk: cause chains can be cyclic.
        Throwable cause = result.getCause();
        for (int depth = 0; cause != null && depth < 32; depth++, cause = cause.getCause()) {
            if (cause instanceof java.net.ConnectException) return true;
        }
        return false;
    }

    /** @return total attempts per request, including the first */
    public int getMaxAttempts() {
        return maxAttempts;
    }

    /**
     * @param result result of the latest attempt
     * @return true when the condition allows another attempt
     */
    public boolean shouldRetry(EmailResult result) {
        return result != null && !result.isSuccess() && retryOn.test(result);
    }

    /**
     * @param retry 1 for the wait before the second attempt, 2 before the third, ...
     * @return wait in milliseconds, capped at the maximum backoff
     */
    public long backoffMs(int retry) {
        double delay = initialBackoffMs * Math.pow(multiplier, Math.max(0, retry - 1));
        return (long) Math.min(delay, maxBackoffMs);
    }

    /** @return fraction (0 to 1) by which each wait may vary around {@link #backoffMs(int)} */
    public double getJitter() {
        return jitter;
    }

    /**
     * @param retry 1 for the wait before the second attempt, 2 before the third, ...
     * @param random uniform value in [0, 1), for example from {@code ThreadLocalRandom}
     * @return {@link #backoffMs(int)} varied by up to {@link #getJitter()} in either
     *         direction, never above the maximum backoff
     */
    public long delayMs(int retry, double random) {
        double varied = backoffMs(retry) * (1.0 + jitter * (2.0 * random - 1.0));
        return (long) Math.max(0.0, Math.min(varied, maxBackoffMs));
    }

    /** Builder for RetryPolicy. */
    public static final class Builder {
        private int maxAttempts = 3;
        private long initialBackoffMs = 1000;
        private long maxBackoffMs = 30000;
        private double multiplier = 2.0;
        private double jitter = 0.2;
        private Predicate<EmailResult> retryOn = RetryPolicy::isTransientFailure;

        private Builder() { }

        /** @param maxAttempts total attempts, 1 to 10
         * @return this builder */
        public Builder maxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
            return this;
        }

        /** @param initialBackoffMs wait before the first retry, zero or more
         * @return this builder */
        public Builder initialBackoffMs(long initialBackoffMs) {
            this.initialBackoffMs = initialBackoffMs;
            return this;
        }

        /** @param maxBackoffMs upper bound for any wait
         * @return this builder */
        public Builder maxBackoffMs(long maxBackoffMs) {
            this.maxBackoffMs = maxBackoffMs;
            return this;
        }

        /** @param multiplier growth factor between waits, at least 1
         * @return this builder */
        public Builder multiplier(double multiplier) {
            this.multiplier = multiplier;
            return this;
        }

        /** @param jitter fraction (0 to 1) by which each wait may vary; 0 makes waits exact
         * @return this builder */
        public Builder jitter(double jitter) {
            this.jitter = jitter;
            return this;
        }

        /**
         * Replaces the retry condition. Retrying failures that may have been
         * accepted, such as read timeouts, can deliver duplicates.
         *
         * @param retryOn condition evaluated on failed results
         * @return this builder
         */
        public Builder retryOn(Predicate<EmailResult> retryOn) {
            this.retryOn = Objects.requireNonNull(retryOn, "retryOn");
            return this;
        }

        /** @return immutable policy */
        public RetryPolicy build() {
            if (maxAttempts < 1 || maxAttempts > MAX_ATTEMPTS) {
                throw new IllegalArgumentException("Retry maxAttempts must be between 1 and " + MAX_ATTEMPTS);
            }
            if (initialBackoffMs < 0 || maxBackoffMs < initialBackoffMs) {
                throw new IllegalArgumentException("Retry backoff must satisfy 0 <= initial <= max");
            }
            if (!(multiplier >= 1.0) || Double.isInfinite(multiplier)) {
                throw new IllegalArgumentException("Retry multiplier must be a finite value of at least 1");
            }
            if (!(jitter >= 0.0 && jitter <= 1.0)) {
                throw new IllegalArgumentException("Retry jitter must be between 0 and 1");
            }
            return new RetryPolicy(this);
        }
    }
}
