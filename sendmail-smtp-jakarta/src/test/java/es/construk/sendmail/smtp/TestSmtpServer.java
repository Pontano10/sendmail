package es.construk.sendmail.smtp;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/** Minimal sequential SMTP server that counts connections and can inject failures. */
class TestSmtpServer implements AutoCloseable {
    private final ServerSocket serverSocket;
    private final Thread thread;
    private final List<String> messages = new ArrayList<>();
    private final AtomicInteger connections = new AtomicInteger();
    private final AtomicInteger transientFailures = new AtomicInteger();
    private volatile boolean dropAfterMessage;

    private TestSmtpServer(ServerSocket serverSocket) {
        this.serverSocket = serverSocket;
        this.thread = new Thread(this::run, "test-smtp-server");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    static TestSmtpServer start() throws IOException {
        return new TestSmtpServer(new ServerSocket(0));
    }

    int getPort() {
        return serverSocket.getLocalPort();
    }

    int connections() {
        return connections.get();
    }

    /** @param count next MAIL FROM commands answered with 451 */
    void failNextMailFrom(int count) {
        transientFailures.set(count);
    }

    /** Closes the socket without QUIT after every accepted message, as idle-timeout servers do. */
    void dropConnectionAfterEachMessage() {
        dropAfterMessage = true;
    }

    synchronized List<String> messages() {
        return new ArrayList<>(messages);
    }

    synchronized String awaitMessage(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (messages.isEmpty()) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return null;
            wait(remaining);
        }
        return messages.get(messages.size() - 1);
    }

    private synchronized void received(String message) {
        messages.add(message);
        notifyAll();
    }

    private void run() {
        while (!serverSocket.isClosed()) {
            try (Socket socket = serverSocket.accept()) {
                connections.incrementAndGet();
                handle(socket);
            } catch (IOException ignored) {
                // closed by the client or by close()
            }
        }
    }

    private void handle(Socket socket) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.US_ASCII));
        reply(writer, "220 localhost ESMTP");
        String line;
        boolean inData = false;
        StringBuilder data = new StringBuilder();
        while ((line = reader.readLine()) != null) {
            if (inData) {
                if (".".equals(line)) {
                    inData = false;
                    received(data.toString());
                    data.setLength(0);
                    reply(writer, "250 OK");
                    if (dropAfterMessage) return;
                    continue;
                }
                data.append(line).append("\n");
                continue;
            }
            String upper = line.toUpperCase(Locale.ROOT);
            if (upper.startsWith("EHLO") || upper.startsWith("HELO")) {
                reply(writer, "250-localhost\r\n250 OK");
            } else if (upper.startsWith("MAIL FROM") && transientFailures.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                reply(writer, "451 4.3.0 Try again later");
            } else if (upper.startsWith("DATA")) {
                reply(writer, "354 End data with <CR><LF>.<CR><LF>");
                inData = true;
            } else if (upper.startsWith("QUIT")) {
                reply(writer, "221 Bye");
                return;
            } else {
                reply(writer, "250 OK");
            }
        }
    }

    private static void reply(BufferedWriter writer, String response) throws IOException {
        writer.write(response + "\r\n");
        writer.flush();
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
    }
}
