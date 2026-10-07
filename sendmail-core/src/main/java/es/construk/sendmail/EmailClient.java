package es.construk.sendmail;

import java.util.List;
import java.util.concurrent.CompletionStage;

/**
 * High-level client for sending email requests.
 */
public interface EmailClient extends AutoCloseable {
    /** Releases client-owned resources. Custom implementations may have nothing to close. */
    @Override
    default void close() { }
    /**
     * Sends a single email request synchronously.
     *
     * @param request email request to send
     * @return result of the send operation
     */
    EmailResult send(EmailRequest request);

    /**
     * Sends a single email request asynchronously.
     *
     * @param request email request to send
     * @return completion stage with the result
     */
    CompletionStage<EmailResult> sendAsync(EmailRequest request);

    /**
     * Sends multiple email requests, optionally in parallel.
     *
     * @param requests list of requests to send
     * @param options batch execution options (parallelism, failFast)
     * @return results in the same order as the input list
     */
    List<EmailResult> sendBatch(List<EmailRequest> requests, BatchOptions options);
}
