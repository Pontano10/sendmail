package es.construk.sendmail;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.net.URI;

/**
 * Tracking configuration for HTML bodies via tracking pixel.
 */
public final class TrackingOptions {
    private final String pixelUrl;
    private final Map<String, String> params;

    private TrackingOptions(String pixelUrl, Map<String, String> params) {
        this.pixelUrl = pixelUrl;
        this.params = params == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(params));
    }

    /**
     * Creates a disabled tracking configuration.
     *
     * @return disabled tracking options
     */
    public static TrackingOptions disabled() {
        return new TrackingOptions(null, Collections.emptyMap());
    }

    /**
     * Creates a new builder for tracking options.
     *
     * @return builder instance
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return true if tracking is enabled (pixelUrl present)
     */
    public boolean isEnabled() {
        return pixelUrl != null && !pixelUrl.trim().isEmpty();
    }

    /**
     * @return tracking pixel URL
     */
    public String getPixelUrl() {
        return pixelUrl;
    }

    /**
     * @return query parameters for tracking URL
     */
    public Map<String, String> getParams() {
        return params;
    }

    /**
     * Builder for TrackingOptions.
     */
    public static final class Builder {
        private String pixelUrl;
        private final Map<String, String> params = new LinkedHashMap<>();

        /**
         * Sets the pixel URL used for tracking.
         *
         * @param pixelUrl tracking pixel URL
         * @return this builder
         */
        public Builder pixelUrl(String pixelUrl) {
            this.pixelUrl = pixelUrl;
            return this;
        }

        /**
         * Adds a single query parameter to the tracking URL.
         *
         * @param key parameter name
         * @param value parameter value
         * @return this builder
         */
        public Builder param(String key, String value) {
            if (key != null && value != null) {
                this.params.put(key, value);
            }
            return this;
        }

        /**
         * Adds multiple query parameters to the tracking URL.
         *
         * @param params parameters map
         * @return this builder
         */
        public Builder params(Map<String, String> params) {
            if (params != null) {
                this.params.putAll(params);
            }
            return this;
        }

        /**
         * Builds the immutable TrackingOptions.
         *
         * @return tracking options
         */
        public TrackingOptions build() {
            if (pixelUrl != null && !pixelUrl.trim().isEmpty()) {
                URI uri;
                try { uri = URI.create(pixelUrl); }
                catch (IllegalArgumentException failure) {
                    throw new EmailValidationException("Invalid tracking URL", failure);
                }
                if ((!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme()))
                        || uri.getHost() == null || uri.getUserInfo() != null) {
                    throw new EmailValidationException("Tracking URL must be an absolute HTTP(S) URL without credentials");
                }
            }
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    throw new EmailValidationException("Tracking parameters cannot contain null");
                }
            }
            return new TrackingOptions(pixelUrl, params);
        }
    }
}
