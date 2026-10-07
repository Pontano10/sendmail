package es.construk.sendmail;

/**
 * Low-level transport responsible for delivering EmailRequest objects.
 */
public interface MailTransport {
    /**
     * Sends a request and returns the transport-level result.
     *
     * @param request email request to send
     * @return result of the send operation
     */
    EmailResult send(EmailRequest request);
}
