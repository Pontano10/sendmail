package es.construk.sendmail.remotefs;

import es.construk.fs.RemoteFsClient;
import es.construk.fs.RemoteFsSession;
import es.construk.fs.auth.BasicAuth;
import es.construk.fs.config.RemoteConnection;
import es.construk.fs.config.RemoteFsConfig;
import es.construk.fs.model.DeleteOptions;
import es.construk.fs.model.TransferOptions;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RemoteFsCopyClientIT {
    private static final String USER = "sendmail";
    private static final String PASSWORD = "sendmail-test-password";
    private static final SftpSandbox SFTP = new SftpSandbox();

    @BeforeClass
    public static void startSftp() throws Exception {
        SFTP.start();
    }

    @AfterClass
    public static void stopSftp() throws Exception {
        SFTP.close();
    }

    @Test
    public void downloadsAndCachesAttachmentThroughRealSftpProvider() throws Exception {
        byte[] payload = new byte[65539];
        new Random(20261023L).nextBytes(payload);
        Path upload = Files.createTempFile("sendmail-sftp-source-", ".bin");
        Files.write(upload, payload);
        try {
            String filename = "attachment-" + UUID.randomUUID() + ".bin";
            String remotePath = "/upload/" + filename;

            RemoteConnection connection = RemoteConnection.builder("sftp")
                    .host(SFTP.getHost())
                    .port(SFTP.getPort())
                    .credential(BasicAuth.of(USER, PASSWORD))
                    .setting("strict-host-key-checking", "true")
                    .setting("known-hosts", SFTP.getKnownHostsFile().toString())
                    .build();
            RemoteFsConfig config = RemoteFsConfig.builder()
                    .loadClasspathProperties(false)
                    .loadEnvironment(false)
                    .loadSystemProperties(false)
                    .build();

            try (RemoteFsClient client = RemoteFsClient.builder()
                    .config(config)
                    .defaultConnection(connection)
                    .build();
                 RemoteFsSession session = client.openSession()) {
                es.construk.fs.model.TransferResult uploadResult =
                        session.upload(upload, remotePath, TransferOptions.defaults());
                assertTrue("SFTP upload failed: status=" + uploadResult.getStatus()
                                + ", code=" + uploadResult.getErrorCode()
                                + ", error=" + uploadResult.getError(),
                        uploadResult.isSuccess());

                try (RemoteAttachmentSource attachment =
                             new RemoteAttachmentSource(client, remotePath, "application/octet-stream")) {
                    assertEquals(filename, attachment.getFilename());
                    assertEquals("application/octet-stream", attachment.getContentType());
                    try (InputStream stream = attachment.openStream()) {
                        assertArrayEquals(payload, readAll(stream));
                    }

                    assertTrue("SFTP source cleanup failed",
                            session.delete(remotePath, DeleteOptions.defaults()).isSuccess());
                    assertFalse("SFTP source should have been removed", session.fileExists(remotePath));

                    try (InputStream stream = attachment.openStream()) {
                        assertArrayEquals(payload, readAll(stream));
                    }
                }
            }
        } finally {
            Files.deleteIfExists(upload);
        }
    }

    private static byte[] readAll(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }
}
