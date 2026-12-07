package taskboard.json;

/**
 * A JSON document that is not well-formed: the message says what was expected and where.
 */
public class JsonFormatException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    private final int position;

    JsonFormatException(final String message, final int position) {
        super(message + (position < 0 ? "" : " at position " + position));
        this.position = position;
    }

    JsonFormatException(final String message, final int position, final String text) {
        super(message + (position < 0 ? "" : " at position " + position) + " in " + excerpt(text, position));
        this.position = position;
    }

    /** The 0-based index in the text where the parser stopped; negative when unknown. */
    public int position() {
        return position;
    }

    private static String excerpt(final String text, final int position) {
        final int from = Math.max(0, position - 20);
        final int to = Math.min(text.length(), position + 21);
        final StringBuilder excerpt = new StringBuilder("\"");
        if (from > 0) {
            excerpt.append("...");
        }
        final String piece = text.substring(from, to).replace("\\", "\\\\").replace("\"", "\\\"");
        excerpt.append(piece).append('"');
        if (to < text.length()) {
            excerpt.append("...");
        }
        return excerpt.toString();
    }
}
