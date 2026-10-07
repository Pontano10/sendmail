package es.construk.sendmail;

/**
 * Options controlling batch sending behavior.
 */
public final class BatchOptions {
    /** Maximum number of parallel blocking SMTP workers in one batch. */
    public static final int MAX_PARALLELISM = 64;
    private final int parallelism;
    private final boolean failFast;

    private BatchOptions(int parallelism, boolean failFast) {
        this.parallelism = parallelism;
        this.failFast = failFast;
    }

    /**
     * Creates default options using up to eight workers and failFast=false.
     *
     * @return default batch options
     */
    public static BatchOptions defaults() {
        int cores = Runtime.getRuntime().availableProcessors();
        return new BatchOptions(Math.max(1, Math.min(8, cores)), false);
    }

    /**
     * Creates a new builder for batch options.
     *
     * @return builder instance
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return number of parallel workers
     */
    public int getParallelism() {
        return parallelism;
    }

    /**
     * @return whether to abort remaining sends on first failure
     */
    public boolean isFailFast() {
        return failFast;
    }

    /**
     * Builder for BatchOptions.
     */
    public static final class Builder {
        private int parallelism = BatchOptions.defaults().parallelism;
        private boolean failFast;

        /**
         * Sets the number of parallel workers.
         *
         * @param parallelism worker count, at most 64 (zero or negative is normalized to 1)
         * @return this builder
         */
        public Builder parallelism(int parallelism) {
            this.parallelism = parallelism;
            return this;
        }

        /**
         * Sets whether to abort remaining sends on first failure.
         *
         * @param failFast true to stop on first failure
         * @return this builder
         */
        public Builder failFast(boolean failFast) {
            this.failFast = failFast;
            return this;
        }

        /**
         * Builds immutable BatchOptions.
         *
         * @return batch options
         */
        public BatchOptions build() {
            if (parallelism > MAX_PARALLELISM) {
                throw new IllegalArgumentException("Batch parallelism cannot exceed " + MAX_PARALLELISM);
            }
            int normalized = parallelism <= 0 ? 1 : parallelism;
            return new BatchOptions(normalized, failFast);
        }
    }
}
