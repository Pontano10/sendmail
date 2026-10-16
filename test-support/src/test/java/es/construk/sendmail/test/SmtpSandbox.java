package es.construk.sendmail.test;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Shared integration fixture. Requires Docker CLI and creates only its own container.
 * SENDMAIL_TEST_DOCKER_NETWORK joins Mailpit to that Docker network and addresses it by
 * container name, for test JVMs that themselves run in a container on that network.
 * Otherwise ports are published on SENDMAIL_TEST_DOCKER_HOST (default localhost).
 */
public final class SmtpSandbox implements AutoCloseable {
    private static final String IMAGE = "axllent/mailpit:v1.31.4@sha256:b68349e3a014b90c5610bfb26b2ae36f3892d7b8cf25ee140c6c71c98d2fcf48";
    private final String name = "sendmail-it-" + UUID.randomUUID();
    private final String host;
    private final String network;
    private int smtpPort;
    private int apiPort;
    private boolean created;

    public SmtpSandbox() {
        String configuredNetwork = System.getenv("SENDMAIL_TEST_DOCKER_NETWORK");
        network = configuredNetwork == null || configuredNetwork.trim().isEmpty() ? null : configuredNetwork.trim();
        if (network != null && !network.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) {
            throw new IllegalArgumentException("Invalid test Docker network");
        }
        String configuredHost = System.getenv("SENDMAIL_TEST_DOCKER_HOST");
        if (network != null) host = name;
        else host = configuredHost == null || configuredHost.trim().isEmpty() ? "localhost" : configuredHost.trim();
        if (!host.matches("[A-Za-z0-9._:-]+")) throw new IllegalArgumentException("Invalid test Docker host");
    }

    public void start() throws Exception {
        command("docker", "info", "--format", "{{.ServerVersion}}");
        String bind = "127.0.0.1".equals(host) || "localhost".equals(host) ? "127.0.0.1::" : "::";
        String certificate = "sans:localhost,127.0.0.1," + host;
        created = true;
        if (network != null) {
            command("docker", "run", "--detach", "--rm", "--name", name, "--network", network,
                    "--env", "MP_SMTP_TLS_CERT=" + certificate, "--env", "MP_SMTP_TLS_KEY=" + certificate, IMAGE);
            smtpPort = 1025;
            apiPort = 8025;
        } else {
            command("docker", "run", "--detach", "--rm", "--name", name,
                    "--publish", bind + "1025", "--publish", bind + "8025",
                    "--env", "MP_SMTP_TLS_CERT=" + certificate, "--env", "MP_SMTP_TLS_KEY=" + certificate, IMAGE);
            smtpPort = mappedPort(1025);
            apiPort = mappedPort(8025);
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        IOException lastFailure = null;
        while (System.nanoTime() < deadline) {
            HttpURLConnection connection = (HttpURLConnection) new URL("http", host, apiPort, "/api/v1/messages").openConnection();
            connection.setConnectTimeout(1000);
            connection.setReadTimeout(1000);
            try {
                if (connection.getResponseCode() == 200) return;
            } catch (IOException failure) { lastFailure = failure; }
            finally { connection.disconnect(); }
            Thread.sleep(100);
        }
        throw new IOException("Mailpit did not become ready", lastFailure);
    }

    public String getHost() { return host; }

    public int getMappedPort(int port) {
        if (port == 1025) return smtpPort;
        if (port == 8025) return apiPort;
        throw new IllegalArgumentException("Unknown sandbox port");
    }

    private int mappedPort(int port) throws Exception {
        String binding = command("docker", "port", name, port + "/tcp").trim().split("\\r?\\n")[0];
        int mapped = Integer.parseInt(binding.substring(binding.lastIndexOf(':') + 1).trim());
        if (mapped < 1 || mapped > 65535) throw new IOException("Invalid Docker port binding");
        return mapped;
    }

    @Override public void close() throws Exception {
        if (created) {
            String remaining = command("docker", "ps", "--all", "--quiet", "--filter", "name=^/" + name + "$");
            if (!remaining.trim().isEmpty()) command("docker", "rm", "--force", name);
            created = false;
        }
    }

    private static String command(String... arguments) throws Exception {
        Path output = Files.createTempFile("sendmail-docker-", ".log");
        Process process = null;
        try {
            process = new ProcessBuilder(arguments).redirectErrorStream(true).redirectOutput(output.toFile()).start();
            if (!process.waitFor(90, TimeUnit.SECONDS)) throw new IOException("Docker command timed out: " + arguments[1]);
            if (Files.size(output) > 128 * 1024) throw new IOException("Docker output exceeded the fixture limit");
            String result = new String(Files.readAllBytes(output), StandardCharsets.UTF_8);
            if (process.exitValue() != 0) throw new IOException("Docker command failed: " + arguments[1] + ": " + result);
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
