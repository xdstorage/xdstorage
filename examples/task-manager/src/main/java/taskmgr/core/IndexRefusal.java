package taskmgr.core;

import java.util.regex.Pattern;

/**
 * The storage's own refusal when a record is not where its index says — the record cannot be
 * changed through that index (docs/tasks/2.3.0/07, the zombie records). The engine raises it as a
 * plain {@code XdStorageException} whose message is the only mark, and it has more than one
 * sentence for it, by the site the failure comes from:
 * <pre>
 * object of &lt;tree&gt; with id &lt;key&gt; does not exists                       — the entry is not removed
 * object of &lt;tree&gt; with key &lt;key&gt; and value &lt;value&gt; does not exists     — a pair tree, the same
 * object with key &lt;key&gt; and value &lt;value&gt; does not exists in &lt;tree&gt; — a pair tree, the same
 * search index couldn't be updated because object with id &lt;key&gt; doesn't exist — the entry is not replaced
 * </pre>
 * A single record meets the first; the second record of one transaction — after the first was
 * written — meets the last (measured on the golden folder). The wording is matched loosely on
 * purpose, and the genuine folder pins it against the engine's real sentences.
 */
final class IndexRefusal {

    private static final Pattern NOT_THERE = Pattern.compile(
            "^object (?:of (\\S+) )?with (?:id|key) .+? does not exists?(?: in (\\S+))?$");
    private static final Pattern NOT_UPDATED = Pattern.compile(
            "^search index could(?:n't| not) be updated because object with id \\S+ does(?:n't| not) exist");

    private IndexRefusal() {
    }

    /**
     * Tells whether the storage refused because an index does not reach a record.
     *
     * @param e the failure, with its causes
     * @return whether it is this refusal
     */
    static boolean is(final Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            final String message = cause.getMessage();
            if (message != null && (NOT_THERE.matcher(message).matches() || NOT_UPDATED.matcher(message).matches())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The tree the refusal names, by its id — an empty string when the refusal is this family but
     * names none, {@code null} when the failure is not this refusal.
     *
     * @param e the failure, with its causes
     * @return the tree id, an empty string, or {@code null}
     */
    static String tree(final Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            final String message = cause.getMessage();
            if (message == null) {
                continue;
            }
            final var notThere = NOT_THERE.matcher(message);
            if (notThere.matches()) {
                return notThere.group(1) != null ? notThere.group(1) : notThere.group(2) == null ? ""
                        : notThere.group(2);
            }
            if (NOT_UPDATED.matcher(message).matches()) {
                return "";
            }
        }
        return null;
    }
}
