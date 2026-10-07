package es.construk.sendmail.body;

/**
 * Plain text email body.
 */
public final class PlainTextBody implements EmailBody {
    private final String text;

    /**
     * Creates a plain text body.
     *
     * @param text plain text content
     */
    public PlainTextBody(String text) {
        this.text = text == null ? "" : text;
    }

    /**
     * @return plain text content
     */
    public String getText() {
        return text;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public BodyType getType() {
        return BodyType.PLAIN;
    }
}
