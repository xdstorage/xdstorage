package taskmgr.query;

import org.junit.jupiter.api.Test;
import taskmgr.model.Project;
import taskmgr.model.Tag;
import taskmgr.model.Task;
import taskmgr.model.TaskStatus;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The grammar pins of the GitHub-Issues-style query language: the tokens, the
 * AND semantics, the negation, the quoted values, the match-all empty, the
 * unknown-key error. The consumer = the Issues list view + `list --query`.
 */
class TaskQueryTest {

    private Task task(final String title, final TaskStatus status, final int priority,
                      final String project, final String... tags) {
        final Task t = new Task();
        t.setTitle(title);
        t.setDescription("the body of " + title);
        t.setStatus(status);
        t.setPriority(priority);
        if (project != null) {
            final Project p = new Project(project);
            p.setId(1L);
            t.setParent(p);
        }
        for (final String tag : tags) {
            t.addTagName(tag);
        }
        return t;
    }

    // ==== the parse table ====

    @Test
    void parse_IsOpen_ExcludesDone() {
        final TaskQuery q = TaskQuery.parse("is:open");
        assertTrue(q.statusesOut().contains(TaskStatus.DONE));
        assertTrue(q.statusesIn().isEmpty());
    }

    @Test
    void parse_IsDone_RequiresDone() {
        final TaskQuery q = TaskQuery.parse("is:done");
        assertTrue(q.statusesIn().contains(TaskStatus.DONE));
    }

    @Test
    void parse_StatusExact_CaseInsensitive() {
        final TaskQuery q = TaskQuery.parse("status:wip");
        assertTrue(q.statusesIn().contains(TaskStatus.WIP));
    }

    @Test
    void parse_LabelRequiredAndExcluded() {
        final TaskQuery q = TaskQuery.parse("label:P0 -label:agent");
        assertTrue(q.labelsIn().contains("p0"));
        assertTrue(q.labelsOut().contains("agent"));
    }

    @Test
    void parse_QuotedValueCarriesSpaces() {
        final TaskQuery q = TaskQuery.parse("label:\"2.3.0-train\"");
        assertTrue(q.labelsIn().contains("2.3.0-train"));
    }

    @Test
    void parse_ProjectAndPriority() {
        final TaskQuery q = TaskQuery.parse("project:2.3.0 priority:1");
        assertEquals("2.3.0", q.projectName());
        assertEquals(1, q.priority());
    }

    @Test
    void parse_BareWords_AreTextSearch() {
        final TaskQuery q = TaskQuery.parse("the free words");
        assertEquals(List.of("the", "free", "words"), q.wordsIn());
    }

    @Test
    void parse_Empty_IsMatchAll() {
        assertTrue(TaskQuery.parse("").isMatchAll());
        assertTrue(TaskQuery.parse(null).isMatchAll());
    }

    @Test
    void parse_UnknownKey_IsAnErrorNamingValidKeys() {
        final Exception e = assertThrows(IllegalArgumentException.class,
                () -> TaskQuery.parse("bogus:x"));
        assertTrue(e.getMessage().contains("bogus"));
        assertTrue(e.getMessage().contains("is"));
    }

    // ==== the predicate fixtures ====

    @Test
    void predicate_IsOpen_ExcludesDoneKeepsOpen() {
        final TaskQuery q = TaskQuery.parse("is:open");
        assertTrue(q.matches(task("open", TaskStatus.OPEN, 2, "p")));
        assertFalse(q.matches(task("done", TaskStatus.DONE, 2, "p")));
    }

    @Test
    void predicate_LabelRequiredAndExcluded() {
        final TaskQuery q = TaskQuery.parse("label:P0 -label:agent");
        assertTrue(q.matches(task("a", TaskStatus.OPEN, 2, null, "P0")));
        assertFalse(q.matches(task("b", TaskStatus.OPEN, 2, null, "agent")));
        assertFalse(q.matches(task("c", TaskStatus.OPEN, 2, null)));
    }

    @Test
    void predicate_TextWords_AllMustOccur_AnyCase() {
        final TaskQuery q = TaskQuery.parse("the FREE words");
        assertTrue(q.matches(task("The body has THE Free Words inside", TaskStatus.OPEN, 2, null)));
        assertFalse(q.matches(task("only some words here", TaskStatus.OPEN, 2, null)));
    }

    @Test
    void predicate_ProjectMatchesByParentName() {
        final TaskQuery q = TaskQuery.parse("project:2.3.0");
        assertTrue(q.matches(task("a", TaskStatus.OPEN, 2, "2.3.0")));
        assertFalse(q.matches(task("b", TaskStatus.OPEN, 2, "2.2.0")));
    }

    @Test
    void predicate_CombinedTokens_AreAnd() {
        final TaskQuery q = TaskQuery.parse("is:open label:P0 critical");
        assertTrue(q.matches(task("critical P0 work", TaskStatus.OPEN, 1, "p", "P0")));
        assertFalse(q.matches(task("critical P0 work", TaskStatus.DONE, 1, "p", "P0")));
        assertFalse(q.matches(task("calm work", TaskStatus.OPEN, 3, "p", "P0")));
    }

    // ==== the negated bare word (the text exclusion) ====

    @Test
    void parse_NegatedWord_IsTextExclusion() {
        final TaskQuery q = TaskQuery.parse("report -draft");
        assertEquals(List.of("report"), q.wordsIn());
        assertEquals(List.of("draft"), q.wordsOut());
    }

    @Test
    void predicate_NegatedWord_ExcludesTaskContainingIt() {
        final TaskQuery q = TaskQuery.parse("report -draft");
        assertTrue(q.matches(task("the report body", TaskStatus.OPEN, 2, null)));
        assertFalse(q.matches(task("the report draft text", TaskStatus.OPEN, 2, null)));
    }

    @Test
    void parse_EmptyByDesign_MatchAllSpec() {
        final TaskQuery q = TaskQuery.parse("");
        assertTrue(q.isMatchAll());
        assertTrue(q.matches(task("anything", TaskStatus.DONE, 3, null)));
    }

    @Test
    void parse_Null_IsAlsoMatchAll() {
        assertTrue(TaskQuery.parse(null).isMatchAll());
    }

    // ==== the misc ====

    @Test
    void parse_PriorityOutOfRange_IsAnError() {
        final Exception e = assertThrows(IllegalArgumentException.class,
                () -> TaskQuery.parse("priority:9"));
        assertTrue(e.getMessage().contains("priority"));
    }

    @Test
    void parse_StatusWithBadValue_IsAnError() {
        final Exception e = assertThrows(IllegalArgumentException.class,
                () -> TaskQuery.parse("status:nope"));
        assertTrue(e.getMessage().contains("status"));
    }
}
