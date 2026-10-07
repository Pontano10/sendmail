package es.construk.sendmail.body;

/**
 * Body containing both plain text and HTML alternatives.
 */
public final class AlternativeBody implements EmailBody {
    private final String text;
    private final String html;

    /**
     * Creates an alternative body with text and HTML.
     *
     * @param text plain text content
     * @param html HTML content
     */
    public AlternativeBody(String text, String html) {
        this.text = text == null ? "" : text;
        this.html = html == null ? "" : html;
    }

    /**
     * @return plain text content
     */
    public String getText() {
        return text;
    }

    /**
     * @return HTML content
     */
    public String getHtml() {
        return html;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public BodyType getType() {
        return BodyType.ALTERNATIVE;
    }
}
