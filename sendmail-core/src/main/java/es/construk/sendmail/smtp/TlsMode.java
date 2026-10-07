package es.construk.sendmail.smtp;

/**
 * TLS mode for SMTP connections.
 */
public enum TlsMode {
    /**
     * No TLS.
     */
    NONE,
    /**
     * STARTTLS upgrade.
     */
    STARTTLS,
    /**
     * Implicit TLS (SMTPS).
     */
    SSL
}
