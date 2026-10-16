package es.construk.sendmail.attachment;

import java.io.IOException;
import java.io.InputStream;

/**
 * Reopenable attachment content source. Each openStream() must return a fresh
 * stream at its beginning; JavaMail may open it more than once, and retries
 * open it again. Transports never close sources: the creator closes a source
 * that holds resources once every send using it has finished. A source shared
 * by concurrent sends, as in a batch, must be thread-safe; the built-in ones are.
 */
public interface AttachmentSource extends AutoCloseable {
    /**
     * @return filename to display in the email
     */
    String getFilename();

    /**
     * @return content type (MIME) of the attachment
     */
    String getContentType();

    /**
     * Opens a new input stream for the attachment content.
     *
     * @return input stream
     * @throws IOException if the stream cannot be opened
     */
    InputStream openStream() throws IOException;

    /**
     * Releases any resources if needed.
     *
     * @throws IOException if the close fails
     */
    @Override
    default void close() throws IOException {
        // no-op
    }
}
