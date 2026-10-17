package es.construk.sendmail.spring;

/**
 * Spring Boot properties for the sendmail.retry prefix. Unset values keep the
 * RetryPolicy defaults (three attempts); max-attempts=1 disables retries.
 */
public class SendMailRetryProperties {
    private Integer maxAttempts;
    private Long initialBackoffMs;
    private Long maxBackoffMs;
    private Double multiplier;
    private Double jitter;

    /** @return total attempts per request, including the first */
    public Integer getMaxAttempts() {
        return maxAttempts;
    }

    /** @param maxAttempts total attempts per request, 1 to 10 */
    public void setMaxAttempts(Integer maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    /** @return wait before the first retry in milliseconds */
    public Long getInitialBackoffMs() {
        return initialBackoffMs;
    }

    /** @param initialBackoffMs wait before the first retry in milliseconds */
    public void setInitialBackoffMs(Long initialBackoffMs) {
        this.initialBackoffMs = initialBackoffMs;
    }

    /** @return upper bound for any wait in milliseconds */
    public Long getMaxBackoffMs() {
        return maxBackoffMs;
    }

    /** @param maxBackoffMs upper bound for any wait in milliseconds */
    public void setMaxBackoffMs(Long maxBackoffMs) {
        this.maxBackoffMs = maxBackoffMs;
    }

    /** @return growth factor between waits */
    public Double getMultiplier() {
        return multiplier;
    }

    /** @param multiplier growth factor between waits, at least 1 */
    public void setMultiplier(Double multiplier) {
        this.multiplier = multiplier;
    }

    /** @return fraction (0 to 1) by which each wait may vary */
    public Double getJitter() {
        return jitter;
    }

    /** @param jitter fraction (0 to 1) by which each wait may vary; 0 makes waits exact */
    public void setJitter(Double jitter) {
        this.jitter = jitter;
    }
}
