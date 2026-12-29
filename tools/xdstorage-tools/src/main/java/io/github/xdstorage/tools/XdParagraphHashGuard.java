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

import io.github.xdstorage.model.DocumentParagraphEntry;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * THE PARAGRAPH CONTENT-COLLISION GUARD (the collab design kb-paragraph-hash-design,
 * the implementation task kb-paragraph-hash-implementation slice 1): the paragraph
 * identity is the positional engine id, and an id collision used to SUBSTITUTE the
 * body silently (the 26.12 allocator wound — the Ousterhout overview carried a
 * Spring text). The hash binds the identity to the content so the next collision
 * is loud within one write instead of loud within a week of forensics.
 *
 * <p>THE CONTRACT (the design part 2): the save targeting an id that already holds
 * a record — the hash equal = the IDEMPOTENT rewrite allowed (the retry-safe
 * semantics); the hash mismatch = THE LOUD REFUSAL naming both hashes; either
 * hash absent (the legacy records) = the full-content comparison fallback (the
 * design part 3 — no schema break). The guard is the detector, not the healer:
 * the healer = the occupancy-verified allocation (the engine, landed 0c0d64ca)
 * and the id-index insert refusals.</p>
 *
 * <p>THE CONSUMERS: the import/restore flow (the only surface that deliberately
 * writes paragraphs at explicit ids — the collision replay surface) and the
 * /inspect integrity walk (the audit phase). The auto-id write sequences
 * (memory_write etc.) SET the hashes; their collision protection rides the
 * allocator + the id-index.</p>
 */
public final class XdParagraphHashGuard {

    private XdParagraphHashGuard() {
    }

    /** The SHA-256 hex over the exact stored body bytes; the null body = the null
     * hash (the identity of nothing). No normalization: the stored body IS the
     * contract. */
    public static String computeHash(final String body) {
        if (body == null) {
            return null;
        }
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final byte[] bytes = digest.digest(body.getBytes(StandardCharsets.UTF_8));
            final StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (final byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (final java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is always available", impossible);
        }
    }

    /** The collision verdict over the paragraph records competing for one id.
     *  THE CALLER CONTRACT: invoke only when the target id is OCCUPIED (has());
     *  the silent return = the incoming is the IDENTICAL duplicate (the caller
     *  SKIPS the write — the re-run of the same restore = the no-op); the throw =
     *  THE LOUD COLLISION naming both hashes (or the legacy bodies).
     *
     * @param existing the record already sitting at the target id (may carry no
     *                 hash — the legacy shape)
     * @param incoming the record about to be written at the same id
     * @throws IllegalArgumentException on the content collision
     */
    public static void checkContentCollision(final DocumentParagraphEntry existing,
                                             final DocumentParagraphEntry incoming) {
        final String existingHash = existing == null ? null : existing.getContentHash();
        final String incomingHash = incoming == null ? null : incoming.getContentHash();
        if (existingHash != null && incomingHash != null) {
            if (existingHash.equals(incomingHash)) {
                return;   // the identical duplicate: the caller skips the write
            }
            throw new IllegalArgumentException("THE PARAGRAPH CONTENT COLLISION at id "
                    + (incoming == null ? null : incoming.getId()) + ": the existing record"
                    + " carries hash " + existingHash + " (body " + preview(existing.getBody())
                    + "), the incoming carries " + incomingHash + " (body "
                    + preview(incoming.getBody()) + ") — the write refused (the positional"
                    + " id is occupied by the different content; the allocator wound's"
                    + " signature — repair the base, never overwrite blindly)");
        }
        // the legacy fallback (the design part 3): either hash absent — the full
        // content comparison keeps the detector honest for the unhashed records
        final String existingBody = existing == null ? null : existing.getBody();
        final String incomingBody = incoming == null ? null : incoming.getBody();
        if (java.util.Objects.equals(existingBody, incomingBody)) {
            return;   // the legacy-equal duplicate: the caller skips the write
        }
        throw new IllegalArgumentException("THE PARAGRAPH CONTENT COLLISION at id "
                + (incoming == null ? null : incoming.getId()) + " (the legacy comparison —"
                + " the records carry no content hash): the existing body "
                + preview(existingBody) + " vs the incoming " + preview(incomingBody)
                + " — the write refused (the positional id is occupied by the different"
                + " content; backfill the hashes to upgrade the detection)");
    }

    private static String preview(final String body) {
        if (body == null) {
            return "null";
        }
        final String compact = body.replaceAll("\\s+", " ").trim();
        return compact.length() > 60 ? compact.substring(0, 60) + "…" : compact;
    }
}
