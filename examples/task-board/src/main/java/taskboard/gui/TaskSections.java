package taskboard.gui;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses a task body (markdown) into sections by the {@code ##} heading convention.
 * <p>
 * The convention mirrors the GitHub issue blocks (Summary / Acceptance / References):
 * each {@code ## Heading} starts a new section; the text until the next heading
 * (or end of string) is the section content.
 * <p>
 * If the body has no {@code ##} headings the whole body becomes one section
 * with the title {@code "(всё тело)"}. An empty body yields an empty list.
 *
 * <pre>
 * ## Summary
 * The prose.
 *
 * ## Acceptance
 * - [ ] the pin
 *
 * ## References
 * See #218.
 * </pre>
 *
 * @see TaskCard — the card that renders the sections as visual blocks
 */
final class TaskSections {

    /** A parsed section: the heading text and the body text below it. */
    static final class Section {
        final String title;
        final String content;

        Section(final String title, final String content) {
            this.title = title;
            this.content = content;
        }

        String title() {
            return title;
        }

        String content() {
            return content;
        }
    }

    private static final java.util.regex.Pattern HEADING =
            java.util.regex.Pattern.compile("^##\\s+(.+)$");

    /**
     * Splits the body into sections by {@code ##} headings.
     *
     * @param body the raw markdown body of the task (may be {@code null} or empty)
     * @return the list of sections (never {@code null}; empty if the body is blank)
     */
    static List<Section> parse(final String body) {
        if (body == null || body.isEmpty()) {
            return new ArrayList<>();
        }

        final List<Section> sections = new ArrayList<>();
        final String[] lines = body.split("\n", -1);
        int i = 0;

        // THE PREAMBLE: the text before the FIRST heading = the intro section.
        // (the reviewer's catch — the original dropped those lines silently,
        // while the task bodies open with the prose before ## Summary).
        // Added ONLY when the headings exist: a heading-less body keeps the
        // whole-body contract below.
        final java.lang.StringBuilder preamble = new java.lang.StringBuilder();
        while (i < lines.length && !HEADING.matcher(lines[i]).matches()) {
            if (preamble.length() > 0) {
                preamble.append("\n");
            }
            preamble.append(lines[i]);
            i++;
        }

        int headingCount = 0;
        while (i < lines.length) {
            final String line = lines[i];
            final java.util.regex.Matcher m = HEADING.matcher(line);
            if (m.matches()) {
                final String title = m.group(1).trim();
                // Collect content lines until the next heading or end
                final java.lang.StringBuilder sb = new java.lang.StringBuilder();
                i++;
                while (i < lines.length) {
                    final String nextLine = lines[i];
                    if (HEADING.matcher(nextLine).matches()) {
                        break;
                    }
                    if (sb.length() > 0) {
                        sb.append("\n");
                    }
                    sb.append(nextLine);
                    i++;
                }
                sections.add(new Section(title, sb.toString().trim()));
                headingCount++;
            } else {
                i++;
            }
        }

        // No headings at all — the whole body is one section
        if (headingCount == 0) {
            sections.add(new Section("(всё тело)", body.trim()));
        } else if (preamble.length() > 0) {
            sections.add(0, new Section("(введение)", preamble.toString().trim()));
        }

        return sections;
    }
}
