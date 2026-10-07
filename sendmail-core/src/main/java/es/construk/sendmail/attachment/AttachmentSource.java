package es.construk.sendmail.attachment;

import java.io.IOException;
import java.io.InputStream;

/**
 * Reopenable attachment content source. Each openStream() must return a fresh
 * stream at its beginning; JavaMail may open it more than once. The SMTP
 * transport closes the source after every attempted send, including failure.
 * Stateful sources must not be shared between concurrent sends.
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
