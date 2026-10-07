package es.construk.sendmail.remotefs;

import es.construk.fs.config.RemoteConnection;

import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public class RemoteAttachmentSourceTest {

    @Test
    public void copyAndReadRemoteAttachment() throws Exception {
        File source = File.createTempFile("sendmail-remote-src-", ".txt");
        source.deleteOnExit();
        Files.write(source.toPath(), "hello".getBytes(StandardCharsets.UTF_8));

        RemoteCopyClient copyClient = new LocalCopyClient();
        RemoteAttachmentSource remote = new RemoteAttachmentSource(copyClient, source.getAbsolutePath(), null, "text/plain");

        Assert.assertEquals(source.getName(), remote.getFilename());

        try (InputStream inputStream = remote.openStream()) {
            byte[] data = readAll(inputStream);
            Assert.assertEquals("hello", new String(data, StandardCharsets.UTF_8));
        } finally {
            remote.close();
        }
    }

    private byte[] readAll(InputStream inputStream) throws IOException {
        byte[] buffer = new byte[1024];
        int read;
        java.io.ByteArrayOutputStream outputStream = new java.io.ByteArrayOutputStream();
        while ((read = inputStream.read(buffer)) != -1) {
            outputStream.write(buffer, 0, read);
        }
        return outputStream.toByteArray();
    }

    private static final class LocalCopyClient implements RemoteCopyClient {
        @Override
        public boolean copy(String source, String destination, RemoteConnection connection) throws IOException {
            try {
                Files.copy(new File(source).toPath(), new File(destination).toPath(), StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (IOException e) {
                throw e;
            }
        }
    }
}
