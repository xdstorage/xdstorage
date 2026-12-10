package taskmgr.cli;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code list}: every filter, every sort, the limit — and the alignment of the table. */
class CliListTest extends CliTestBase {

    /** Five tasks that differ in every filterable field, in this order of creation. */
    private void fill() {
        createProject("Engine");
        createTask("Fix the build", "-p", "Engine", "-P", "1", "-d", "2000-01-01", "-t", "bug");
        createTask("Write notes", "-p", "Engine", "-s", "wip", "-d", "2999-01-05", "-t", "Notes");
        createTask("Closed", "-s", "done", "-t", "bug");
        createTask("Loose", "-s", "draft", "-P", "5");
        createTask("Dated draft", "-s", "draft", "-d", "2999-01-20");
    }

    @Test
    void theDefaultOrderIsByDueDateWithoutOneLast() {
        fill();

        assertEquals(List.of("Fix the build", "Write notes", "Dated draft", "Closed", "Loose"), titles(json("list")));
        assertEquals(List.of("Dated draft", "Write notes", "Fix the build", "Closed", "Loose"),
                titles(json("list", "--desc")));
    }

    @Test
    void everyFilterNarrowsTheList() {
        fill();

        assertEquals(List.of("Fix the build", "Write notes"), titles(json("list", "--project", "Engine")));
        assertEquals(List.of("Dated draft", "Closed", "Loose"), titles(json("list", "--no-project")));
        assertEquals(List.of("Write notes"), titles(json("list", "--status", "wip")));
        assertEquals(List.of("Dated draft", "Loose"), titles(json("list", "--status", "draft")));
        assertEquals(List.of("Fix the build", "Write notes"), titles(json("list", "--status", "open,wip")));
        assertEquals(List.of("Fix the build", "Write notes", "Dated draft", "Loose"), titles(json("list", "--open")));
        assertEquals(List.of("Fix the build"), titles(json("list", "-P", "1")));
        assertEquals(List.of("Fix the build", "Closed"), titles(json("list", "--tag", "bug")));
        assertEquals(List.of("Write notes"), titles(json("list", "--tag", "Notes")));
        assertEquals(List.of("Fix the build"), titles(json("list", "--due", "overdue")));
        assertEquals(List.of("Closed", "Loose"), titles(json("list", "--due", "none")));
        assertEquals(titles(json("list")), titles(json("list", "--due", "any")), "any window is no filter");
        assertEquals(List.of("Write notes", "Dated draft"), titles(json("list", "--due", "after:2999-01-01")));
        assertEquals(List.of("Fix the build"), titles(json("list", "--due", "before:2001-01-01")));
        assertEquals(List.of("Write notes"), titles(json("list", "--due", "on:2999-01-05")));
        assertEquals(List.of("Write notes"), titles(json("list", "-q", "NOTES")));
        assertEquals(List.of("Write notes"), titles(json("list", "-q", "Notes")));
        assertEquals(List.of("Fix the build", "Write notes"), titles(json("list", "--project", "Engine", "--open")));
        assertEquals(List.of("Fix the build"), titles(json("list", "--open", "--tag", "bug")));
        assertEquals(List.of("Fix the build"), titles(json("list", "--project", "Engine", "-P", "1")));
    }

    @Test
    void aFilterThatNamesNothingIsNotFound() {
        fill();

        final CliTestBase.Answer tag = json("list", "--tag", "nope");
        assertEquals(2, tag.status());
        assertEquals("NOT_FOUND", tag.error().get("code"));
        assertEquals("no tag 'nope' — `tag list` shows them", tag.error().get("message"));
        assertEquals(2, json("list", "--project", "Nope").status());
    }

    @Test
    void aFilterValueThatIsNotAValueIsAValidationError() {
        fill();

        assertEquals(1, json("list", "--status", "nope").status());
        assertEquals(1, json("list", "--priority", "9").status());
        assertEquals(1, json("list", "--priority", "x").status());
        assertEquals(1, json("list", "--due", "soon").status());
        assertEquals(1, json("list", "--sort", "bogus").status());
        assertEquals(1, json("list", "--limit", "0").status());
        assertEquals(1, json("list", "--limit", "x").status());
        assertEquals(5, titles(json("list", "-q", "")).size());
    }

