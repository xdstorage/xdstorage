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
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE PARAGRAPH CONTENT-HASH PIN (the collab task kb-paragraph-hash-implementation,
 * the design kb-paragraph-hash-design executed): the hash binds the paragraph
 * identity to the content so the allocator collision is loud within one write,
 * not loud within a week of forensics (the 26.12 wound: the bodies lost and
 * substituted silently). THE LAYERS PINNED: the guard contract (the mismatch
 * refusal naming both hashes, the idempotent match, the legacy full-content
 * fallback), the write sequences setting the hashes (memory_write, the docUpdate
 * append's rehash), the import collision guard (the explicit-id replay surface),
 * the inspect integrity walk (the planted wound names its document), and the
 * backfill CLI (the legacy base upgrades). THE LOCK DISCIPLINE: one exclusive
 * instance over the folder at a time — the MCP sessions close before the raw
 * verifications open.
 */
@DisplayName("the paragraph content-hash pin: the guard, the setters, the import guard, the integrity, the backfill")
public class XdParagraphHashPinTest {

    @TempDir
    Path folder;

    private Path db;

    @BeforeEach
    public void seed() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage storage = openRaw();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(ProjectEntry.COMMON_PROJECT, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the guard: the mismatch refuses naming both hashes, the match is idempotent, the legacy compares the content")
    public void theGuardContract() {
        final DocumentParagraphEntry existing = paragraph("the original body");
        existing.setId(101L);
        final DocumentParagraphEntry same = paragraph("the original body");
        same.setId(101L);
        final DocumentParagraphEntry different = paragraph("the substituted body");
        different.setId(101L);
        final DocumentParagraphEntry legacyExisting = paragraph("the legacy body");
        legacyExisting.setId(102L);
        legacyExisting.setContentHash(null);
        final DocumentParagraphEntry legacySame = paragraph("the legacy body");
        legacySame.setId(102L);
        legacySame.setContentHash(null);
        final DocumentParagraphEntry legacyDifferent = paragraph("the other legacy");
        legacyDifferent.setId(102L);
        legacyDifferent.setContentHash(null);

        // the idempotent rewrite: the same content under the same id = silent
        XdParagraphHashGuard.checkContentCollision(existing, same);
        // the mismatch = the loud refusal naming BOTH hashes
        final IllegalArgumentException mismatch = assertThrows(
                IllegalArgumentException.class,
                () -> XdParagraphHashGuard.checkContentCollision(existing, different));
        assertTrue(mismatch.getMessage().contains(existing.getContentHash())
                        && mismatch.getMessage().contains(different.getContentHash()),
                "the refusal names both hashes: " + mismatch.getMessage());
        assertTrue(mismatch.getMessage().contains("101"), "the refusal names the id: "
                + mismatch.getMessage());
        // the legacy fallback: the hashes absent — the content decides
        XdParagraphHashGuard.checkContentCollision(legacyExisting, legacySame);
        final IllegalArgumentException legacyMiss = assertThrows(
                IllegalArgumentException.class,
                () -> XdParagraphHashGuard.checkContentCollision(legacyExisting, legacyDifferent));
        assertTrue(legacyMiss.getMessage().contains("the legacy comparison"),
                "the legacy refusal names its mode: " + legacyMiss.getMessage());
    }

    @Test
    @DisplayName("memory_write hashes the paragraphs; the docUpdate append rehashes; the walk stays ok")
    public void theWriteSequencesSetTheHashes() throws Exception {
        // THE MCP SURFACE FIRST (the exclusive lock holder), closed before the raw
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> written = replyOf(s.process(call(10, "memory_write",
                "{\"slug\":\"hash-pin-doc\",\"body\":\"the first part\",\"author\":\"zcode-partner\"}")));
        assertTrue(String.valueOf(written.get("text")).contains("\"ok\""), "the write lands: "
                + written);
        // the docUpdate append: the last paragraph rehashes to the CONCATENATED body
        final Map<String, Object> updated = replyOf(s.process(call(11, "memory_update",
                "{\"slug\":\"hash-pin-doc\",\"append_body\":\"the appended tail\"}")));
        assertTrue(String.valueOf(updated.get("text")).contains("\"ok\""), "the append lands: "
                + updated);
        s.close();

        // THE RAW VERIFICATIONS (the lock freed); the lazy cascade resolves INSIDE
        // the open block (the shutdown kills the lazy loads)
        IXdFileStorage storage = openRaw();
        final Map<String, Object> integrity;
        final String lastBody;
        final String lastHash;
        try {
            integrity = XdParagraphIntegrity.walk(storage, db.toString());
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Collection<DocumentEntry> docs = storage.load(DocumentEntry.class, tx);
            final DocumentEntry doc = docs.iterator().next();
            final DocumentParagraphEntry last =
                    doc.getParagraphs().get(doc.getParagraphs().size() - 1);
            lastBody = last.getBody();
            lastHash = last.getContentHash();
            storage.rollbackTransaction(tx);
        } finally {
            storage.shutdown();
        }
        assertEquals(Boolean.TRUE, integrity.get("applicable"), String.valueOf(integrity));
        assertEquals(Boolean.TRUE, integrity.get("ok"), "the write + the append = the healthy"
                + " walk (every hash matches its body): " + integrity);
        assertEquals(0, ((Number) integrity.get("unhashed")).intValue(), "the KB-written"
                + " paragraphs all hashed: " + integrity);
        assertEquals(XdParagraphHashGuard.computeHash(lastBody), lastHash,
                "the stored hash = the body's hash");
    }

    @Test
    @DisplayName("the import guard: the colliding paragraph refuses in the report; the same content passes")
    public void theImportGuardRefusesTheCollision() throws Exception {
        // the base carries ONE hashed paragraph at id 500 (the raw seed — the ids
        // explicit, the import's replay surface)
        IXdFileStorage storage = openRaw();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final DocumentParagraphEntry existing = paragraph("the occupied body");
            existing.setId(500L);
            storage.save(existing, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // ONE instance for both imports (the lock discipline)
        storage = openRaw();
        final Map<String, Object> answer;
        final Map<String, Object> idempotent;
        try {
            // the import replay with a DIFFERENT body at the same id = the refusal
            // in the report (the batch continues)
            answer = XdAgentAccess.importData(storage, db.toString(),
                    importPayload("the substitute body"), 10);
            // the idempotent replay (the same body) = no failures
            idempotent = XdAgentAccess.importData(storage, db.toString(),
                    importPayload("the occupied body"), 10);
        } finally {
            storage.shutdown();
        }
        final List<Map<String, Object>> failures = castList(answer.get("failures"));
        assertEquals(1, failures.size(), "the collision lands in the failures: " + answer);
        final String cause = String.valueOf(failures.get(0).get("cause"));
        assertTrue(cause.contains("THE PARAGRAPH CONTENT COLLISION"), cause);
        assertTrue(castList(idempotent.get("failures")).isEmpty(), "the same-content replay"
                + " passes: " + idempotent);
    }

    @Test
    @DisplayName("the inspect integrity names the planted wounds: the empty body and the stale hash")
    public void theIntegrityWalkNamesTheWounds() throws Exception {
        IXdFileStorage storage = openRaw();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final DocumentEntry wounded = new DocumentEntry();
            wounded.setProject(ProjectEntry.COMMON_PROJECT);
            wounded.setSlug("wounded-doc");
            wounded.setTitle("the wound carrier");
            final DocumentParagraphEntry empty = paragraph("");
            empty.setId(600L);
            wounded.getParagraphs().add(empty);
            final DocumentParagraphEntry stale = paragraph("the real text");
            stale.setId(601L);
            stale.setContentHash(XdParagraphHashGuard.computeHash("the wrong text"));
            wounded.getParagraphs().add(stale);
            storage.save(wounded, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        storage = openRaw();
        final Map<String, Object> integrity;
        try {
            integrity = XdParagraphIntegrity.walk(storage, db.toString());
        } finally {
            storage.shutdown();
        }
        assertEquals(Boolean.FALSE, integrity.get("ok"), "the planted wounds = not ok: "
                + integrity);
        assertEquals(2, ((Number) integrity.get("errorCount")).intValue(), String.valueOf(integrity));
        final List<Map<String, Object>> errors = castList(integrity.get("errors"));
        assertTrue(String.valueOf(errors.get(0).get("problem")).contains("the body is empty"),
                "the empty-body wound named: " + errors.get(0));
        assertTrue(String.valueOf(errors.get(1).get("problem")).contains("the substitution"),
                "the substitution wound named: " + errors.get(1));
        assertEquals("wounded-doc", errors.get(0).get("doc"), "the wounds name the document");
    }

    @Test
    @DisplayName("the backfill CLI upgrades the legacy base and reports the count")
    public void theBackfillUpgradesTheLegacyRecords() throws Exception {
        IXdFileStorage storage = openRaw();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final DocumentParagraphEntry legacy = paragraph("the legacy text");
            legacy.setId(700L);
            legacy.setContentHash(null);
            storage.save(legacy, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // the CLI verb opens and closes its own instance (the lock freed between)
        final int exit = new XdToolsCli().run(new String[]{
                "paragraph-hash-backfill", db.toString()});
        assertEquals(0, exit, "the backfill exits clean");
        storage = openRaw();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final DocumentParagraphEntry loaded = storage.load(
                    DocumentParagraphEntry.class, 700L, tx);
            storage.rollbackTransaction(tx);
            assertEquals(XdParagraphHashGuard.computeHash("the legacy text"),
                    loaded.getContentHash(), "the backfill hashed the legacy record");
        } finally {
            storage.shutdown();
        }
    }

    // ── the harness ───────────────────────────────────────────────────────────────────────

    private IXdFileStorage openRaw() {
        return XdStorageProvider.newOrGetFileStorage("hashpin-raw-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
    }

    private static DocumentParagraphEntry paragraph(final String body) {
        final DocumentParagraphEntry paragraph = new DocumentParagraphEntry();
        paragraph.setTitle("body");
        paragraph.setBody(body);
        paragraph.setContentHash(XdParagraphHashGuard.computeHash(body));
        return paragraph;
    }

    private static Map<String, Object> importPayload(final String body) {
        final Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", 500L);
        fields.put("title", "body");
        fields.put("body", body);
        fields.put("contentHash", XdParagraphHashGuard.computeHash(body));
        final Map<String, Object> item = new LinkedHashMap<>();
        item.put("fields", fields);
        final Map<String, Object> clazz = new LinkedHashMap<>();
        clazz.put("class", "io.github.xdstorage.model.DocumentParagraphEntry");
        clazz.put("items", List.of(item));
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("classes", List.of(clazz));
        return payload;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castList(final Object raw) {
        return (List<Map<String, Object>>) raw;
    }

    private static String call(final int id, final String tool, final String argumentsJson) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + argumentsJson + "}}";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> replyOf(final String line) {
        final Map<String, Object> reply =
                (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertNotNull(result, "the result present: " + line);
        final List<Object> content = (List<Object>) result.get("content");
        assertNotNull(content, "the content present: " + line);
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", ((Map<String, Object>) content.get(0)).get("text"));
        out.put("isError", result.get("isError"));
        return out;
    }
}
