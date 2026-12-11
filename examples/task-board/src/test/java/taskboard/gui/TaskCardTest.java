package taskboard.gui;

import org.junit.jupiter.api.Test;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The card that opens a task: the markdown-shaped read view. The pins cover the structure —
 * the code badge and the title split, the meta chips, the Summary/Acceptance split of the
 * description (the same parsing the editor uses), the provenance footer — without a screen.
 */
class TaskCardTest {

    private static Task task(final String title, final String description) {
        final Task t = new Task();
        t.setId(103L);
        t.setTitle(title);
        t.setDescription(description);
        t.setStatus(TaskStatus.DONE);
        t.setPriority(1);
        t.setCreatedAt(LocalDateTime.of(2026, 12, 9, 8, 14));
        t.setUpdatedAt(LocalDateTime.of(2026, 12, 10, 17, 32));
        return t;
    }

    @Test
    void theCardMirrorsTheMarkdownStructure() {
        final Task t = task("[CISTAB] The CI red-rate triage",
                "The prose summary of the finding.\n\n- [x] the pin flipped\n- [ ] the matrix green");
        final Tag ci = new Tag("ci");
        ci.setId(11L);
        ci.setColor("#D93F0B");
        t.addTagName("ci");
        t.carryTags(List.of(ci));
        final Project p = new Project("2.2.0");
        p.setId(4L);
        t.setParent(p);

        final TaskCard card = new TaskCard(t);
        assertEquals("CISTAB", card.codeText());
        assertEquals("The CI red-rate triage", card.titleText());
        assertTrue(card.summaryVisible());
        assertEquals("The prose summary of the finding.", card.summaryText());
        assertTrue(card.acceptanceVisible());
        assertEquals("ACCEPTANCE  1/2", card.acceptanceText());
        assertEquals(2, card.criteriaCount());
        assertTrue(card.criterionChecked(0));
        assertFalse(card.criterionChecked(1));
        assertEquals("created 2026-12-09 08:14 · updated 2026-12-10 17:32", card.provenanceText());
    }

    @Test
    void aPlainTaskHidesTheOptionalSections() {
        final Task t = task("Sync the markdown filings", "Just do it, the whole text is the summary.");

        final TaskCard card = new TaskCard(t);
        assertNull(card.codeText(), "no [CODE] prefix — no badge");
        assertEquals("Sync the markdown filings", card.titleText());
        assertTrue(card.summaryVisible());
        assertEquals("Just do it, the whole text is the summary.", card.summaryText());
        assertFalse(card.acceptanceVisible(), "no \"[ ]\" lines — no acceptance section");
        assertEquals(0, card.criteriaCount());
    }

    @Test
    void aDescriptionOfOnlyCriteriaLeavesTheSummaryOut() {
        final Task t = task("[QPOLISH] The search polish", "- [x] the match-all\n- [x] the readable explain");

        final TaskCard card = new TaskCard(t);
        assertFalse(card.summaryVisible(), "a description of only criteria has no summary section");
        assertEquals("", card.summaryText(), "the criteria lines do not leak into the summary");
        assertTrue(card.acceptanceVisible());
        assertEquals(2, card.criteriaCount());
        assertTrue(card.criterionChecked(0));
        assertTrue(card.criterionChecked(1));
    }

    @Test
    void theProvenanceFooterNeedsTheStamps() {
        final Task t = task("No dates", "the body");
        t.setCreatedAt(null);
        t.setUpdatedAt(null);

        final TaskCard card = new TaskCard(t);
        assertNull(card.provenanceText(), "no stamps — no footer");
    }

    @Test
    void aTitleThatIsOnlyACodeIsHandled() {
        final Task t = task("[SOLO]", "");

        final TaskCard card = new TaskCard(t);
        assertEquals("SOLO", card.codeText());
        assertEquals("", card.titleText());
        assertFalse(card.summaryVisible());
    }

    @Test
    void theDueDateAndTheProjectSpeakInTheMetaRow() {
        final Task t = task("Board sync", "the body");
        t.setDueDate(LocalDate.of(2026, 12, 15));
        final Project p = new Project("2.3.0");
        p.setId(7L);
        t.setParent(p);

        final TaskCard card = new TaskCard(t);
        // the opaque labels of the meta row = the chips: status, priority, due, project
        int chips = 0;
        boolean dueSeen = false;
        boolean projectSeen = false;
        for (final java.awt.Component c : card.metaPanelForPin().getComponents()) {
            if (c instanceof javax.swing.JLabel l && l.isOpaque()) {
                chips++;
                dueSeen |= l.getText().equals("due 2026-12-15");
                projectSeen |= l.getText().equals("2.3.0");
            }
        }
        assertEquals(4, chips, "status + priority + due + project");
        assertTrue(dueSeen);
        assertTrue(projectSeen);
    }
}