    @Test
    void everySortAndTheLimit() {
        fill();

        assertEquals(List.of("Fix the build", "Write notes", "Closed", "Dated draft", "Loose"),
                titles(json("list", "--sort", "priority")));
        assertEquals(List.of("Loose", "Write notes", "Closed", "Dated draft", "Fix the build"),
                titles(json("list", "--sort", "priority", "--desc")));
        assertEquals(List.of("Dated draft", "Loose", "Fix the build", "Write notes", "Closed"),
                titles(json("list", "--sort", "status")));
        assertEquals(List.of("Closed", "Dated draft", "Fix the build", "Loose", "Write notes"),
                titles(json("list", "--sort", "title")));
        assertEquals(List.of("Fix the build", "Write notes", "Closed", "Loose", "Dated draft"),
                titles(json("list", "--sort", "id")));
        assertEquals(List.of("Dated draft", "Loose", "Closed", "Write notes", "Fix the build"),
                titles(json("list", "--sort", "id", "--desc")));
        assertEquals(List.of("Fix the build", "Write notes", "Dated draft"), titles(json("list", "--limit", "3")));
        assertEquals(List.of("Fix the build", "Write notes", "Dated draft", "Closed", "Loose"),
                titles(json("list", "--limit", "50")));
    }

    @Test
    void aTruncatedListSaysHowManyThereAre() {
        fill();

        assertEquals(0, run("list", "--limit", "3"));
        assertTrue(out().contains("Tasks: 3\n"), out());
        assertTrue(out().stripTrailing().endsWith("\nShowing 3 of 5 — use --limit to see more."), out());

        // the total counts what the filters select, not every task
        assertEquals(List.of("Fix the build"), titles(json("list", "--status", "open,wip", "--limit", "1")));
        assertEquals(0, run("list", "--status", "open,wip", "--limit", "1"));
        assertTrue(out().stripTrailing().endsWith("\nShowing 1 of 2 — use --limit to see more."), out());

        // a whole list carries no note
        assertEquals(0, run("list"));
        assertFalse(out().contains("Showing"), out());
        assertEquals(0, run("list", "--limit", "50"));
        assertFalse(out().contains("Showing"), out());
        assertEquals(0, run("list", "--limit", "5"));
        assertFalse(out().contains("Showing"), out());
        assertEquals(0, run("list", "--status", "done"));
        assertEquals("Tasks: 1", out().lines().findFirst().orElseThrow(), out());
        assertFalse(out().contains("Showing"), out());
    }

    @Test
    void thePageTravelsWithTheJsonAnswer() {
        fill();

        final CliTestBase.Answer page = json("list", "--limit", "3");
        assertEquals(3, page.list(null).size());
        assertEquals(pageOf(5L, 3L, 3L), page.document().get("page"), out());

        final CliTestBase.Answer whole = json("list");
        assertEquals(5, whole.list(null).size());
        assertEquals(pageOf(5L, 5L, null), whole.document().get("page"), out());

        final CliTestBase.Answer filtered = json("list", "--status", "open,wip", "--limit", "1");
        assertEquals(1, filtered.list(null).size());
        assertEquals(pageOf(2L, 1L, 1L), filtered.document().get("page"), out());

        final CliTestBase.Answer empty = json("list", "--status", "done", "-P", "1", "--limit", "4");
        assertEquals(List.of(), empty.list(null));
        assertEquals(pageOf(0L, 0L, 4L), empty.document().get("page"), out());
        assertEquals(List.of("ok", "command", "data", "page"), new ArrayList<>(empty.document().keySet()), out());
    }

