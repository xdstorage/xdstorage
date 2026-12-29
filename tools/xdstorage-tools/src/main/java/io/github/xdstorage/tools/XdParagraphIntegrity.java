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
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * THE PARAGRAPH INTEGRITY WALK (the collab design kb-paragraph-hash-design,
 * the implementation slice 2): the audit phase rides the explicit inspect calls —
 * every DocumentEntry.paragraphs link must resolve to a record with a non-empty
 * body whose stored contentHash (when present) matches the exact body. THE
 * SIGNATURES: the empty body = the wound (the lost text), the hash mismatch =
 * the substitution (the 26.12 allocator wound's shape), the dangling id = the
 * broken link. The unhashed records count as INFO-legacy (the backfill targets).
 *
 * <p>THE OPEN NEVER BREAKS on the findings (the descriptor precedent: the
 * auxiliary surface never kills the boot) — the walk runs on the explicit
 * inspect calls only, O(paragraphs), and names the wounded documents so the
 * sweep/repair targets them.</p>
 */
public final class XdParagraphIntegrity {

    private XdParagraphIntegrity() {
    }

    /** The walk: {applicable, docs, paragraphs, ok, errorCount, unhashed,
     *  errors:[{doc, paragraph, problem}]} — the errors name the document slug,
     *  the paragraph id and the problem. The class not declared on a fresh base =
     *  the honest not-applicable answer. The READ-ONLY walk: the own tx, the
     *  rollback at the end (never a write). */
    public static Map<String, Object> walk(final IXdFileStorage storage, final String folder) {
        final Map<String, Object> answer = new LinkedHashMap<>();
        try {
            // the trust gate as the formality (the class is on the tools' classpath
            // by construction); the walk itself uses the literal type
            XdAgentAccess.trustedClass(folder, XdKbOps.DOCS);
            XdAgentAccess.trustedClass(folder, "DocumentParagraphEntry");
        } catch (final Exception undeclared) {
            answer.put("applicable", Boolean.FALSE);
            answer.put("reason", String.valueOf(undeclared.getMessage()));
            return answer;
        }
        final List<Map<String, Object>> errors = new ArrayList<>();
        int docs = 0;
        int paragraphs = 0;
        int unhashed = 0;
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Collection<DocumentEntry> loaded =
                    storage.load(DocumentEntry.class, doc -> true, tx);
            for (final DocumentEntry doc : loaded) {
                docs++;
                final List<DocumentParagraphEntry> list = doc.getParagraphs();
                if (list == null || list.isEmpty()) {
                    errors.add(errorOf(doc, null, "the document carries no paragraphs"
                            + " (the body link lost)"));
                    continue;
                }
                for (final DocumentParagraphEntry paragraph : list) {
                    paragraphs++;
                    if (paragraph.getId() == null) {
                        errors.add(errorOf(doc, null, "the paragraph link carries no id"));
                        continue;
                    }
                    final String body = paragraph.getBody();
                    if (body == null || body.isEmpty()) {
                        errors.add(errorOf(doc, paragraph.getId(), "the body is empty"
                                + " (the wound signature — the text lost)"));
                        continue;
                    }
                    final String stored = paragraph.getContentHash();
                    if (stored == null) {
                        unhashed++;
                        continue;   // the INFO-legacy: the backfill target, not a wound
                    }
                    final String computed = XdParagraphHashGuard.computeHash(body);
                    if (!stored.equals(computed)) {
                        errors.add(errorOf(doc, paragraph.getId(), "the stored hash "
                                + stored + " does not match the body ("
                                + computed + ") — the substitution signature"));
                    }
                }
            }
        } catch (final Exception walkFailure) {
            answer.put("applicable", Boolean.FALSE);
            answer.put("reason", "the walk failed: " + walkFailure.getMessage());
            return answer;
        } finally {
            try {
                storage.rollbackTransaction(tx);
            } catch (final Exception ignored) {
                // the read-only walk — the rollback failure changes nothing
            }
        }
        answer.put("applicable", Boolean.TRUE);
        answer.put("docs", docs);
        answer.put("paragraphs", paragraphs);
        answer.put("ok", errors.isEmpty());
        answer.put("errorCount", errors.size());
        answer.put("unhashed", unhashed);
        answer.put("errors", errors);
        return answer;
    }

    private static Map<String, Object> errorOf(final DocumentEntry doc, final Long paragraphId,
                                               final String problem) {
        final Map<String, Object> error = new LinkedHashMap<>();
        error.put("doc", doc.getSlug());
        error.put("paragraph", paragraphId);
        error.put("problem", problem);
        return error;
    }
}
