/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package taskboard.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import taskboard.json.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The commands of the links and of the board through the command line: the JSON contract, the
 * text, the exit statuses, the image file.
 */
class CliBoardTest extends CliTestBase {

    /** The {@code links} of the first task of an answer that prints tasks. */
    private static List<Map<String, Object>> linksOf(final Answer answer) {
        return objects(answer.list(null).get(0).get("links"));
    }

    @Test
    void theQueryFiltersTheBoardAndDropsTheEmptyLines() {
        createProject("Engine");
        createTask("Fix the build", "-p", "Engine", "-P", "1", "-d", "2000-01-01", "-t", "bug");
        createTask("Write notes", "-p", "Engine", "-s", "wip", "-d", "2999-01-05", "-t", "Notes");
        createTask("Closed", "-s", "done", "-t", "bug");
        createTask("Loose", "-s", "draft", "-P", "5");
        createTask("Dated draft", "-s", "draft", "-d", "2999-01-20");

        // is:done leaves one task — only the line that holds it survives
        final Answer done = json("board", "--query", "is:done");
        assertEquals(List.of("P3"), keys(done), "the empty lines disappear");
        assertEquals(List.of(1), counts(done));

        // the label exclusion: five tasks minus the two bug-tagged ones
        final Answer noBugs = json("board", "--query", "-label:bug");
        assertEquals(3, counts(noBugs).stream().mapToInt(Integer::intValue).sum());

        // the composition: the open P1 work only
        final Answer hot = json("board", "--query", "is:open priority:1");
        assertEquals(1, counts(hot).stream().mapToInt(Integer::intValue).sum());
    }

    private static List<String> keys(final Answer board) {
        final List<String> keys = new ArrayList<>();
        for (final Map<String, Object> line : objects(board.data().get("lines"))) {
            keys.add((String) line.get("key"));
        }
        return keys;
    }

    private static List<Integer> counts(final Answer board) {
        final List<Integer> counts = new ArrayList<>();
        for (final Map<String, Object> line : objects(board.data().get("lines"))) {
            counts.add(objects(line.get("tasks")).size());
        }
        return counts;
    }

    /** The ids on the board, line by line. */
    private static List<Object> ids(final Answer board) {
        final List<Object> ids = new ArrayList<>();
        for (final Map<String, Object> line : objects(board.data().get("lines"))) {
            for (final Map<String, Object> task : objects(line.get("tasks"))) {
                ids.add(task.get("id"));
            }
        }
        return ids;
    }

    private static String code(final Answer answer) {
        return (String) answer.error().get("code");
    }

    @Test
    @DisplayName("link: stored on FROM, blocking by default, a relate by name or by alias; the task carries its links")
    void link() {
        final long a = createTask("A");
        final long b = createTask("B");

        final Answer blocked = json("link", String.valueOf(a), String.valueOf(b));
        assertEquals(0, blocked.status());
        assertEquals("link", blocked.document().get("command"));
        assertEquals(a, blocked.data().get("id"), "the answer is FROM");
        assertEquals(List.of(Map.of("to", b, "kind", "blocks")), blocked.data().get("links"));
        assertEquals(List.of(Map.of("to", b, "kind", "blocks")), linksOf(json("show", String.valueOf(a))),
                "show carries the links too");
        assertTrue(linksOf(json("list")).stream().anyMatch(link -> link.containsValue(b)), "list too");

        final Answer related = json("link", a + "", b + "", "--kind", "related");
        assertEquals(0, related.status());
        assertEquals(List.of(Map.of("to", b, "kind", "relates")), related.data().get("links"),
                "two tasks are linked once: the second link changed the meaning");

        assertEquals(0, run("link", a + "", b + "", "-k", "blocks"));
        assertEquals("Linked #" + a + " → #" + b + " (blocks)\n", out());
        assertEquals("", err());

        assertEquals(0, run("show", String.valueOf(a)));
        assertTrue(out().matches("(?s).*\n  Links: +blocks #" + b + "\n.*"), out());
    }

    @Test
    @DisplayName("link: a self link, a missing task, a wrong kind and wrong operands are refused by their codes")
    void linkRefusals() {
        final long a = createTask("A");
        final long b = createTask("B");

        assertEquals(1, run("link", a + "", a + "", "--json"));
        assertEquals("VALIDATION", code(json("link", a + "", a + "")));
        assertEquals("VALIDATION", code(json("link", a + "", b + "", "--kind", "nope")));
        assertEquals("VALIDATION", code(json("link", a + "", "x")));
        assertEquals("NOT_FOUND", code(json("link", a + "", "999")));
        assertEquals(2, run("link", a + "", "999", "--json"));
        assertEquals("USAGE", code(json("link", a + "")));
        assertEquals("USAGE", code(json("link", a + "", b + "", a + "")));

        assertTrue(linksOf(json("show", String.valueOf(a))).isEmpty(), "a refused link writes nothing");
    }

