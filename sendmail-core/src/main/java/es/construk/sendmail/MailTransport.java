package es.construk.sendmail;

/**
 * Low-level transport responsible for delivering EmailRequest objects.
 * Implementations must be thread-safe; attachment sources are never closed by the transport.
 */
public interface MailTransport {
    /**
     * Sends a request over its own connection and returns the transport-level result.
     *
     * @param request email request to send
     * @return result of the send operation
     */
    EmailResult send(EmailRequest request);

    /**
     * Opens a session for several sequential sends. Transports that can reuse a
     * connection override this; the default sends each request independently.
     *
     * @return new session owned by the caller
     */
    default MailSession openSession() {
        return this::send;
    }
}
