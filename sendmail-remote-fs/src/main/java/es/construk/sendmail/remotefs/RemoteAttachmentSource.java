package es.construk.sendmail.remotefs;

import es.construk.fs.RemoteFsClient;
import es.construk.fs.config.RemoteConnection;
import es.construk.sendmail.attachment.AttachmentSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reopenable remote attachment with a lazily downloaded temporary snapshot.
 * The file is downloaded once and reused by every send, retry or batch request
 * that references this source; it is thread-safe. Transports never close it:
 * close it when no send needs it any more. close() is terminal and idempotent,
 * and deletes the snapshot.
 */
public final class RemoteAttachmentSource implements AttachmentSource {
    private final RemoteCopyClient copyClient;
    private final String remotePath;
    private final RemoteConnection connection;
    private final String contentType;
    private Path tempFile;
    private boolean closed;

    /** @param remotePath absolute remote file path
     * @param connection explicit remote connection
     * @param contentType optional MIME type */
    public RemoteAttachmentSource(String remotePath, RemoteConnection connection, String contentType) {
        this(new RemoteFsCopyClient(), remotePath, connection, contentType);
    }

    /** @param client configured filesystem client (retained, not closed)
     * @param remotePath absolute remote file path
     * @param contentType optional MIME type */
    public RemoteAttachmentSource(RemoteFsClient client, String remotePath, String contentType) {
        this(new RemoteFsCopyClient(client), remotePath, null, contentType);
    }

    /** @param copyClient download implementation
     * @param remotePath absolute remote file path
     * @param connection optional connection; null uses the client's default
     * @param contentType optional MIME type */
    public RemoteAttachmentSource(RemoteCopyClient copyClient, String remotePath,
                                  RemoteConnection connection, String contentType) {
        if (remotePath == null || remotePath.trim().isEmpty()) throw new IllegalArgumentException("remotePath is required");
        if (copyClient == null) throw new IllegalArgumentException("copyClient is required");
        String normalized = remotePath.replace('\\', '/');
        if (normalized.endsWith("/")) throw new IllegalArgumentException("remotePath must name a file");
        this.copyClient = copyClient;
        this.remotePath = remotePath;
        this.connection = connection;
        this.contentType = contentType;
    }

    @Override
    public String getFilename() {
        String normalized = remotePath.replace('\\', '/');
        return normalized.substring(normalized.lastIndexOf('/') + 1);
    }

    @Override
    public String getContentType() {
        return contentType == null ? "application/octet-stream" : contentType;
    }

    @Override
    public synchronized InputStream openStream() throws IOException {
        if (closed) throw new IOException("Remote attachment is closed");
        if (tempFile == null) {
            Path staged = Files.createTempFile("sendmail-remote-", ".tmp");
            try {
                if (!copyClient.copy(remotePath, staged.toString(), connection)) {
                    throw new IOException("Remote download did not complete");
                }
                if (!Files.isRegularFile(staged)) throw new IOException("Remote download produced no file");
                tempFile = staged;
            } catch (IOException | RuntimeException failure) {
                try { Files.deleteIfExists(staged); }
                catch (IOException cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        }
        return Files.newInputStream(tempFile);
    }

    @Override
    public synchronized void close() throws IOException {
        closed = true;
        if (tempFile != null) {
            Files.deleteIfExists(tempFile);
            tempFile = null;
        }
    }
}