    @Test
    @DisplayName("link: a circle of blocking is CONFLICT, exit status 3; a relate closes no circle")
    void aCircleOfBlockingIsRefused() {
        final long a = createTask("A");
        final long b = createTask("B");
        final long c = createTask("C");
        run("link", a + "", b + "");
        run("link", b + "", c + "");

        final Answer circle = json("link", c + "", a + "");
        assertEquals(3, circle.status());
        assertEquals("CONFLICT", code(circle));
        assertTrue(((String) circle.error().get("message")).contains("circle"),
                (String) circle.error().get("message"));
        assertEquals(Boolean.FALSE, circle.document().get("ok"));

        assertEquals(0, run("link", c + "", a + "", "--kind", "ref"));
        assertTrue(out().contains("(relates)"), out());
    }

    @Test
    @DisplayName("unlink: removes the link whatever it means; a missing link is NOT_FOUND")
    void unlink() {
        final long a = createTask("A");
        final long b = createTask("B");
        run("link", a + "", b + "", "-k", "relates");

        final Answer removed = json("unlink", a + "", b + "");
        assertEquals(0, removed.status());
        assertEquals(Map.of("from", a, "to", b, "kind", "relates"), removed.data().get("unlinked"));
        assertEquals("unlink", removed.document().get("command"));

        final Answer again = json("unlink", a + "", b + "");
        assertEquals(2, again.status());
        assertEquals("NOT_FOUND", code(again));
        assertEquals("NOT_FOUND", code(json("unlink", a + "", "999")));
        assertEquals("USAGE", code(json("unlink", a + "")));

        run("link", a + "", b + "");
        assertEquals(0, run("unlink", a + "", b + ""));
        assertEquals("Unlinked #" + a + " → #" + b + " (blocks)\n", out());
    }

    @Test
    @DisplayName("links: every link, or the ones that touch the given tasks; a table in the text")
    void links() {
        assertEquals(0, run("links"));
        assertEquals("No links.\n", out());

        final long a = createTask("A");
        final long b = createTask("B");
        final long c = createTask("C");
        run("link", a + "", b + "");
        run("link", c + "", b + "", "-k", "relates");

        final Answer every = json("links");
        assertEquals(0, every.status());
        assertEquals("links", every.document().get("command"));
        assertEquals(List.of(Map.of("from", a, "to", b, "kind", "blocks"),
                Map.of("from", c, "to", b, "kind", "relates")), every.document().get("data"));

        assertEquals(List.of(Map.of("from", c, "to", b, "kind", "relates")),
                json("links", c + "").document().get("data"), "the link a task holds");
        assertEquals(2, objects(json("links", b + "").document().get("data")).size(), "the links pointing at a task");
        assertEquals("NOT_FOUND", code(json("links", "999")));

        assertEquals(0, run("links"));
        assertTrue(out().startsWith("FROM"), out());
        assertTrue(out().matches("(?s).*\n\\s*" + a + "\\s+" + b + "\\s+blocks\\n.*"), out());
        assertTrue(out().matches("(?s).*\n\\s*" + c + "\\s+" + b + "\\s+relates\\n.*"), out());
    }

    @Test
    @DisplayName("board: the lines by priority, by project or by status; the links between the shown tasks; the blocked")
    void board() {
        final long engine = createProject("Engine");
        final long app = createProject("App");
        final long a = createTask("A", "-P", "1", "-p", "Engine");
        final long b = createTask("B", "-P", "3", "-p", "App");
        final long c = createTask("C", "-P", "2", "-s", "done", "-p", "Engine");

        final Answer byPriority = json("board");
        assertEquals(0, byPriority.status());
        assertEquals("board", byPriority.document().get("command"));
        assertEquals("priority", byPriority.data().get("by"));
        assertEquals(LocalDate.now().toString(), byPriority.data().get("today"));
        assertEquals(List.of("P1", "P2", "P3", "P4", "P5"), keys(byPriority));
        assertEquals(List.of(1, 1, 1, 0, 0), counts(byPriority));
        assertEquals("Priority 1 — the highest",
                objects(byPriority.data().get("lines")).get(0).get("title"));
        assertEquals(List.of(), byPriority.data().get("links"));
        assertEquals(List.of(), byPriority.data().get("blocked"));

        final Answer byProject = json("board", "--by", "project");
        assertEquals("project", byProject.data().get("by"));
        assertEquals(List.of("project " + app, "project " + engine), keys(byProject),
                "the projects by name, ignoring case; no line for tasks of no project when there are none");
        assertEquals(List.of(1, 2), counts(byProject));

        final Answer byStatus = json("board", "--by", "status");
        assertEquals(List.of("DRAFT", "OPEN", "WIP", "DONE"), keys(byStatus));
        assertEquals(List.of(0, 2, 0, 1), counts(byStatus));

        run("link", a + "", b + "");
        run("link", c + "", b + "");
        final Answer linked = json("board");
        assertEquals(List.of(Map.of("from", a, "to", b, "kind", "blocks"),
                Map.of("from", c, "to", b, "kind", "blocks")), linked.data().get("links"));
        assertEquals(List.of(b), linked.data().get("blocked"), "B waits for A, that is not done");

        final Answer open = json("board", "--open");
        assertEquals(List.of(1, 0, 1, 0, 0), counts(open), "the filters of list narrow the board");
        assertEquals(List.of(Map.of("from", a, "to", b, "kind", "blocks")), open.data().get("links"),
                "a link is listed only between two tasks on the board");

        assertEquals(List.of(a, c), ids(json("board", "-p", "Engine")));

        assertEquals(1, run("board", "--by", "nope", "--json"));
        assertEquals("VALIDATION", code(json("board", "--by", "nope")));
        assertEquals("NOT_FOUND", code(json("board", "-p", "Nowhere")));
    }

