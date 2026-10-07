package es.construk.sendmail.remotefs;

import es.construk.fs.*;
import es.construk.fs.config.RemoteConnection;
import es.construk.fs.model.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class RemoteContractsTest {
    @Test public void copiesOnceReopensSnapshotAndDeletesOnlyOwnedTemp() throws Exception {
        AtomicReference<Path> staged = new AtomicReference<>();
        AtomicInteger copies = new AtomicInteger();
        RemoteCopyClient copier = (source, destination, connection) -> {
            copies.incrementAndGet(); staged.set(Paths.get(destination)); Files.write(staged.get(), new byte[]{1, 2}); return true;
        };
        RemoteAttachmentSource source = new RemoteAttachmentSource(copier, "smb://server/share/informe-ñ.pdf", null, null);
        assertEquals("informe-ñ.pdf", source.getFilename()); assertEquals("application/octet-stream", source.getContentType());
        ExecutorService threads = Executors.newFixedThreadPool(4);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 4; i++) results.add(threads.submit(() -> { try (InputStream stream = source.openStream()) { return stream.read(); } }));
            for (Future<Integer> result : results) assertEquals(Integer.valueOf(1), result.get(2, TimeUnit.SECONDS));
            assertEquals(1, copies.get()); assertTrue(Files.exists(staged.get()));
        } finally { threads.shutdownNow(); source.close(); }
        assertFalse(Files.exists(staged.get())); source.close();
        assertThrows(IOException.class, source::openStream);
    }

    @Test public void failedPartialDownloadIsDeletedAndNeverReused() throws Exception {
        List<Path> destinations = new ArrayList<>();
        IOException expected = new IOException("network failure");
        RemoteCopyClient copier = (remote, destination, connection) -> {
            Path path = Paths.get(destination); destinations.add(path); Files.write(path, new byte[]{9});
            if (destinations.size() == 1) throw expected;
            return true;
        };
        try (RemoteAttachmentSource source = new RemoteAttachmentSource(copier, "\\\\server\\share\\file.txt", null, "text/plain")) {
            assertSame(expected, assertThrows(IOException.class, source::openStream));
            assertFalse(Files.exists(destinations.get(0)));
            try (InputStream stream = source.openStream()) { assertEquals(9, stream.read()); }
            assertEquals(2, destinations.size()); assertEquals("file.txt", source.getFilename()); assertEquals("text/plain", source.getContentType());
        }
        assertFalse(Files.exists(destinations.get(1)));
    }

    @Test public void falseMissingFileAndRuntimeFailuresAreCleanedUp() throws Exception {
        for (String mode : Arrays.asList("false", "missing", "runtime")) {
            AtomicReference<Path> staged = new AtomicReference<>();
            try (RemoteAttachmentSource source = new RemoteAttachmentSource((remote, destination, connection) -> {
                staged.set(Paths.get(destination));
                if ("missing".equals(mode)) Files.delete(staged.get());
                if ("runtime".equals(mode)) throw new IllegalStateException("failed");
                return !"false".equals(mode);
            }, "s3://bucket/file", null, null)) {
                if ("runtime".equals(mode)) assertThrows(IllegalStateException.class, source::openStream);
                else assertThrows(IOException.class, source::openStream);
                assertFalse(Files.exists(staged.get()));
            }
        }
    }

    @Test public void invalidInputsFailImmediatelyAndUnusedSourcesCloseWithoutDownloading() throws Exception {
        RemoteCopyClient copier = (r, d, c) -> { fail("must not download"); return false; };
        for (String path : Arrays.asList(null, "", " ", "smb://server/share/")) {
            assertThrows(IllegalArgumentException.class, () -> new RemoteAttachmentSource(copier, path, null, null));
        }
        assertThrows(IllegalArgumentException.class, () -> new RemoteAttachmentSource((RemoteCopyClient) null, "file", null, null));
        assertThrows(NullPointerException.class, () -> new RemoteFsCopyClient(null));
        RemoteAttachmentSource unused = new RemoteAttachmentSource(copier, "file", null, null);
        unused.close(); unused.close();
        assertThrows(IOException.class, unused::openStream);
        RemoteConnection connection = RemoteConnection.builder("smb").host("server").build();
        new RemoteAttachmentSource("smb://server/share/file", connection, null).close();
        new RemoteAttachmentSource(RemoteFsClient.builder().build(), "s3://bucket/file", null).close();
    }

    @Test public void adapterUsesCurrentConnectionsAndClosesEachSession() throws Exception {
        RemoteFsClient client = mock(RemoteFsClient.class);
        RemoteFsSession session = mock(RemoteFsSession.class);
        RemoteConnection connection = RemoteConnection.builder("smb").host("server").build();
        when(client.openSession(connection)).thenReturn(session);
        when(client.openSession()).thenReturn(session);
        when(session.download(eq("smb://server/share/file"), any(Path.class), any(TransferOptions.class)))
                .thenReturn(TransferResult.builder().status(OperationStatus.SUCCESS).build());
        RemoteFsCopyClient adapter = new RemoteFsCopyClient(client);
        assertTrue(adapter.copy("smb://server/share/file", "destination", connection));
        assertTrue(adapter.copy("smb://server/share/file", "destination", null));
        verify(session, times(2)).close(); verify(client, never()).close();
    }

    @Test public void failedSkippedAndCleanupResultsNeverBecomeEmptyAttachments() throws Exception {
        RemoteFsClient client = mock(RemoteFsClient.class); RemoteFsSession session = mock(RemoteFsSession.class);
        when(client.openSession()).thenReturn(session);
        IOException cause = new IOException("remote failed");
        TransferResult[] results = {null, TransferResult.builder().status(OperationStatus.FAILED).error(cause).build(),
                TransferResult.builder().status(OperationStatus.SKIPPED).build(),
                TransferResult.builder().status(OperationStatus.NO_OP).build(),
                TransferResult.builder().status(OperationStatus.SUCCESS).build()
                        .withCleanupError(new RemoteFsException("cleanup"))};
        for (TransferResult result : results) {
            when(session.download(anyString(), any(Path.class), any(TransferOptions.class))).thenReturn(result);
            assertThrows(IOException.class, () -> new RemoteFsCopyClient(client).copy("remote", "local", null));
        }
        verify(session, times(results.length)).close();
        when(client.openSession()).thenThrow(new RemoteFsConfigurationException("missing profile"));
        IOException failure = assertThrows(IOException.class, () -> new RemoteFsCopyClient(client).copy("remote", "local", null));
        assertTrue(failure.getCause() instanceof RemoteFsConfigurationException);
    }

    @Test public void adapterPreservesFailedSessionClose() {
        RemoteFsClient client = mock(RemoteFsClient.class); RemoteFsSession session = mock(RemoteFsSession.class);
        when(client.openSession()).thenReturn(session);
        when(session.download(anyString(), any(Path.class), any(TransferOptions.class)))
                .thenReturn(TransferResult.builder().status(OperationStatus.SUCCESS).build());
        doThrow(new RemoteFsException("close failed")).when(session).close();
        assertThrows(IOException.class, () -> new RemoteFsCopyClient(client).copy("remote", "local", null));
    }
}
