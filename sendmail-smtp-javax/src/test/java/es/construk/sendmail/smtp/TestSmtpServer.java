package es.construk.sendmail.smtp;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

class TestSmtpServer implements AutoCloseable {
    private final ServerSocket serverSocket;
    private final Thread thread;
    private final CountDownLatch messageLatch = new CountDownLatch(1);
    private volatile String lastMessage;

    private TestSmtpServer(ServerSocket serverSocket) {
        this.serverSocket = serverSocket;
        this.thread = new Thread(this::run, "test-smtp-server");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    static TestSmtpServer start() throws IOException {
        ServerSocket serverSocket = new ServerSocket(0);
        return new TestSmtpServer(serverSocket);
    }

    int getPort() {
        return serverSocket.getLocalPort();
    }

    String awaitMessage(long timeoutMs) throws InterruptedException {
        messageLatch.await(timeoutMs, TimeUnit.MILLISECONDS);
        return lastMessage;
    }

    private void run() {
        try (Socket socket = serverSocket.accept();
             BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
             BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.US_ASCII))) {

            writer.write("220 localhost ESMTP\r\n");
            writer.flush();

            String line;
            boolean inData = false;
            StringBuilder data = new StringBuilder();

            while ((line = reader.readLine()) != null) {
                if (inData) {
                    if (".".equals(line)) {
                        inData = false;
                        lastMessage = data.toString();
                        data.setLength(0);
                        messageLatch.countDown();
                        writer.write("250 OK\r\n");
                        writer.flush();
                        continue;
                    }
                    data.append(line).append("\n");
                    continue;
                }

                String upper = line.toUpperCase(Locale.ROOT);
                if (upper.startsWith("EHLO") || upper.startsWith("HELO")) {
                    writer.write("250-localhost\r\n");
                    writer.write("250 OK\r\n");
                    writer.flush();
                } else if (upper.startsWith("DATA")) {
                    writer.write("354 End data with <CR><LF>.<CR><LF>\r\n");
                    writer.flush();
                    inData = true;
                } else if (upper.startsWith("QUIT")) {
                    writer.write("221 Bye\r\n");
                    writer.flush();
                    break;
                } else {
                    writer.write("250 OK\r\n");
                    writer.flush();
                }
            }
        } catch (IOException ignored) {
            // ignore
        } finally {
            messageLatch.countDown();
        }
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
    }
}
