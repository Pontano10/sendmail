package es.construk.sendmail.body;

/**
 * Marker interface for email body types.
 */
public interface EmailBody {
    /**
     * @return body type enum
     */
    BodyType getType();
}
