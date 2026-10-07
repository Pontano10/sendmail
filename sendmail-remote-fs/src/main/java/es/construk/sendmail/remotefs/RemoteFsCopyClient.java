package es.construk.sendmail.remotefs;

import es.construk.fs.RemoteFsClient;
import es.construk.fs.RemoteFsException;
import es.construk.fs.RemoteFsSession;
import es.construk.fs.config.RemoteConnection;
import es.construk.fs.model.OperationStatus;
import es.construk.fs.model.TransferOptions;
import es.construk.fs.model.TransferResult;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.Objects;

/** Adapter for the current remote-fs connection/session API. */
public final class RemoteFsCopyClient implements RemoteCopyClient {
    private final RemoteFsClient remoteFs;

    /** Creates a client whose connections must be supplied to copy(). */
    public RemoteFsCopyClient() {
        this(RemoteFsClient.builder().build());
    }

    /** @param remoteFs caller-owned, configured remote filesystem client */
    public RemoteFsCopyClient(RemoteFsClient remoteFs) {
        this.remoteFs = Objects.requireNonNull(remoteFs, "remoteFs");
    }

    @Override
    public boolean copy(String source, String destination, RemoteConnection connection) throws IOException {
        try (RemoteFsSession session = connection == null
                ? remoteFs.openSession() : remoteFs.openSession(connection)) {
            TransferResult result = session.download(source, Paths.get(destination), TransferOptions.defaults());
            if (result == null || result.getStatus() != OperationStatus.SUCCESS) {
                throw new IOException("Remote download did not complete", result == null ? null : result.getError());
            }
            if (!result.getCleanupErrors().isEmpty()) {
                IOException failure = new IOException("Remote download cleanup failed");
                for (RemoteFsException error : result.getCleanupErrors()) failure.addSuppressed(error);
                throw failure;
            }
            return true;
        } catch (RemoteFsException failure) {
            throw new IOException("Remote download failed", failure);
        }
    }
}
