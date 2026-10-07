package es.construk.sendmail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Result of an email send operation.
 */
public final class EmailResult {
    private final boolean success;
    private final int statusCode;
    private final String messageId;
    private final String serverResponse;
    private final String errorMessage;
    private final Throwable cause;
    private final List<Throwable> cleanupErrors;

    private EmailResult(boolean success, int statusCode, String messageId, String serverResponse, String errorMessage) {
        this(success, statusCode, messageId, serverResponse, errorMessage, null, Collections.emptyList());
    }

    private EmailResult(boolean success, int statusCode, String messageId, String serverResponse,
                        String errorMessage, Throwable cause, List<Throwable> cleanupErrors) {
        this.success = success;
        this.statusCode = statusCode;
        this.messageId = messageId;
        this.serverResponse = serverResponse;
        this.errorMessage = errorMessage;
        this.cause = cause;
        this.cleanupErrors = cleanupErrors;
    }

    /**
     * Creates a success result with status code, message ID and server response.
     *
     * @param statusCode SMTP status code
     * @param messageId message ID if available
     * @param serverResponse raw server response if available
     * @return success result
     */
    public static EmailResult success(int statusCode, String messageId, String serverResponse) {
        return new EmailResult(true, statusCode, messageId, serverResponse, null);
    }

    /**
     * Creates a success result with message ID and server response.
     *
     * @param messageId message ID if available
     * @param serverResponse raw server response if available
     * @return success result
     */
    public static EmailResult success(String messageId, String serverResponse) {
        return success(0, messageId, serverResponse);
    }

    /**
     * Creates a failure result with an error message.
     *
     * @param errorMessage error message
     * @return failure result
     */
    public static EmailResult failure(String errorMessage) {
        return new EmailResult(false, 0, null, null, errorMessage);
    }

    /**
     * Retains the operational cause for callers without losing its stack trace.
     * @param errorMessage failure description
     * @param cause original failure
     * @return failure result
     */
    public static EmailResult failure(String errorMessage, Throwable cause) {
        return failure(0, errorMessage, cause);
    }

    /** @param statusCode SMTP status if available
     * @param errorMessage failure description
     * @param cause original failure
     * @return failure result */
    public static EmailResult failure(int statusCode, String errorMessage, Throwable cause) {
        return new EmailResult(false, statusCode, null, null, errorMessage, cause, Collections.emptyList());
    }

    /**
     * Adds cleanup diagnostics without changing whether SMTP accepted the message.
     * @param failure resource cleanup failure
     * @return new result retaining the original outcome
     */
    public EmailResult withCleanupError(Throwable failure) {
        List<Throwable> errors = new ArrayList<>(cleanupErrors);
        errors.add(java.util.Objects.requireNonNull(failure, "failure"));
        return new EmailResult(success, statusCode, messageId, serverResponse, errorMessage,
                cause, Collections.unmodifiableList(errors));
    }

    /** @return original operational failure, if available */
    public Throwable getCause() { return cause; }

    /** @return immutable cleanup diagnostics, independent of SMTP acceptance */
    public List<Throwable> getCleanupErrors() { return cleanupErrors; }

    /**
     * Creates a failure result with status code and error message.
     *
     * @param statusCode SMTP status code if known
     * @param errorMessage error message
     * @return failure result
     */
    public static EmailResult failure(int statusCode, String errorMessage) {
        return new EmailResult(false, statusCode, null, null, errorMessage);
    }

    /**
     * @return true if the email was accepted by the server
     */
    public boolean isSuccess() {
        return success;
    }

    /**
     * @return SMTP status code or 0 if unknown
     */
    public int getStatusCode() {
        return statusCode;
    }

    /**
     * @return message ID or null if unavailable
     */
    public String getMessageId() {
        return messageId;
    }

    /**
     * @return raw server response or null if unavailable
     */
    public String getServerResponse() {
        return serverResponse;
    }

    /**
     * @return error message or null if success
     */
    public String getErrorMessage() {
        return errorMessage;
    }
}
