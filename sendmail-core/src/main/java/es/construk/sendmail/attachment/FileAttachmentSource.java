package es.construk.sendmail.attachment;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Attachment source backed by a local file.
 */
public final class FileAttachmentSource implements AttachmentSource {
    private final File file;
    private final String contentType;

    /**
     * Creates a file attachment source.
     *
     * @param file file to attach
     * @param contentType MIME type (optional)
     */
    public FileAttachmentSource(File file, String contentType) {
        if (file == null) {
            throw new IllegalArgumentException("file is required");
        }
        this.file = file;
        this.contentType = contentType;
    }

    /**
     * @return underlying file
     */
    public File getFile() {
        return file;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getFilename() {
        return file.getName();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getContentType() {
        return contentType != null ? contentType : "application/octet-stream";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public InputStream openStream() throws IOException {
        if (!file.isFile()) throw new IOException("Attachment must be a regular file");
        return new FileInputStream(file);
    }
}