    @Test
    void theQueryLooksIntoTheTitleAndTheDescription() {
        createTask("Release notes", "-D", "stormfix lands here");
        createTask("Stormfix the reader", "-D", "plain words");
        createTask("Stormfix again", "-D", "and stormfix again");
        createTask("Unrelated", "-D", "nothing to see");

        // a word only a description has, a word only a title has
        assertEquals(List.of("Release notes"), titles(json("list", "--sort", "id", "-q", "lands")));
        assertEquals(List.of("Stormfix the reader"), titles(json("list", "--sort", "id", "-q", "reader")));

        // a task that has the word in both is in the answer once, and the case does not matter
        assertEquals(List.of("Release notes", "Stormfix the reader", "Stormfix again"),
                titles(json("list", "--sort", "id", "-q", "stormfix")));
        assertEquals(List.of("Release notes", "Stormfix the reader", "Stormfix again"),
                titles(json("list", "--sort", "id", "-q", "STORMFIX")));
        assertEquals(List.of("Release notes", "Stormfix the reader", "Stormfix again"),
                titles(json("list", "--sort", "id", "--query=StormFix")));
    }

    @Test
    void everyWordOfAQueryMustOccurInOneTask() {
        createTask("Release notes", "-D", "stormfix lands here");
        createTask("Stormfix the reader", "-D", "plain words");
        createTask("Unrelated", "-D", "nothing to see");

        // the words in any order — a task is found by what it says, not by how the query spells it
        assertEquals(List.of("Release notes"), titles(json("list", "-q", "lands stormfix")));
        assertEquals(List.of("Release notes"), titles(json("list", "-q", "  lands   stormfix  ")));
        // one word in the title, the other in the description
        assertEquals(List.of("Stormfix the reader"), titles(json("list", "-q", "reader plain")));
        // the words must be in the SAME task: nothing has them both
        assertTrue(titles(json("list", "-q", "reader lands")).isEmpty());
        assertTrue(titles(json("list", "-q", "stormfix nowhere")).isEmpty());
        // every form of the option
        assertEquals(List.of("Release notes"), titles(json("list", "-q=lands")));
        assertEquals(List.of("Release notes"), titles(json("list", "-qlands")));
        assertEquals(List.of("Release notes"), titles(json("list", "--query", "lands")));

        createTask("=quoted");
        assertEquals(List.of("=quoted"), titles(json("list", "--query==quoted")));
        assertEquals(List.of("=quoted"), titles(json("list", "-q", "=quoted")));
    }

    @Test
    void theQueryGrammarSelectsByStatusLabelAndExclusion() {
        fill();

        assertEquals(List.of("Closed"), titles(json("list", "--query", "is:done")));
        assertEquals(List.of("Fix the build", "Write notes", "Dated draft", "Loose"),
                titles(json("list", "--query", "is:open")));
        assertEquals(List.of("Loose", "Dated draft"),
                titles(json("list", "--sort", "id", "--query", "status:draft")));
        assertEquals(List.of("Fix the build", "Closed"),
                titles(json("list", "--sort", "id", "--query", "label:bug")));
        assertEquals(List.of("Write notes", "Loose", "Dated draft"),
                titles(json("list", "--sort", "id", "--query", "-label:bug")));
        assertEquals(List.of("Fix the build"),
                titles(json("list", "--query", "is:open label:bug priority:1")));
        assertEquals(List.of("Fix the build", "Write notes"),
                titles(json("list", "--query", "project:Engine")));
        // the grammar composes with the option filters — the storage narrows first, the query after
        assertTrue(titles(json("list", "--open", "--query", "is:done")).isEmpty());
        assertEquals(List.of("Closed"), titles(json("list", "--tag", "bug", "--query", "is:done")));
        // a page counts what the query left, not what the storage returned
        assertEquals(pageOf(1L, 1L, 5L),
                json("list", "--query", "is:done", "--limit", "5").document().get("page"));

        // a token the grammar does not know = a usage error naming the valid keys
        final Answer bad = json("list", "--query", "bogus:x");
        assertEquals(1, bad.status());
        assertEquals("USAGE", bad.error().get("code"));
        assertTrue(bad.error().get("message").toString().contains("bogus"));
        assertTrue(bad.error().get("message").toString().contains("is"));
    }

