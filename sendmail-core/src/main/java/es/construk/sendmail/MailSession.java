package es.construk.sendmail;

/**
 * Sequence of sends that may share one server connection. A session is not
 * thread-safe: use one per thread and close it when done.
 */
@FunctionalInterface
public interface MailSession extends AutoCloseable {
    /**
     * Sends a request and returns the transport-level result.
     *
     * @param request email request to send
     * @return result of the send operation
     */
    EmailResult send(EmailRequest request);

    /** Releases the connection, if any. Failures are not reported because accepted mail stays accepted. */
    @Override
    default void close() { }
}
