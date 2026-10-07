package es.construk.sendmail.spring;

import es.construk.sendmail.smtp.SmtpConfig;

/**
 * Provides SMTP configuration from custom sources (e.g., database).
 */
public interface SmtpConfigProvider {
    /**
     * Loads the SMTP configuration.
     *
     * @return SMTP config (must not be null)
     */
    SmtpConfig load();
}
