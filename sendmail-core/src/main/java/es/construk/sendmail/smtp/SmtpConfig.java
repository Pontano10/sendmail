package es.construk.sendmail.smtp;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SMTP configuration used by transports.
 */
public final class SmtpConfig {
    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private final boolean auth;
    private final boolean allowInsecureAuthentication;
    private final TlsMode tlsMode;
    private final int connectionTimeoutMs;
    private final int readTimeoutMs;
    private final int writeTimeoutMs;
    private final int maxMessagesPerConnection;
    private final boolean debug;
    private final String defaultFrom;
    private final String defaultReplyTo;
    private final Map<String, String> properties;
    private final Map<String, String> defaultProperties;

    private SmtpConfig(Builder builder) {
        this.host = builder.host;
        this.port = builder.port;
        this.username = builder.username;
        this.password = builder.password;
        this.auth = builder.auth;
        this.allowInsecureAuthentication = builder.allowInsecureAuthentication;
        this.tlsMode = builder.tlsMode;
        this.connectionTimeoutMs = builder.connectionTimeoutMs;
        this.readTimeoutMs = builder.readTimeoutMs;
        this.writeTimeoutMs = builder.writeTimeoutMs;
        this.maxMessagesPerConnection = builder.maxMessagesPerConnection;
        this.debug = builder.debug;
        this.defaultFrom = builder.defaultFrom;
        this.defaultReplyTo = builder.defaultReplyTo;
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(builder.properties));
        this.defaultProperties = Collections.unmodifiableMap(buildDefaultProperties());
    }

    /**
     * Creates a new SmtpConfig builder.
     *
     * @return builder instance
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return nonblank SMTP host
     */
    public String getHost() {
        return host;
    }

    /**
     * @return SMTP port between 1 and 65535
     */
    public int getPort() {
        return port;
    }

    /**
     * @return SMTP username or null
     */
    public String getUsername() {
        return username;
    }

    /**
     * @return SMTP password or null
     */
    public String getPassword() {
        return password;
    }

    /**
     * @return true if authentication should be used
     */
    public boolean isAuth() {
        return auth;
    }

    /** @return whether plaintext authentication was explicitly allowed for a sandbox */
    public boolean isAllowInsecureAuthentication() {
        return allowInsecureAuthentication;
    }

    /**
     * @return TLS mode
     */
    public TlsMode getTlsMode() {
        return tlsMode;
    }

    /**
     * @return connection timeout in milliseconds
     */
    public int getConnectionTimeoutMs() {
        return connectionTimeoutMs;
    }

    /**
     * @return read timeout in milliseconds
     */
    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    /**
     * @return write timeout in milliseconds
     */
    public int getWriteTimeoutMs() {
        return writeTimeoutMs;
    }

    /**
     * @return messages a reused connection carries before reconnecting
     */
    public int getMaxMessagesPerConnection() {
        return maxMessagesPerConnection;
    }

    /**
     * @return true to enable JavaMail debug
     */
    public boolean isDebug() {
        return debug;
    }

    /**
     * @return default from address or null
     */
    public String getDefaultFrom() {
        return defaultFrom;
    }

    /**
     * @return default reply-to address or null
     */
    public String getDefaultReplyTo() {
        return defaultReplyTo;
    }

    /**
     * @return additional properties provided by the user
     */
    public Map<String, String> getProperties() {
        return properties;
    }

    /**
     * @return base SMTP properties applied before user properties
     */
    public Map<String, String> getDefaultProperties() {
        return defaultProperties;
    }

    private static Map<String, String> buildDefaultProperties() {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("mail.transport.protocol", "smtp");
        defaults.put("mail.mime.charset", "UTF-8");
        return defaults;
    }

    /**
     * Builder for SmtpConfig.
     */
    public static final class Builder {
        private String host;
        private int port = 25;
        private String username;
        private String password;
        private boolean auth = true;
        private boolean allowInsecureAuthentication;
        private TlsMode tlsMode = TlsMode.STARTTLS;
        private int connectionTimeoutMs = 10000;
        private int readTimeoutMs = 10000;
        private int writeTimeoutMs = 10000;
        private int maxMessagesPerConnection = 100;
        private boolean debug;
        private String defaultFrom;
        private String defaultReplyTo;
        private final Map<String, String> properties = new LinkedHashMap<>();

        /**
         * Sets the SMTP host.
         *
         * @param host SMTP host
         * @return this builder
         */
        public Builder host(String host) {
            this.host = host;
            return this;
        }

        /**
         * Sets the SMTP port.
         *
         * @param port SMTP port
         * @return this builder
         */
        public Builder port(int port) {
            this.port = port;
            return this;
        }

        /**
         * Sets the SMTP username.
         *
         * @param username username
         * @return this builder
         */
        public Builder username(String username) {
            this.username = username;
            return this;
        }

        /**
         * Sets the SMTP password.
         *
         * @param password password
         * @return this builder
         */
        public Builder password(String password) {
            this.password = password;
            return this;
        }

        /**
         * Enables or disables SMTP authentication.
         *
         * @param auth true to use SMTP auth
         * @return this builder
         */
        public Builder auth(boolean auth) {
            this.auth = auth;
            return this;
        }

        /**
         * Allows AUTH without TLS for an isolated test server. Disabled by default.
         * @param allowInsecureAuthentication explicit sandbox opt-in
         * @return this builder
         */
        public Builder allowInsecureAuthentication(boolean allowInsecureAuthentication) {
            this.allowInsecureAuthentication = allowInsecureAuthentication;
            return this;
        }

        /**
         * Sets the TLS mode.
         *
         * @param tlsMode TLS mode
         * @return this builder
         */
        public Builder tlsMode(TlsMode tlsMode) {
            if (tlsMode != null) {
                this.tlsMode = tlsMode;
            }
            return this;
        }

        /**
         * Sets the connection timeout in milliseconds.
         *
         * @param connectionTimeoutMs timeout value
         * @return this builder
         */
        public Builder connectionTimeoutMs(int connectionTimeoutMs) {
            this.connectionTimeoutMs = connectionTimeoutMs;
            return this;
        }

        /**
         * Sets the read timeout in milliseconds.
         *
         * @param readTimeoutMs timeout value
         * @return this builder
         */
        public Builder readTimeoutMs(int readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
            return this;
        }

        /**
         * Sets the write timeout in milliseconds.
         *
         * @param writeTimeoutMs timeout value
         * @return this builder
         */
        public Builder writeTimeoutMs(int writeTimeoutMs) {
            this.writeTimeoutMs = writeTimeoutMs;
            return this;
        }

        /**
         * Limits how many messages one session sends over a connection before
         * reconnecting. Many servers close connections after a fixed count.
         *
         * @param maxMessagesPerConnection positive message count (default 100)
         * @return this builder
         */
        public Builder maxMessagesPerConnection(int maxMessagesPerConnection) {
            this.maxMessagesPerConnection = maxMessagesPerConnection;
            return this;
        }

        /**
         * Enables JavaMail debug logs.
         *
         * @param debug true to enable debug
         * @return this builder
         */
        public Builder debug(boolean debug) {
            this.debug = debug;
            return this;
        }

        /**
         * Sets the default from address used when EmailRequest.from is empty.
         *
         * @param defaultFrom default from address
         * @return this builder
         */
        public Builder defaultFrom(String defaultFrom) {
            this.defaultFrom = defaultFrom;
            return this;
        }

        /**
         * Sets the default reply-to address used when EmailRequest.replyTo is empty.
         *
         * @param defaultReplyTo default reply-to address
         * @return this builder
         */
        public Builder defaultReplyTo(String defaultReplyTo) {
            this.defaultReplyTo = defaultReplyTo;
            return this;
        }

        /**
         * Adds a single extra SMTP property.
         *
         * @param key property name
         * @param value property value
         * @return this builder
         */
        public Builder property(String key, String value) {
            if (key != null && value != null) {
                properties.put(key, value);
            }
            return this;
        }

        /**
         * Adds multiple extra SMTP properties.
         *
         * @param properties properties map
         * @return this builder
         */
        public Builder properties(Map<String, String> properties) {
            if (properties != null) {
                this.properties.putAll(properties);
            }
            return this;
        }

        /**
         * Builds the immutable SmtpConfig.
         *
         * @return SMTP configuration
         */
        public SmtpConfig build() {
            es.construk.sendmail.internal.HeaderValidation.value(host, "SMTP host");
            es.construk.sendmail.internal.HeaderValidation.value(defaultFrom, "Default From");
            es.construk.sendmail.internal.HeaderValidation.value(defaultReplyTo, "Default Reply-To");
            if (host == null || host.trim().isEmpty()) {
                throw new IllegalArgumentException("SMTP host is required");
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("SMTP port must be between 1 and 65535");
            }
            if (connectionTimeoutMs <= 0 || readTimeoutMs <= 0 || writeTimeoutMs <= 0) {
                throw new IllegalArgumentException("SMTP timeouts must be positive");
            }
            if (maxMessagesPerConnection < 1) {
                throw new IllegalArgumentException("SMTP maxMessagesPerConnection must be positive");
            }
            if (auth && (username == null || username.trim().isEmpty() || password == null)) {
                throw new IllegalArgumentException("SMTP username and password are required when auth is enabled");
            }
            if (auth && tlsMode == TlsMode.NONE && !allowInsecureAuthentication) {
                throw new IllegalArgumentException("SMTP authentication requires TLS; plaintext AUTH requires an explicit sandbox opt-in");
            }
            for (Map.Entry<String, String> entry : properties.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    throw new IllegalArgumentException("SMTP properties cannot contain null keys or values");
                }
            }
            host = host.trim();
            return new SmtpConfig(this);
        }
    }
}
