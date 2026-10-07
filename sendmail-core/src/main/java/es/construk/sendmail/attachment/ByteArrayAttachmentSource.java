package es.construk.sendmail.attachment;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

/**
 * Attachment source backed by an in-memory byte array.
 */
public final class ByteArrayAttachmentSource implements AttachmentSource {
    private final byte[] data;
    private final String filename;
    private final String contentType;

    /**
     * Creates a new byte array attachment source.
     *
     * @param data attachment content
     * @param filename filename to expose
     * @param contentType MIME type (defaults to application/octet-stream)
     */
    public ByteArrayAttachmentSource(byte[] data, String filename, String contentType) {
        if (data == null) {
            throw new IllegalArgumentException("data is required");
        }
        this.data = data.clone();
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
    public InputStream openStream() {
        return new ByteArrayInputStream(data);
    }
}
