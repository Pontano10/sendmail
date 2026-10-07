package es.construk.sendmail.remotefs;

import es.construk.fs.config.RemoteConnection;
import java.io.IOException;

/** Downloads a remote file to a caller-owned local destination. */
@FunctionalInterface
public interface RemoteCopyClient {
    /**
     * @param source absolute remote path
     * @param destination local file path
     * @param connection optional explicit connection; null uses the client's default
     * @return true only if the file was downloaded
     * @throws IOException if the download fails
     */
    boolean copy(String source, String destination, RemoteConnection connection) throws IOException;
}