    private static Map<String, Object> pageOf(final Object total, final Object shown, final Object limit) {
        final Map<String, Object> page = new LinkedHashMap<>();
        page.put("total", total);
        page.put("shown", shown);
        page.put("limit", limit);
        return page;
    }

    @Test
    void aDueWindowCountsFromToday() {
        createTask("Yesterday", "-d", "2000-01-01");
        createTask("Today", "-d", "today");
        createTask("Tomorrow", "-d", "tomorrow");
        createTask("Long after", "-d", "+30d");

        assertEquals(List.of("Today"), titles(json("list", "--due", "today")));
        assertEquals(List.of("Today", "Tomorrow"), titles(json("list", "--due", "week")));
        assertEquals(List.of("Yesterday"), titles(json("list", "--due", "overdue")));
    }

    @Test
    void theTableIsAlignedWhateverTheLetters() {
        fill();
        createTask("Кириллица: ёж, объём", "-t", "bug");
        createTask(" café naïve ", "-P", "2");

        assertEquals(0, run("list", "--sort", "id"));

        final List<String> lines = out().lines().toList();
        final int header = indexOf(lines, "ID", "P", "STATUS", "DUE");
        final int titleColumn = Tables.width(lines.get(header)) - Tables.width("TITLE");
        final String ruler = lines.get(header + 1);
        assertEquals(lines.stream().skip(header).mapToInt(Tables::width).max().orElseThrow(),
                Tables.width(ruler), "the ruler is as wide as the widest line");
        for (final String line : lines.subList(header + 2, lines.size())) {
            final String title = line.substring(line.lastIndexOf("  ") + 2);
            final Map<String, Object> task = json("show", idAt(line)).list(null).get(0);
            assertEquals(title, task.get("title"), line);
            assertEquals(titleColumn, Tables.width(line) - Tables.width(title), line);
        }
        assertEquals("Tasks: 7", lines.get(0));
    }

    @Test
    void theTaskTableHasOneHeaderWhateverTheCall() {
        fill();
        createTask("A title long enough to stretch the title column past its usual width", "-t", "alongtagname,another",
                "-p", "Engine");
        createTask("Today", "-d", "today");
        createTask("Soon", "-d", "+2d");

        final List<String> whole = lines("list");
        final String header = whole.get(indexOf(whole, "ID", "P", "STATUS", "DUE"));
        final String ruler = whole.get(indexOf(whole, "ID", "P", "STATUS", "DUE") + 1);

        for (final String[] call : new String[][] {{"list", "--limit", "1"}, {"list", "--status", "open"},
                {"list", "--project", "Engine"}, {"list", "--status", "done"}, {"dashboard"}}) {
            final List<String> lines = lines(call);
            int tables = 0;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains("TITLE")) {
                    assertEquals(header, lines.get(i), String.join(" ", call) + ":\n" + String.join("\n", lines));
                    assertEquals(ruler, lines.get(i + 1), String.join(" ", call) + ":\n" + String.join("\n", lines));
                    tables++;
                }
            }
            assertTrue(tables >= 1, String.join(" ", call) + ":\n" + String.join("\n", lines));
        }
        // the dashboard carries three tables: overdue, due today, due in the week ahead
        assertEquals(3, lines("dashboard").stream().filter(line -> line.contains("TITLE")).count());
    }

    private List<String> lines(final String... command) {
        assertEquals(0, run(command), err());
        return out().lines().toList();
    }

    private static int indexOf(final List<String> lines, final String... start) {
        for (int i = 0; i < lines.size(); i++) {
            boolean matches = true;
            for (final String word : start) {
                matches &= lines.get(i).contains(word);
            }
            if (matches && lines.get(i).contains("TITLE")) {
                return i;
            }
        }
        throw new AssertionError(String.join("\n", lines));
    }

    private static String idAt(final String line) {
        return line.strip().split(" ")[0];
    }
}
