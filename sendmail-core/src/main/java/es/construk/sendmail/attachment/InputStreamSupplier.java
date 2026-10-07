package es.construk.sendmail.attachment;

import java.io.IOException;
import java.io.InputStream;

/**
 * Supplier for input streams used by stream-based attachments.
 */
@FunctionalInterface
public interface InputStreamSupplier {
    /**
     * Opens a new input stream for the attachment content.
     *
     * @return input stream
     * @throws IOException if stream creation fails
     */
    InputStream openStream() throws IOException;
}
