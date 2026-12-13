package taskboard.gui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The markdown-section parser: splits a task body by {@code ##} headings into
 * visual blocks (heading title + content).
 */
class TaskSectionsTest {

    @Test
    void threeHeadingsYieldsThreeSections() {
        final String body = "## Summary\nThe prose.\n\n## Acceptance\n- [ ] the pin\n\n## References\nSee #218.";
        final List<TaskSections.Section> sections = TaskSections.parse(body);
        assertEquals(3, sections.size());
        assertEquals("Summary", sections.get(0).title());
        assertEquals("The prose.", sections.get(0).content());
        assertEquals("Acceptance", sections.get(1).title());
        assertEquals("- [ ] the pin", sections.get(1).content());
        assertEquals("References", sections.get(2).title());
        assertEquals("See #218.", sections.get(2).content());
    }

    @Test
    void noHeadingsOneSectionWithTheWholeBody() {
        final String body = "Just the prose, no headings at all.";
        final List<TaskSections.Section> sections = TaskSections.parse(body);
        assertEquals(1, sections.size());
        assertEquals("(всё тело)", sections.get(0).title());
        assertEquals("Just the prose, no headings at all.", sections.get(0).content());
    }

    @Test
    void emptyBodyEmptyList() {
        final List<TaskSections.Section> sections = TaskSections.parse("");
        assertTrue(sections.isEmpty());
    }

    @Test
    void nullBodyEmptyList() {
        final List<TaskSections.Section> sections = TaskSections.parse(null);
        assertTrue(sections.isEmpty());
    }

    @Test
    void trailingContentJoinsTheLastSection() {
        // THE GITHUB SEMANTICS: the text under a heading stays in that section
        // (the original draft expected a separate tail section — that contradicts
        // both the convention and the javadoc)
        final String body = "## Summary\nThe prose.\n\nSome tail text.";
        final List<TaskSections.Section> sections = TaskSections.parse(body);
        assertEquals(1, sections.size());
        assertEquals("Summary", sections.get(0).title());
        assertEquals("The prose.\n\nSome tail text.", sections.get(0).content());
    }

    @Test
    void preambleBeforeFirstHeadingIsAnIntroSection() {
        // THE REVIEWER'S CATCH: the pre-heading prose was dropped silently —
        // the task bodies open with the intro before ## Summary
        final String body = "The intro prose.\n\nAnd more.\n\n## Summary\nThe prose.";
        final List<TaskSections.Section> sections = TaskSections.parse(body);
        assertEquals(2, sections.size());
        assertEquals("(введение)", sections.get(0).title());
        assertEquals("The intro prose.\n\nAnd more.", sections.get(0).content());
        assertEquals("Summary", sections.get(1).title());
        assertEquals("The prose.", sections.get(1).content());
    }

    @Test
    void onlyHeadingsNoContent() {
        final String body = "## A\n## B";
        final List<TaskSections.Section> sections = TaskSections.parse(body);
        assertEquals(2, sections.size());
        assertEquals("A", sections.get(0).title());
        assertEquals("", sections.get(0).content());
        assertEquals("B", sections.get(1).title());
        assertEquals("", sections.get(1).content());
    }
}
