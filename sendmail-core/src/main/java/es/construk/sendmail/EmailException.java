package es.construk.sendmail;

/**
 * Base runtime exception for email errors.
 */
public class EmailException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    /**
     * Creates an exception with a message.
     *
     * @param message error message
     */
    public EmailException(String message) {
        super(message);
    }

    /**
     * Creates an exception with a message and cause.
     *
     * @param message error message
     * @param cause root cause
     */
    public EmailException(String message, Throwable cause) {
        super(message, cause);
    }
}
