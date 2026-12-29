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

package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * THE BASE DECLARATIVE CONTRACT (the owner's order 2026-12-30: every newly
 * created base must (1) declare WHAT it exists for — the purpose recorded as
 * the Project description; (2) carry the how-to-work declarations: the API
 * guide and the collaboration protocol; (3) declare the state model
 * declaratively: who does what, and how to tell the current state — what is
 * WIP, what is queued, what runs in parallel).
 *
 * <p>THE {@code base-init} FLOW: the purpose is REQUIRED (the honest refusal
 * without it — a base without a declared purpose is a liability, not an
 * asset); the flow writes the purpose into the common project's description
 * and creates the two standard GUIDE documents from the templates below.
 * The re-run is idempotent: the existing guides skip, the purpose updates.</p>
 *
 * <p>THE SURFACES: the purpose reader feeds the initialize instructions, the
 * /health answer and the api map — the absent purpose carries the loud
 * warning, never a silent blank.</p>
 */
public final class XdBaseContract {

    /** The common project's slug — the purpose carrier. */
    public static final String PURPOSE_PROJECT = "common";

    public static final String API_GUIDE_SLUG = "api-guide";
    public static final String COLLAB_SLUG = "collab-protocol";

    private XdBaseContract() {
    }

    /** Reads the declared purpose: the common project's description; null when
     *  the project or the description is absent (the caller warns). */
    public static String purposeOf(final IXdFileStorage storage, final String folder) {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final ProjectEntry project = storage.load(ProjectEntry.class,
                    ProjectEntry.COMMON_PROJECT.getId(), tx);
            if (project != null && project.getDescription() != null
                    && !project.getDescription().isBlank()) {
                return project.getDescription();
            }
            return null;
        } catch (final Exception undeclared) {
            return null;   // the fresh base: no projects yet — the caller warns
        } finally {
            try {
                storage.rollbackTransaction(tx);
            } catch (final Exception ignored) {
                // the read-only probe
            }
        }
    }

    /** The absence warning (the loud, the declarative contract's voice). */
    public static String purposeWarning() {
        return "THE BASE PURPOSE IS NOT DECLARED — every base must state what it"
                + " exists for (the common project's description). Declare it before"
                + " the serious writes: the base-init flow, or the project"
                + " description directly.";
    }

    /** THE BASE-INIT FLOW: the purpose required, the project updated, the two
     *  standard guides created (the existing slugs skip idempotently).
     *
     * @return the report {purpose, project, created:[…], skipped:[…]}
     * @throws IllegalArgumentException on the blank purpose (the honest refusal)
     */
    public static Map<String, Object> init(final IXdFileStorage storage, final String folder,
                                           final String purpose) throws Exception {
        if (purpose == null || purpose.isBlank()) {
            throw new IllegalArgumentException("base-init refuses: the PURPOSE is required —"
                    + " a base must declare what it exists for (the project description is"
                    + " the base's identity card). Pass --purpose \"…\" with the honest"
                    + " one-paragraph answer: what this base holds and who works with it.");
        }
        final Map<String, Object> report = new LinkedHashMap<>();
        report.put("purpose", purpose.trim());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            // the project: get-or-create the common, the description = the purpose
            // (the identity = the id «common», not a slug)
            ProjectEntry project = storage.load(ProjectEntry.class,
                    ProjectEntry.COMMON_PROJECT.getId(), tx);
            if (project == null) {
                project = new ProjectEntry(ProjectEntry.COMMON_PROJECT.getId(),
                        ProjectEntry.COMMON_PROJECT.getId());
                project.setDescription(purpose.trim());
                storage.save(project, tx);
                report.put("project", "created");
            } else {
                project.setDescription(purpose.trim());
                storage.update(project, tx);
                report.put("project", "updated");
            }
            storage.commitTransaction(tx);
        } catch (final Exception failure) {
            storage.rollbackTransaction(tx);
            throw failure;
        }
        // the guides: create-or-skip by the slug (the docWrite path embeds the FTS)
        final List<String> created = new ArrayList<>();
        final List<String> skipped = new ArrayList<>();
        report.put("created", created);
        report.put("skipped", skipped);
        createGuide(storage, folder, API_GUIDE_SLUG, "How to work with this base (the API guide)",
                apiGuideTemplate(), created, skipped);
        createGuide(storage, folder, COLLAB_SLUG, "How to work together (the collaboration protocol)",
                collabTemplate(), created, skipped);
        return report;
    }

    private static io.github.xdstorage.search.query.XdStorageSearchQuery eq(final Object value) {
        return new io.github.xdstorage.search.query.XdStorageSearchQuery(
                new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                        io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS, value),
                null);
    }

    private static void createGuide(final IXdFileStorage storage, final String folder,
                                    final String slug, final String title, final String body,
                                    final List<String> created, final List<String> skipped)
            throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Collection<?> found = storage.load(DocumentEntry.class, "by_slug",
                    eq(slug), tx);
            if (!found.isEmpty()) {
                skipped.add(slug);
                storage.rollbackTransaction(tx);
                return;
            }
            final DocumentEntry doc = new DocumentEntry();
            doc.setProject(ProjectEntry.COMMON_PROJECT);
            doc.setSlug(slug);
            doc.setTitle(title);
            doc.setType(io.github.xdstorage.model.DocumentType.GUIDE);
            doc.setCreated(java.time.LocalDateTime.now());
            doc.setUpdated(doc.getCreated());
            final DocumentParagraphEntry paragraph = new DocumentParagraphEntry();
            paragraph.setTitle("body");
            paragraph.setBody(body);
            paragraph.setContentHash(XdParagraphHashGuard.computeHash(body));
            doc.getParagraphs().add(paragraph);
            doc.syncSearchText();
            storage.save(doc, tx);
            storage.commitTransaction(tx);
            created.add(slug);
        } catch (final Exception failure) {
            storage.rollbackTransaction(tx);
            throw failure;
        }
    }

    // ── the templates ─────────────────────────────────────────────────────────────────────

    /** The API-GUIDE template: how to work with THIS base's surfaces. The
     *  base-agnostic skeleton — the base's own model carries the specifics and
     *  the api map renders it live. */
    private static String apiGuideTemplate() {
        return "HOW TO WORK WITH THIS BASE (the API guide).\n\n"
                + "THE READS: memory_labels — the orientation map, start every knowledge"
                + " question there; memory_search (labels/text) and storage_fulltext_search"
                + " (the word-level search, the RU/EN stemming) — find the slugs;"
                + " memory_read {slug} — the whole document with the paragraphs (the body"
                + " rides the answer). The discipline: /tags → /search → /read; one"
                + " memory_read per question; never the full export for a single-record"
                + " question.\n\n"
                + "THE WRITES: the gated verbs (memory_write, memory_update, memory_link_add,"
                + " memory_task_add, memory_task_update, memory_acceptance, the interop"
                + " verbs) work only behind the write seat; the duplicate slugs refuse"
                + " loudly; the unknown values refuse loudly naming the valid ones. The"
                + " overview surfaces (memory_labels, memory_recent) serve the FOLDED view —"
                + " check the fresh writes through the deep surfaces (memory_read, the full-"
                + " text search).\n\n"
                + "THE STRUCTURE: storage_api_map {} = the one-call orientation — the"
                + " classes with the counts, the search indexes with the names, the enums"
                + " (the write-argument honesty), the how-tos. The classes not on this"
                + " surface refuse through the trust gate naming the declared set.\n\n"
                + "THE TRAPS: the record slugs = the unique identity (the updates go by"
                + " the slug); the labels = the csv on the writes; the bodies ride"
                + " memory_write (the batch carries the scalars); the hand-picked ids ="
                + " the operator hatch, not the agent path.";
    }

    /** THE COLLABORATION PROTOCOL template: the declarative state model + the
     *  roles + the coordination — the owner's third requirement. The roles
     *  section is the PLACEHOLDER the base's team fills (the example names the
     *  two-stream split this contract distilled from). */
    private static String collabTemplate() {
        return "HOW TO WORK TOGETHER (the collaboration protocol).\n\n"
                + "THE STATE MODEL (declarative; the task statuses ARE the state):\n"
                + "- OPEN = QUEUED: nobody works on it; the queue = memory_tasks"
                + " {status:\"OPEN\"};\n"
                + "- WIP = IN PROGRESS: exactly one owner; the status_note MUST name the"
                + " owner and the start date («started 2026-12-30, <role/session>»); the"
                + " WIP set = memory_tasks {status:\"WIP\"};\n"
                + "- DONE = CLOSED: only WITH the verification — the status_note carries"
                + " the date, the commit hash and the verification command with its"
                + " result; DONE without the verification is not accepted;\n"
                + "- ARCHIVED = FROZEN: out of the working set, kept for the history.\n\n"
                + "THE PARALLEL WORK: the tasks carry the ROLE labels (who owns the kind of"
                + " work); two roles may run in parallel on the disjoint zones; the"
                + " coordination lives in the PLAN documents (one entry point, the task"
                + " index, the verification journal) — not in the chats.\n\n"
                + "THE ROLES (fill this table for your team): role A owns …; role B owns"
                + " …; the rule: each zone has exactly one writer.\n\n"
                + "THE ZONES AND THE CONFLICT RULE: the role edits its own zone only; the"
                + " cross-zone need = a NEW TASK with the other role's label, never a"
                + " direct edit; the exceptions live IN THE TASK TEXT (the specific beats"
                + " the general only when written).\n\n"
                + "THE ANNOUNCEMENTS: the interop log (interop_log_write) — the slug"
                + " convention collab-<task>-start / collab-<task>-done; the honest"
                + " refusals are data: an refused write documents itself into a task.\n\n"
                + "THE VERIFICATION: the closing party writes the verification command and"
                + " its result into the status_note; the OTHER role re-verifies"
                + " independently (the tests / the live API / the base state) and appends"
                + " the verdict; a divergence = a new regression task.";
    }
}
