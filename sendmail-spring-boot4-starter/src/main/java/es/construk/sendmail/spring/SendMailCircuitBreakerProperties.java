package es.construk.sendmail.spring;

/**
 * Spring Boot properties for the sendmail.circuit-breaker prefix. Unset values
 * keep the CircuitBreakerPolicy defaults: open after 5 consecutive failures,
 * for 30 s; enabled=false never opens the circuit.
 */
public class SendMailCircuitBreakerProperties {
    private Boolean enabled;
    private Integer failureThreshold;
    private Long openDurationMs;

    /** @return whether the circuit can open */
    public Boolean getEnabled() {
        return enabled;
    }

    /** @param enabled false never opens the circuit */
    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    /** @return consecutive failing attempts that open the circuit */
    public Integer getFailureThreshold() {
        return failureThreshold;
    }

    /** @param failureThreshold consecutive failing attempts that open the circuit, at least 1 */
    public void setFailureThreshold(Integer failureThreshold) {
        this.failureThreshold = failureThreshold;
    }

    /** @return time the circuit stays open, in milliseconds */
    public Long getOpenDurationMs() {
        return openDurationMs;
    }

    /** @param openDurationMs time the circuit stays open, in milliseconds */
    public void setOpenDurationMs(Long openDurationMs) {
        this.openDurationMs = openDurationMs;
    }
}