    @Test
    @DisplayName("board: as text — the lines with their tasks and what each links to, then the links")
    void boardAsText() {
        final long a = createTask("A", "-P", "1");
        final long b = createTask("B", "-P", "2");
        createTask("C", "-P", "5");
        run("link", a + "", b + "");

        assertEquals(0, run("board"));
        final String text = out();
        assertTrue(text.startsWith("Board: 3 task(s) lined up by priority, 1 link(s) between them.\n"), text);
        assertTrue(text.contains("\nP1  Priority 1 — the highest (1)\n"), text);
        assertTrue(text.contains("\nP4  Priority 4 (0)\n  —\n"), text);
        assertTrue(text.contains("#" + a + " "), text);
        assertTrue(text.contains("→ #" + b), text);
        assertTrue(text.contains("← 1"), text);
        assertTrue(text.contains("blocked"), text);
        assertTrue(text.endsWith("Links:\n  #" + a + " → #" + b + " (blocks)\n"), text);

        assertEquals(0, run("board", "--by", "project"));
        assertTrue(out().contains("none  No project (3)"), out());
    }

    @Test
    @DisplayName("board --image: the board drawn into a PNG file, without a display")
    void boardImage() throws IOException {
        final long a = createTask("A", "-P", "1");
        final long b = createTask("B", "-P", "2");
        run("link", a + "", b + "");
        final Path file = temp.resolve("nested").resolve("board.png");

        final Answer answer = json("board", "--image", file.toString());
        assertEquals(0, answer.status());
        assertEquals(file.toAbsolutePath().normalize().toString(), answer.data().get("image"));
        assertEquals(2L, answer.data().get("tasks"));
        assertEquals(1L, answer.data().get("links"));
        assertEquals("priority", answer.data().get("by"));

        final byte[] png = Files.readAllBytes(file);
        assertTrue(png.length > 2000, "a picture, not a stub");
        assertEquals((byte) 0x89, png[0]);
        assertEquals('P', png[1]);
        assertEquals('N', png[2]);
        assertEquals('G', png[3]);

        assertEquals(0, run("board", "--image", file.toString()));
        assertTrue(out().startsWith("Board image: " + file.toAbsolutePath().normalize() + " (2 tasks, 1 link)\n"),
                out());

        assertEquals("USAGE", code(json("board", "--image", "no\u0000name")));
    }

    @Test
    @DisplayName("help and schema: the new commands, the link kinds, the links of a task, the shape of the board")
    void helpAndSchema() {
        final Answer schema = json("schema");
        final Map<String, Object> contract = schema.data();
        assertTrue(contract.containsKey("board"), contract.keySet().toString());
        final Map<String, Object> kinds = Json.castMap(contract.get("linkKinds"));
        assertEquals(List.of("blocks", "relates"), kinds.get("kinds"));
        assertTrue(((Map<?, ?>) kinds.get("aliases")).containsKey("before"));
        assertTrue(Json.castMap(contract.get("task")).containsKey("links"));

        final List<String> names = new ArrayList<>();
        for (final Map<String, Object> command : objects(contract.get("commands"))) {
            names.add((String) command.get("name"));
        }
        assertTrue(names.containsAll(List.of("link", "unlink", "links", "board")), names.toString());

        assertEquals(0, run("help", "link"));
        assertTrue(out().startsWith("Usage:\n  task-board link FROM TO [options]\n"), out());
        assertTrue(out().contains("--kind KIND"), out());
        assertEquals(0, run("help", "board"));
        assertTrue(out().contains("--image FILE"), out());
        assertEquals(0, run("help"));
        for (final String word : List.of("link FROM TO", "unlink FROM TO", "links [ID…]", "board",
                "a circle of blocking")) {
            assertTrue(out().contains(word), word + " is missing from the overview");
        }
        assertEquals("USAGE", code(json("help", "linkk")));
    }

    @Test
    @DisplayName("shell: the link commands in a batch, one document per command")
    void shellBatch() {
        // one process, one block of ids: the second task of the batch is 2
        stdin = "add A\nadd B\nlink 1 2\nlinks\nboard --open\n";
        assertEquals(0, run("shell", "--json"));
        final String[] documents = out().split("\n");
        assertEquals(5, documents.length, out());
        assertTrue(documents[2].contains("\"command\":\"link\""), documents[2]);
        assertTrue(documents[2].contains("\"links\":[{\"to\":2,\"kind\":\"blocks\"}]"), documents[2]);
        assertTrue(documents[3].contains("\"from\":1,\"to\":2,\"kind\":\"blocks\""), documents[3]);
        assertTrue(documents[4].contains("\"command\":\"board\""), documents[4]);
        assertEquals("", err());
    }
}
