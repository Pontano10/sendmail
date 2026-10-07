package es.construk.sendmail.body;

/**
 * HTML email body.
 */
public final class HtmlBody implements EmailBody {
    private final String html;

    /**
     * Creates an HTML body.
     *
     * @param html HTML content
     */
    public HtmlBody(String html) {
        this.html = html == null ? "" : html;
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
        return BodyType.HTML;
    }
}
