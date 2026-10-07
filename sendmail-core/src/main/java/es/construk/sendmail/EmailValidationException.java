package es.construk.sendmail;

/**
 * Exception thrown when an email request is invalid.
 */
public class EmailValidationException extends EmailException {
    private static final long serialVersionUID = 1L;

    /** @param message validation error
     * @param cause underlying validation failure */
    public EmailValidationException(String message, Throwable cause) {
        super(message, cause);
    }
    /**
     * Creates a validation exception with a message.
     *
     * @param message error message
     */
    public EmailValidationException(String message) {
        super(message);
    }
}
