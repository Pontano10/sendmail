package es.construk.sendmail.attachment;

import java.io.File;

/**
 * Factory methods for common attachment sources.
 */
public final class AttachmentSources {
    private AttachmentSources() {
    }

    /**
     * Creates an attachment source from a file.
     *
     * @param file file to attach
     * @return attachment source
     */
    public static AttachmentSource fromFile(File file) {
        return new FileAttachmentSource(file, null);
    }

    /**
     * Creates an attachment source from a file with explicit content type.
     *
     * @param file file to attach
     * @param contentType MIME type
     * @return attachment source
     */
    public static AttachmentSource fromFile(File file, String contentType) {
        return new FileAttachmentSource(file, contentType);
    }

    /**
     * Creates an attachment source from a file path.
     *
     * @param path file path
     * @return attachment source
     */
    public static AttachmentSource fromPath(String path) {
        return new FileAttachmentSource(new File(path), null);
    }

    /**
     * Creates an attachment source from a file path with explicit content type.
     *
     * @param path file path
     * @param contentType MIME type
     * @return attachment source
     */
    public static AttachmentSource fromPath(String path, String contentType) {
        return new FileAttachmentSource(new File(path), contentType);
    }

    /**
     * Creates an attachment source from a byte array.
     *
     * @param data content bytes
     * @param filename filename to expose
     * @param contentType MIME type
     * @return attachment source
     */
    public static AttachmentSource fromBytes(byte[] data, String filename, String contentType) {
        return new ByteArrayAttachmentSource(data, filename, contentType);
    }

    /**
     * Creates an attachment source from a stream supplier.
     *
     * @param supplier stream supplier
     * @param filename filename to expose
     * @param contentType MIME type
     * @return attachment source
     */
    public static AttachmentSource fromStream(InputStreamSupplier supplier, String filename, String contentType) {
        return new InputStreamAttachmentSource(supplier, filename, contentType);
    }
}
