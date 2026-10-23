package es.construk.sendmail.remotefs;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Isolated, pinned SFTP server for the remote attachment integration test. */
final class SftpSandbox implements AutoCloseable {
    private static final int SERVER_PORT = 22;
    private static final String USER = "sendmail";
    private static final String PASSWORD = "sendmail-test-password";
    private static final String IMAGE = "atmoz/sftp@sha256:"
            + "0960390462a4441dbb63698d7c185b76a41ffcee7b78ff4adf275f3e66f9c475";

    private final String name = "sendmail-sftp-it-" + UUID.randomUUID();
    private final String host;
    private final String network;
    private int port;
    private boolean created;
    private Path knownHostsFile;

    SftpSandbox() {
        String configuredNetwork = System.getenv("SENDMAIL_TEST_DOCKER_NETWORK");
        network = configuredNetwork == null || configuredNetwork.trim().isEmpty()
                ? null : configuredNetwork.trim();
        if (network != null && !network.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) {
            throw new IllegalArgumentException("Invalid test Docker network");
        }
        String configuredHost = System.getenv("SENDMAIL_TEST_DOCKER_HOST");
        if (network != null) {
            host = name;
        } else {
            host = configuredHost == null || configuredHost.trim().isEmpty()
                    ? "localhost" : configuredHost.trim();
        }
        if (!host.matches("[A-Za-z0-9._:-]+")) {
            throw new IllegalArgumentException("Invalid test Docker host");
        }
    }

    void start() throws Exception {
        command("docker", "info", "--format", "{{.ServerVersion}}");
        created = true;
        if (network != null) {
            command("docker", "run", "--detach", "--rm", "--name", name,
                    "--network", network, IMAGE, USER + ":" + PASSWORD + ":1001:1001:upload");
            port = SERVER_PORT;
        } else {
            String bind = "localhost".equals(host) || "127.0.0.1".equals(host)
                    ? "127.0.0.1::" : "::";
            command("docker", "run", "--detach", "--rm", "--name", name,
                    "--publish", bind + SERVER_PORT, IMAGE,
                    USER + ":" + PASSWORD + ":1001:1001:upload");
            port = mappedPort();
        }
        awaitSsh();
        createKnownHostsFile();
    }

    String getHost() {
        return host;
    }

    int getPort() {
        return port;
    }

    Path getKnownHostsFile() {
        if (knownHostsFile == null) {
            throw new IllegalStateException("SFTP sandbox is not started");
        }
        return knownHostsFile;
    }

    private int mappedPort() throws Exception {
        String binding = command("docker", "port", name, SERVER_PORT + "/tcp")
                .trim().split("\\r?\\n")[0];
        int mapped = Integer.parseInt(binding.substring(binding.lastIndexOf(':') + 1).trim());
        if (mapped < 1 || mapped > 65535) {
            throw new IOException("Invalid Docker port binding");
        }
        return mapped;
    }

    private void awaitSsh() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        IOException lastFailure = null;
        while (System.nanoTime() < deadline) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), 1000);
                socket.setSoTimeout(1000);
                String banner = readSshBanner(socket.getInputStream());
                if (banner != null && banner.startsWith("SSH-")) {
                    return;
                }
                lastFailure = new IOException("SFTP endpoint did not send an SSH banner");
            } catch (IOException failure) {
                lastFailure = failure;
            }
            Thread.sleep(100);
        }
        throw new IOException("SFTP server did not become ready", lastFailure);
    }

    private static String readSshBanner(InputStream input) throws IOException {
        byte[] bytes = new byte[255];
        int length = 0;
        int value;
        while ((value = input.read()) != -1 && value != '\n') {
            if (length == bytes.length) {
                throw new IOException("SFTP endpoint sent an oversized SSH banner");
            }
            if (value != '\r') {
                bytes[length++] = (byte) value;
            }
        }
        return length == 0 ? null : new String(bytes, 0, length, StandardCharsets.US_ASCII);
    }

    private void createKnownHostsFile() throws Exception {
        String publicKeys = command("docker", "exec", name, "sh", "-c",
                "cat /etc/ssh/ssh_host_*_key.pub").trim();
        if (publicKeys.isEmpty()) {
            throw new IOException("SFTP container did not expose host public keys");
        }

        String hostKey = port == SERVER_PORT ? host : "[" + host + "]:" + port;
        StringBuilder knownHosts = new StringBuilder();
        for (String publicKey : publicKeys.split("\\r?\\n")) {
            String[] parts = publicKey.trim().split("\\s+");
            if (parts.length >= 2) {
                knownHosts.append(hostKey).append(' ').append(parts[0])
                        .append(' ').append(parts[1]).append(System.lineSeparator());
            }
        }
        if (knownHosts.length() == 0) {
            throw new IOException("SFTP container host keys could not be parsed");
        }

        knownHostsFile = Files.createTempFile("sendmail-sftp-known-hosts-", ".txt");
        Files.write(knownHostsFile, knownHosts.toString().getBytes(StandardCharsets.US_ASCII));
    }

    @Override
    public void close() throws Exception {
        try {
            if (created) {
                String remaining = command("docker", "ps", "--all", "--quiet",
                        "--filter", "name=^/" + name + "$");
                if (!remaining.trim().isEmpty()) {
                    command("docker", "rm", "--force", name);
                }
                created = false;
            }
        } finally {
            if (knownHostsFile != null) {
                Files.deleteIfExists(knownHostsFile);
                knownHostsFile = null;
            }
        }
    }

    private static String command(String... arguments) throws Exception {
        Path output = Files.createTempFile("sendmail-sftp-docker-", ".log");
        Process process = null;
        try {
            process = new ProcessBuilder(arguments)
                    .redirectErrorStream(true)
                    .redirectOutput(output.toFile())
                    .start();
            if (!process.waitFor(90, TimeUnit.SECONDS)) {
                throw new IOException("Docker command timed out: " + arguments[1]);
            }
            if (Files.size(output) > 128 * 1024) {
                throw new IOException("Docker output exceeded the fixture limit");
            }
            String result = new String(Files.readAllBytes(output), StandardCharsets.UTF_8);
            if (process.exitValue() != 0) {
                throw new IOException("Docker command failed: " + arguments[1] + ": " + result);
            }
            return result;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(output);
        }
    }
}
