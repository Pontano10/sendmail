package es.construk.sendmail.attachment;

import java.io.IOException;
import java.io.InputStream;

/**
 * Attachment source backed by an InputStream supplier.
 */
public final class InputStreamAttachmentSource implements AttachmentSource {
    private final InputStreamSupplier supplier;
    private final String filename;
    private final String contentType;

    /**
     * Creates an attachment source using a stream supplier.
     *
     * @param supplier stream supplier
     * @param filename filename to expose
     * @param contentType MIME type (defaults to application/octet-stream)
     */
    public InputStreamAttachmentSource(InputStreamSupplier supplier, String filename, String contentType) {
        if (supplier == null) {
            throw new IllegalArgumentException("supplier is required");
        }
        this.supplier = supplier;
        this.filename = filename == null ? "attachment" : filename;
        this.contentType = contentType == null ? "application/octet-stream" : contentType;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getFilename() {
        return filename;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getContentType() {
        return contentType;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public InputStream openStream() throws IOException {
        InputStream stream = supplier.openStream();
        if (stream == null) throw new IOException("Attachment supplier returned null stream");
        return stream;
    }
}
