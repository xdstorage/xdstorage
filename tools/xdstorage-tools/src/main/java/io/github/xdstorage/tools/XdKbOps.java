package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.model.AgentInterOpLogEntry;
import io.github.xdstorage.model.AgentInterOpMemoryEntry;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskAcceptanceEntry;
import io.github.xdstorage.model.TaskParagraphEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.model.TaskLinkEntry;
import io.github.xdstorage.model.TaskStatus;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 60-KBMCP: THE KB MODEL OPS — the ergonomic write/read verbs over the KB domain
 * model (model.DocumentEntry / TaskEntry / TaskLinkEntry), the shared engine for
 * the agent surfaces (the MCP tools in {@link XdMcp}, the sidecar routes in
 * {@link XdSidecar}). The RETARGET of the memory_* family: the flat notes became
 * the documents — the same tool names keep the agents' habits, the semantics grow
 * (the paragraphs, the labels, the graph edges, the acceptances).
 *
 * <p>THE CONTRACTS: the deep read hydrates the lazy paragraphs INSIDE its own
 * transaction (the getter resolves through the thread-bound tx — outside it the
 * load fails rollback-only); the writes ride ONE transaction each (the load →
 * the mutate → the cascade update = the tool pattern); the unique slugs veto the
 * duplicates loudly (the engine's by_slug/by_title uniques); the identity of an
 * edge = the from/to pair (no slug of its own).</p>
 */
public final class XdKbOps {

    /** The KB class names — the single source for every agent surface. */
    public static final String DOCS = "DocumentEntry";
    public static final String TASKS = "TaskEntry";
    public static final String LINKS = "TaskLinkEntry";

    private XdKbOps() {
    }

    private static XdStorageSearchQuery eq(final Object value) {
        return new XdStorageSearchQuery(
                new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, value), null);
    }

    /** THE DEEP READ: the document by slug (or the id — the direct) with the
     *  paragraphs hydrated. The miss = the honest hint, never a guess. The LENIENT
     *  class resolution: an undeclared class (the fresh base) answers found:false
     *  with the hint — the reads never throw the trust-gate error at the agent. */
    public static Map<String, Object> readDocument(final IXdFileStorage storage, final String folder,
                                                   final String slug, final Long id) throws Exception {
        return readDocument(storage, folder, slug, id, null, null, null, null);
    }

    /** 78 AGENTUX (the owner's approved paging): {paragraph_from, paragraph_limit}
     *  — the 0-based paragraph window. */
    public static Map<String, Object> readDocument(final IXdFileStorage storage, final String folder,
                                                   final String slug, final Long id,
                                                   final Integer paragraphFrom,
                                                   final Integer paragraphLimit) throws Exception {
        return readDocument(storage, folder, slug, id, paragraphFrom, paragraphLimit, null, null);
    }

    /** 80 KBFRICTION F1b (the owner's «доделай всё»): {char_offset, char_limit} —
     *  THE CHAR WINDOW over the concatenated paragraph bodies. WHY: the tools'
     *  corpus = ONE giant paragraph per note (docWrite puts the body =
     *  paragraphs[0]; the append joins the last), so the 78 paragraph paging
     *  delivers a one-paragraph note WHOLE — the user's longest = 346K in one
     *  paragraph. The char window slices the flat text regardless of the
     *  paragraph structure; the honest totals + the next-offset hint. The nulls
     *  = the whole document. One window at a time (the paragraph args and the
     *  char args together refuse). */
    public static Map<String, Object> readDocument(final IXdFileStorage storage, final String folder,
                                                   final String slug, final Long id,
                                                   final Integer paragraphFrom,
                                                   final Integer paragraphLimit,
                                                   final Integer charOffset,
                                                   final Integer charLimit) throws Exception {
        return readDocument(storage, folder, slug, id, paragraphFrom, paragraphLimit, charOffset, charLimit,
                "metadata");
    }

    /** 88 IMAGES (the external user's feedback — «нефиг по папкам гулять»): the
     *  paragraphs carry the image METADATA by default (the hash, the mime, the
     *  size — the bytes stay behind), includeImages="data" inlines the data-URLs
     *  (the caller's explicit choice — the base64 costs the context). */
    public static Map<String, Object> readDocument(final IXdFileStorage storage, final String folder,
                                                   final String slug, final Long id,
                                                   final Integer paragraphFrom,
                                                   final Integer paragraphLimit,
                                                   final Integer charOffset,
                                                   final Integer charLimit,
                                                   final String includeImages) throws Exception {
        if (charOffset != null && paragraphFrom != null
                || charOffset != null && paragraphLimit != null
                || charLimit != null && paragraphFrom != null) {
            throw new IllegalArgumentException("one window at a time — use the paragraph args"
                    + " (paragraph_from/paragraph_limit) OR the char args"
                    + " (char_offset/char_limit), not both");
        }
        final Class<?> cl;
        try {
            cl = XdAgentAccess.trustedClass(folder, DOCS);
        } catch (final Exception undeclared) {
            final Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("found", Boolean.FALSE);
            answer.put("hint", DOCS + " is not declared in this base yet (nothing saved) —"
                    + " memory_write creates the first document");
            return answer;
        }
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            DocumentEntry doc = null;
            if (id != null && id != 0L) {
                final Object loaded = storage.load(cl, id, tx);
                doc = loaded instanceof DocumentEntry ? (DocumentEntry) loaded : null;
            } else if (slug != null && !slug.isBlank()) {
                final Collection<?> found = storage.load(cl, "by_slug", eq(slug), tx);
                doc = found.isEmpty() ? null : (DocumentEntry) found.iterator().next();
            }
            if (doc == null) {
                storage.rollbackTransaction(tx);
                final Map<String, Object> answer = new LinkedHashMap<>();
                answer.put("found", Boolean.FALSE);
                answer.put("hint", "no " + DOCS + " with slug '" + slug + "' — use memory_search"
                        + " (by tags or text) to find the slug first");
                return answer;
            }
            final Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("found", Boolean.TRUE);
            final int total = doc.getParagraphs() == null ? 0 : doc.getParagraphs().size();
            // 80 F1b: the CONCAT-INCLUSIVE size — the char window's universe (the
            // paragraphs joined by the blank line) = what the agent actually reads;
            // the sum-without-separators would disagree with charTotal
            final StringBuilder sizeConcat = new StringBuilder();
            for (final DocumentParagraphEntry p : doc.getParagraphs()) {
                if (sizeConcat.length() > 0) {
                    sizeConcat.append("\n\n");
                }
                if (p.getBody() != null) {
                    sizeConcat.append(p.getBody());
                }
            }
            final long bodyChars = sizeConcat.length();
            answer.put("bodyChars", Long.valueOf(bodyChars));
            // 80 F1b: THE CHAR WINDOW (the flat concatenated text)
            if (charOffset != null || charLimit != null) {
                final StringBuilder concat = new StringBuilder();
                for (final DocumentParagraphEntry p : doc.getParagraphs()) {
                    if (concat.length() > 0) {
                        concat.append("\n\n");
                    }
                    if (p.getBody() != null) {
                        concat.append(p.getBody());
                    }
                }
                final int totalChars = concat.length();
                final int off = Math.max(0, Math.min(charOffset == null ? 0 : charOffset, totalChars));
                final int len = charLimit == null || charLimit < 0
                        ? totalChars - off : Math.min(charLimit, totalChars - off);
                answer.remove("record");
                answer.put("charWindow", concat.substring(off, off + len));
                answer.put("charTotal", Integer.valueOf(totalChars));
                answer.put("charOffset", Integer.valueOf(off));
                answer.put("charDelivered", Integer.valueOf(len));
                if (off + len < totalChars) {
                    answer.put("charsTruncated", Boolean.TRUE);
                    answer.put("hint", "the chars " + (off + len) + ".." + totalChars
                            + " not delivered — the next window: char_offset=" + (off + len));
                }
                storage.rollbackTransaction(tx);
                return answer;
            }
            if (paragraphFrom != null || paragraphLimit != null) {
                final int from = Math.max(0, Math.min(paragraphFrom == null ? 0 : paragraphFrom, total));
                final int limit = paragraphLimit == null || paragraphLimit < 0
                        ? total - from : Math.min(paragraphLimit, total - from);
                answer.put("record", deepMap(doc, tx, from, from + limit, includeImages, folder));
                answer.put("paragraphsTotal", Integer.valueOf(total));
                answer.put("paragraphsDelivered", Integer.valueOf(limit));
                if (from + limit < total) {
                    answer.put("paragraphsTruncated", Boolean.TRUE);
                    answer.put("hint", "the paragraphs " + (from + limit) + ".." + total
                            + " not delivered — the next window: paragraph_from=" + (from + limit));
                }
            } else {
                answer.put("record", deepMap(doc, tx, 0, total, includeImages, folder));
                answer.put("paragraphsTotal", Integer.valueOf(total));
            }
            storage.rollbackTransaction(tx);
            return answer;
        } catch (final Exception failure) {
            storage.rollbackTransaction(tx);
            throw failure;
        }
    }

    /** 80 F1a: the body split at the sentence boundaries — the chunks ≤ the target,
     *  the cut falls back to the hard slice when no sentence end sits in the
     *  reasonable range (the pathological no-boundary text). */
    static List<String> splitBody(final String body, final int target) {
        if (body.length() <= target) {
            return List.of(body);
        }
        final List<String> out = new ArrayList<>();
        int start = 0;
        while (start < body.length()) {
            int end = Math.min(start + target, body.length());
            if (end < body.length()) {
                int cut = -1;
                for (int i = end - 1; i > start + target / 2; i--) {
                    final char c = body.charAt(i);
                    if (c == '.' || c == '!' || c == '?' || c == '\n') {
                        cut = i + 1;
                        break;
                    }
                }
                if (cut > start) {
                    end = cut;
                }
            }
            final String piece = body.substring(start, end).trim();
            if (!piece.isEmpty()) {
                out.add(piece);
            }
            start = end;
        }
        return out;
    }

    /** 88 IMAGES: the single paragraph's image as the data-URL — the direct
     *  fetch the external user asked for («storage_read_blob(paragraphId)»).
     *  The cap 4 MB: the bigger blobs = the context budget killer; the refusal
     *  names the size and the alternative (the record's metadata path). */
    public static Map<String, Object> readImage(final IXdFileStorage storage, final String folder,
                                                final Long paragraphId) throws Exception {
        final Map<String, Object> answer = new LinkedHashMap<>();
        if (paragraphId == null || paragraphId <= 0) {
            answer.put("found", Boolean.FALSE);
            answer.put("hint", "needs the paragraph id (the positive long) — take it from"
                    + " memory_read's paragraphs[].id");
            return answer;
        }
        final Class<?> pcl;
        try {
            pcl = XdAgentAccess.trustedClass(folder, "DocumentParagraphEntry");
        } catch (final Exception undeclared) {
            answer.put("found", Boolean.FALSE);
            answer.put("hint", "DocumentParagraphEntry is not declared in this base");
            return answer;
        }
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Object loaded = storage.load(pcl, paragraphId, tx);
            if (!(loaded instanceof DocumentParagraphEntry)) {
                answer.put("found", Boolean.FALSE);
                answer.put("hint", "no paragraph with id " + paragraphId);
                return answer;
            }
            final DocumentParagraphEntry p = (DocumentParagraphEntry) loaded;
            if (p.getImage() == null || p.getImage().length == 0) {
                answer.put("found", Boolean.FALSE);
                answer.put("hint", "the paragraph " + paragraphId + " carries no image");
                return answer;
            }
            if (p.getImage().length > 4 * 1024 * 1024) {
                answer.put("found", Boolean.FALSE);
                answer.put("hint", "the image is " + p.getImage().length + " bytes — over the 4 MB"
                        + " data-URL cap; read it via the blob file (the hash rides the record)");
                return answer;
            }
            final String mime = p.getImageMime() == null || p.getImageMime().isBlank()
                    ? "application/octet-stream" : p.getImageMime();
            answer.put("found", Boolean.TRUE);
            answer.put("paragraphId", paragraphId);
            answer.put("title", p.getTitle());
            answer.put("mime", mime);
            answer.put("bytes", p.getImage().length);
            answer.put("dataUrl", "data:" + mime + ";base64,"
                    + java.util.Base64.getEncoder().encodeToString(p.getImage()));
            return answer;
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    /** 80 F4: the first-sentence summary — the first sentence (or the first 160
     *  chars, whichever shorter) + the ellipsis when the body continues. */
    static String summarize(final String body) {
        final String flat = body.strip().replaceAll("\\s+", " ");
        final int dot = flat.indexOf(". ");
        final String first = dot > 0 ? flat.substring(0, dot + 1) : flat;
        if (first.length() <= 160) {
            return first.equals(flat) ? first : first + " …";
        }
        return flat.substring(0, 157) + "…";
    }

    /** The shallow recordMap + THE PARAGRAPHS hydrated (the title+body maps) — the
     *  lazy getter fires inside the caller's tx (the thread-bound contract). */
    private static Map<String, Object> deepMap(final DocumentEntry doc,
                                               final IXdStorageTransaction tx,
                                               final int from, final int to,
                                               final String includeImages,
                                               final String folder) throws Exception {
        final Map<String, Object> map = XdAgentAccess.recordMap(DocumentEntry.class, doc);
        final List<Map<String, Object>> paragraphs = new ArrayList<>();
        final List<DocumentParagraphEntry> all = doc.getParagraphs();
        final io.github.xdstorage.blob.XdStorageBlobStore blobs =
                io.github.xdstorage.blob.XdStorageBlobStore.forFolder(folder);
        for (int i = from; all != null && i < Math.min(to, all.size()); i++) {
            final DocumentParagraphEntry p = all.get(i);
            final Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("id", p.getId());
            pm.put("title", p.getTitle());
            pm.put("body", p.getBody());
            // 78: the per-paragraph size — the agent budgets the next window
            pm.put("bodyChars", p.getBody() == null ? 0 : p.getBody().length());
            // 88 IMAGES: the paragraph's illustration surfaces as the METADATA
            // (the hash + the mime + the size) or the inline data-URL — the bytes
            // never ride uninvited (the agent's context budget)
            if (p.getImage() != null && p.getImage().length > 0) {
                final String mime = p.getImageMime() == null || p.getImageMime().isBlank()
                        ? "application/octet-stream" : p.getImageMime();
                pm.put("hasImage", Boolean.TRUE);
                pm.put("imageMime", mime);
                pm.put("imageHash", blobs.hashOf(p.getImage()));
                pm.put("imageBytes", p.getImage().length);
                if ("data".equals(includeImages)) {
                    pm.put("imageUrl", "data:" + mime + ";base64,"
                            + java.util.Base64.getEncoder().encodeToString(p.getImage()));
                }
            }
            paragraphs.add(pm);
        }
        map.put("paragraphs", paragraphs);
        return map;
    }

    /** THE DOC WRITE (gated): {slug, description?, body?, tags?, author?} → the
     *  document in the common project, the body = paragraphs[0]. The unique-slug
     *  veto refuses the duplicates (the engine's by_slug unique). */
    public static Map<String, Object> docWrite(final IXdFileStorage storage, final String folder,
                                               final Map<String, Object> args) throws Exception {
        final String slug = String.valueOf(args.get("slug"));
        if (slug == null || slug.isBlank() || "null".equals(slug)) {
            throw new IllegalArgumentException("doc write needs the slug (the unique identity)");
        }
        // THE BIRTH ASK (the base declarative contract): the write accepts the
        // base's purpose — the first write asks «what is this base for?»
        final String purposeUsed = normalizePurpose(args.get("purpose"));
        boolean purposeDeclared = false;
        final DocumentEntry doc = new DocumentEntry();
        // THE EXPLICIT-ID HONORING (the same contract as the generic write): the
        // id passed and non-zero = set verbatim (the sparse id spaces need the
        // operator-chosen ids — the allocator's Hi-Lo block can land inside the
        // migrated legacy ids); absent/zero = the engine allocation.
        final Object explicitId = args.get("id");
        if (explicitId != null) {
            try {
                final long value = Long.parseLong(String.valueOf(explicitId).trim());
                if (value != 0L) {
                    doc.setId(value);
                }
            } catch (final NumberFormatException ignored) {
                // the non-numeric id = the engine allocation (the tolerant coercion)
            }
        }
        doc.setProject(ProjectEntry.COMMON_PROJECT);
        doc.setSlug(slug.trim());
        // 78 AGENTUX: the timestamps set at the write (the user's report: every
        // note carried null); the update path refreshes `updated` as before
        doc.setCreated(java.time.LocalDateTime.now());
        doc.setUpdated(doc.getCreated());
        // QWENFIXES #2 (kb-improvements-proposal-qwen id=2008): the type and the title
        // are SETTABLE — the enum types (PROPOSAL/DESIGN/ANALYSIS/GUIDE/…) were
        // unreachable and every note defaulted to NOTE with the title = the slug.
        // The unknown type = the loud refusal naming the valid values.
        final Object typeArg = args.get("type");
        if (typeArg != null && !"null".equals(String.valueOf(typeArg))
                && !String.valueOf(typeArg).isBlank()) {
            try {
                doc.setType(io.github.xdstorage.model.DocumentType.valueOf(
                        String.valueOf(typeArg).trim().toUpperCase(java.util.Locale.ROOT)));
            } catch (final IllegalArgumentException unknownType) {
                throw new IllegalArgumentException("unknown DocumentType '" + typeArg
                        + "' — the valid values: "
                        + java.util.Arrays.toString(io.github.xdstorage.model.DocumentType.values()));
            }
        } else {
            doc.setType(io.github.xdstorage.model.DocumentType.NOTE);
        }
        final Object titleArg = args.get("title");
        if (titleArg != null && !"null".equals(String.valueOf(titleArg))
                && !String.valueOf(titleArg).isBlank()) {
            doc.setTitle(String.valueOf(titleArg).trim());
        } else {
            doc.setTitle(slug.trim());
        }
        final Object description = args.get("description");
        if (description != null && !"null".equals(String.valueOf(description))) {
            doc.setDescription(String.valueOf(description));
        }
        final LinkedHashSet<String> labels = new LinkedHashSet<>();
        final Object tags = args.get("labels");
        // 88-FIX: the labels arrive BOTH as a JSON array (the agent clients) and as
        // the CSV string (the curl/script clients). The old shape String.valueOf'ed
        // the List into "[a, b]" and split it — the brackets stuck to the first and
        // the last label ("[личность", "психология]"). Both forms parse properly now.
        if (tags instanceof List) {
            for (final Object tag : (List<?>) tags) {
                final String s = String.valueOf(tag).trim();
                if (!s.isBlank()) {
                    labels.add(s);
                }
            }
        } else if (tags != null && !String.valueOf(tags).isBlank()) {
            String csv = String.valueOf(tags).trim();
            if (csv.startsWith("[")) {
                csv = csv.substring(1);
            }
            if (csv.endsWith("]")) {
                csv = csv.substring(0, csv.length() - 1);
            }
            for (final String tag : csv.split(",")) {
                if (!tag.isBlank()) {
                    labels.add(tag.trim());
                }
            }
        }
        doc.setLabels(new ArrayList<>(labels));
        final Object author = args.get("author");
        if (author != null && !"null".equals(String.valueOf(author))) {
            doc.setAuthor(String.valueOf(author));
        }
        final Object body = args.get("body");
        if (body != null && !String.valueOf(body).isBlank()) {
            // 80 KBFRICTION F1a: the LONG BODY SPLIT — the tools' corpus used to be
            // one giant paragraph per note (the 346K blob), which defeated the 78
            // paragraph paging; the bodies over ~3000 chars split at the sentence
            // boundaries into the readable paragraphs. The title stays «body» (the
            // address = the index, as everywhere).
            for (final String chunk : splitBody(String.valueOf(body), 3000)) {
                final DocumentParagraphEntry paragraph = new DocumentParagraphEntry();
                paragraph.setTitle("body");
                paragraph.setBody(chunk);
                // THE CONTENT IDENTITY (the collab kb-paragraph-hash-implementation):
                // every KB-written paragraph carries the content hash — the positional
                // id alone cannot detect the allocator collision
                paragraph.setContentHash(XdParagraphHashGuard.computeHash(chunk));
                doc.getParagraphs().add(paragraph);
            }
            // 80 KBFRICTION F4 (QWEN's «auto-summaries»): the description carries the
            // first-sentence summary — the search cards and the task lists gain the
            // density without the full read; the explicit description always wins.
            if (doc.getDescription() == null || doc.getDescription().isBlank()) {
                doc.setDescription(summarize(String.valueOf(body)));
            }
        }
        // THE SEARCH MIRROR (the field's contract: «XdKbOps rebuilds the mirror at
        // the write/addition» — the rebuild code was lost in the refactoring waves;
        // restored 2026-12-28, the task 16 follow-up): the searchText = the
        // description + the paragraph bodies; the FTS embeds the field at the save,
        // the body search lives here.
        doc.syncSearchText();
        // THE SPARSE-SPACE COLLISION RETRY (the live KB base, 2026-12-18): the
        // allocator's Hi-Lo block lands INSIDE the migrated legacy ids on this
        // base and the engine's save retry covers the «is exists» family only —
        // the cache insert refuses with «concurrent modification» and the
        // SingleObject branch has no retry loop at all (the references entry
        // stages first). THE TOOLS-LAYER RETRY: EACH ATTEMPT = ITS OWN
        // TRANSACTION — the collision rolls the attempt back cleanly (no staged
        // litter for the refused id) and the id bumps from the refusal's number.
        // The engine round = filed (62 plan).
        // the user-chosen id never auto-retries (the honest veto surfaces); the
        // AUTO path retries — the engine BACKFILLS the generated id into the
        // instance BEFORE the insert refuses, so doc.getId() is NOT null by the
        // catch time (the trap caught live 2026-12-19)
        final boolean userChosen = doc.getId() != null;
        int attempt = 0;
        while (true) {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                // the common-project guarantee rides INSIDE the attempt (the
                // idempotent: the re-save = the same-record update); THE BIRTH
                // ASK: the birth records the declared purpose or births with the
                // loud not-declared marker
                purposeDeclared = ensureCommonProject(storage, tx, purposeUsed);
                doc.syncSearchText();
                storage.save(doc, tx);
                storage.commitTransaction(tx);
                break;
            } catch (final Exception failure) {
                final String message = String.valueOf(failure.getMessage());
                final java.util.regex.Matcher occupied = java.util.regex.Pattern
                        .compile("with id (\\d+)").matcher(message);
                final boolean collision = message.contains("concurrent modification")
                        || message.contains("is exists")
                        || message.contains("double insert");
                try {
                    storage.rollbackTransaction(tx);
                } catch (final Exception ignored) {
                    // the dead tx rolls itself
                }
                if (collision && attempt < 8 && !userChosen && occupied.find()) {
                    attempt++;
                    // THE ALLOCATOR FIX (the collab allocator-block-hole-reuse):
                    // НЕ прыгать на KB-era floor вручную — очистить id и дать
                    // движку сгенерить заново (rescan engaged на 5-й попытке
                    // движка → скан с головы → probe перепрыгнет занятые,
                    // найдёт дырку). Старый код прыгал в KB-era 2000+ и там
                    // застревал (занятые KB-era от прежних загрузок).
                    doc.setId(null);
                    continue;
                }
                // the exhausted-retry marker: the caller sees HOW the write died
                // (the allocator gaps on the sparse legacy id spaces — the engine
                // round filed; this tools-layer retry = the self-healing shim)
                throw new io.github.xdstorage.exceptions.XdStorageException(
                        "[doc-write retry " + attempt + " exhausted, last id "
                                + doc.getId() + "] " + message, failure);
            }
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("ok", Boolean.TRUE);
        answer.put("op", "doc-write");
        answer.put("class", DOCS);
        answer.put("id", doc.getId());
        answer.put("slug", doc.getSlug());
        answer.put("paragraphs", doc.getParagraphs().size());
        // THE BASE DECLARATIVE CONTRACT (the owner's order): the write answers
        // the base's purpose state — the declared purpose echoes; the undeclared
        // carries the loud hint, never a silent blank
        answer.put("base_purpose", purposeDeclared ? purposeUsed : null);
        if (!purposeDeclared) {
            answer.put("base_purpose_hint", XdBaseContract.purposeWarning()
                    + " The birth ask: pass purpose=\"…\" on any memory_write, or run"
                    + " the base-init flow.");
        }
        return answer;
    }

    /** THE BIRTH ASK (the base declarative contract): the common project's birth
     *  either records the declared purpose (the caller's answer to «what is this
     *  base for?») or births with the loud not-declared marker. The later writes
     *  accept the purpose too (the declaration accepted at any moment). The
     *  return = whether the base's purpose stands declared. */
    private static boolean ensureCommonProject(final IXdFileStorage storage,
                                               final IXdStorageTransaction tx,
                                               final String purpose) throws Exception {
        final ProjectEntry existing = storage.load(ProjectEntry.class, "common", tx);
        final boolean declared = purpose != null && !purpose.isBlank();
        if (existing == null) {
            final ProjectEntry project = new ProjectEntry("common", "common");
            project.setDescription(declared ? purpose.trim() : XdBaseContract.purposeWarning());
            storage.save(project, tx);
            return declared;
        }
        if (declared && !isPurposeDeclared(existing)) {
            existing.setDescription(purpose.trim());
            storage.update(existing, tx);
            return true;
        }
        return isPurposeDeclared(existing);
    }

    /** The tolerant purpose coercion: null/"null"/blank = null (the undeclared). */
    private static String normalizePurpose(final Object raw) {
        if (raw == null || "null".equals(String.valueOf(raw))) {
            return null;
        }
        final String value = String.valueOf(raw).trim();
        return value.isEmpty() ? null : value;
    }

    /** The purpose stands declared = the description present and not the
     *  standard not-declared marker (the old bases carry the blank — the ask
     *  keeps riding until the declaration lands). */
    private static boolean isPurposeDeclared(final ProjectEntry project) {
        final String description = project.getDescription();
        return description != null && !description.isBlank()
                && !description.equals(XdBaseContract.purposeWarning());
    }

    /** THE SEMANTIC UPDATE: append_body lands at the END of the last paragraph (the
     *  review-report style, the QWEN contract); add_labels = the comma names into
     *  labels. The whole-record cascade update, one tx. */
    public static Map<String, Object> docUpdate(final IXdFileStorage storage, final String folder,
                                                final String slug, final String appendBody,
                                                final Object addLabelsCsv) throws Exception {
        // the throw ONLY when BOTH channels are empty (the inverted shape broke the
        // append-only updates — the MCP shell test caught it immediately)
        final boolean appendGiven = appendBody != null && !appendBody.isBlank();
        final boolean labelsGiven = addLabelsCsv != null
                && !String.valueOf(addLabelsCsv).isBlank();
        if (!appendGiven && !labelsGiven) {
            throw new IllegalArgumentException("nothing to update — pass append_body and/or add_labels");
        }
        final Class<?> cl = XdAgentAccess.trustedClass(folder, DOCS);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Collection<?> found = storage.load(cl, "by_slug", eq(slug), tx);
            DocumentEntry doc = found.isEmpty() ? null : (DocumentEntry) found.iterator().next();
            boolean deepScanResolved = false;
            if (doc == null) {
                // THE READ-YOUR-WRITES FALLBACK (the collab api-read-your-writes,
                // the memo's narrowed variant d): the folded by_slug index lags the
                // freshest writes in the multi-process shapes the write relay does
                // not cover — resolve through the record scan before refusing (the
                // data layer sees the journal tail), never on the index alone.
                final Collection<?> scanned = storage.load(cl,
                        r -> r instanceof DocumentEntry
                                && slug.equals(((DocumentEntry) r).getSlug()), tx);
                doc = scanned.isEmpty() ? null : (DocumentEntry) scanned.iterator().next();
                deepScanResolved = doc != null;
            }
            if (doc == null) {
                storage.rollbackTransaction(tx);
                throw new IllegalArgumentException("no " + DOCS + " with slug '" + slug
                        + "' — nothing to update; save it first with memory_write"
                        + " (the folded view may lag — the deep read sees everything"
                        + " immediately)");
            }
            if (deepScanResolved) {
                // honest provenance: this update landed through the scan, not the index
                System.err.println("[kb-update] the slug '" + slug
                        + "' resolved via the deep scan — the folded index lagged");
            }
            final List<DocumentParagraphEntry> paragraphs = doc.getParagraphs();
            if (appendBody != null && !appendBody.isBlank()) {
                if (paragraphs.isEmpty()) {
                    final DocumentParagraphEntry paragraph = new DocumentParagraphEntry();
                    paragraph.setTitle("body");
                    paragraph.setBody(appendBody);
                    paragraph.setContentHash(XdParagraphHashGuard.computeHash(appendBody));
                    paragraphs.add(paragraph);
                } else {
                    final DocumentParagraphEntry last = paragraphs.get(paragraphs.size() - 1);
                    last.setBody(last.getBody() == null || last.getBody().isEmpty()
                            ? appendBody : last.getBody() + "\n\n" + appendBody);
                    // THE CONTENT IDENTITY: the mutated paragraph rehashes — the hash
                    // must always describe the exact stored body
                    last.setContentHash(XdParagraphHashGuard.computeHash(last.getBody()));
                }
            }
            if (addLabelsCsv != null && !String.valueOf(addLabelsCsv).isBlank()) {
                final List<String> labels = doc.getLabels() == null
                        ? new ArrayList<>() : new ArrayList<>(doc.getLabels());
                // 88-FIX: both the JSON-array and the CSV forms parse clean
                if (addLabelsCsv instanceof List) {
                    for (final Object tag : (List<?>) addLabelsCsv) {
                        final String s = String.valueOf(tag).trim();
                        if (!s.isBlank()) {
                            labels.add(s);
                        }
                    }
                } else {
                    String csv = String.valueOf(addLabelsCsv).trim();
                    if (csv.startsWith("[")) {
                        csv = csv.substring(1);
                    }
                    if (csv.endsWith("]")) {
                        csv = csv.substring(0, csv.length() - 1);
                    }
                    for (final String label : csv.split(",")) {
                        if (!label.isBlank()) {
                            labels.add(label.trim());
                        }
                    }
                }
                doc.setLabels(labels);
            }
            doc.syncSearchText();
            doc.setUpdated(java.time.LocalDateTime.now());
            storage.update(doc, tx);
            storage.commitTransaction(tx);
            final Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("ok", Boolean.TRUE);
            answer.put("op", "doc-update");
            answer.put("class", DOCS);
            answer.put("slug", slug);
            answer.put("paragraphs", paragraphs.size());
            answer.put("labels", doc.getLabels());
            return answer;
        } catch (final Exception failure) {
            storage.rollbackTransaction(tx);
            throw failure;
        }
    }

    /** THE EDGE (gated): {from, to, to_kind?, kind?, note?} → the TaskLinkEntry
     *  record (the identity = the from/to pair). The defaults: DOC + RELATES_TO
     *  (the honest extractor default — the LinkKind contract). */
    public static Map<String, Object> linkAdd(final IXdFileStorage storage, final String folder,
                                              final Map<String, Object> args) throws Exception {
        final String from = String.valueOf(args.get("from"));
        final String to = String.valueOf(args.get("to"));
        if (from == null || from.isBlank() || "null".equals(from)
                || to == null || to.isBlank() || "null".equals(to)) {
            throw new IllegalArgumentException("the edge needs from + to (the identity = the pair)");
        }
        final TaskLinkEntry edge = new TaskLinkEntry();
        edge.setFromSlug(from.trim());
        edge.setToSlug(to.trim());
        final Object toKind = args.get("to_kind");
        edge.setToKind(toKind == null ? io.github.xdstorage.model.TargetKind.DOC
                : io.github.xdstorage.model.TargetKind.valueOf(String.valueOf(toKind)
                        .trim().toUpperCase(Locale.ROOT)));
        final Object kind = args.get("kind");
        edge.setKind(kind == null ? io.github.xdstorage.model.LinkKind.RELATES_TO
                : io.github.xdstorage.model.LinkKind.valueOf(String.valueOf(kind)
                        .trim().toUpperCase(Locale.ROOT)));
        final Object note = args.get("note");
        if (note != null && !"null".equals(String.valueOf(note))) {
            edge.setNote(String.valueOf(note));
        }
        edge.setAuthor("agent");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(edge, tx);
            storage.commitTransaction(tx);
        } catch (final Exception failure) {
            storage.rollbackTransaction(tx);
            throw failure;
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("ok", Boolean.TRUE);
        answer.put("op", "link-add");
        answer.put("class", LINKS);
        answer.put("id", edge.getId());
        answer.put("from", edge.getFromSlug());
        answer.put("to", edge.getToSlug());
        answer.put("to_kind", edge.getToKind() == null ? null : edge.getToKind().name());
        answer.put("kind", edge.getKind() == null ? null : edge.getKind().name());
        return answer;
    }

    /** THE ACCEPTANCE (gated): op=add {slug, criteria} appends the checklist item;
     *  op=toggle {slug, index, done} flips one (the id-addressed child). The whole
     *  task cascade update, one tx. */
    public static Map<String, Object> acceptance(final IXdFileStorage storage, final String folder,
                                                 final Map<String, Object> args) throws Exception {
        final String slug = String.valueOf(args.get("slug"));
        final String op = String.valueOf(args.getOrDefault("op", "add"));
        final Class<?> cl = XdAgentAccess.trustedClass(folder, TASKS);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Collection<?> found = storage.load(cl, "by_slug", eq(slug), tx);
            if (found.isEmpty()) {
                storage.rollbackTransaction(tx);
                throw new IllegalArgumentException("no " + TASKS + " with slug '" + slug + "'");
            }
            final TaskEntry task = (TaskEntry) found.iterator().next();
            final List<TaskAcceptanceEntry> acceptances = task.getAcceptances();
            if ("add".equalsIgnoreCase(op)) {
                final Object criteria = args.get("criteria");
                if (criteria == null || String.valueOf(criteria).isBlank()) {
                    storage.rollbackTransaction(tx);
                    throw new IllegalArgumentException("acceptance add needs the criteria text");
                }
                final TaskAcceptanceEntry item = new TaskAcceptanceEntry();
                item.setCriteria(String.valueOf(criteria));
                acceptances.add(item);
            } else if ("toggle".equalsIgnoreCase(op)) {
                final int index = Integer.parseInt(String.valueOf(args.get("index")));
                final boolean done = Boolean.parseBoolean(String.valueOf(args.getOrDefault("done", "true")));
                if (index < 0 || index >= acceptances.size()) {
                    storage.rollbackTransaction(tx);
                    throw new IllegalArgumentException("index " + index + " out of range: the task has "
                            + acceptances.size() + " acceptance(s)");
                }
                acceptances.get(index).setDone(done);
            } else {
                storage.rollbackTransaction(tx);
                throw new IllegalArgumentException("the op must be add or toggle, got: " + op);
            }
            storage.update(task, tx);
            storage.commitTransaction(tx);
            final List<Map<String, Object>> rendered = new ArrayList<>();
            int i = 0;
            for (final TaskAcceptanceEntry item : acceptances) {
                final Map<String, Object> im = new LinkedHashMap<>();
                im.put("index", i++);
                im.put("done", item.isDone());
                im.put("criteria", item.getCriteria());
                rendered.add(im);
            }
            final Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("ok", Boolean.TRUE);
            answer.put("op", "acceptance-" + op.toLowerCase(Locale.ROOT));
            answer.put("slug", slug);
            answer.put("acceptances", rendered);
            return answer;
        } catch (final Exception failure) {
            storage.rollbackTransaction(tx);
            throw failure;
        }
    }

    /** THE TASK ADD (gated): {slug, train?, title, status?, labels?(csv), author?,
     *  body?} — creates the task in the common project with the paragraphs[0] = body.
     *  THE SPARSE-SPACE JUMP: on the collision family the id hops to the KB-era floor
     *  (max(occupied+1, 2000) + attempt) — the same shim as docWrite; each attempt =
     *  its own tx (the rollback cleans the staging). The duplicate slug = the loud
     *  veto. */
    public static Map<String, Object> taskAdd(final IXdFileStorage storage, final String folder,
                                              final Map<String, Object> args) throws Exception {
        final String slug = String.valueOf(args.get("slug"));
        if (slug == null || slug.isBlank() || "null".equals(slug)) {
            throw new IllegalArgumentException("task add needs the slug (the unique identity)");
        }
        final TaskEntry task = new TaskEntry();
        task.setProject(ProjectEntry.COMMON_PROJECT);
        task.setSlug(slug.trim());
        task.setTrain(String.valueOf(args.getOrDefault("train", "2.4.0")));
        task.setTitle(args.get("title") == null ? slug.trim() : String.valueOf(args.get("title")));
        final Object status = args.get("status");
        task.setStatus(status == null ? TaskStatus.OPEN
                : TaskStatus.valueOf(String.valueOf(status).trim().toUpperCase(Locale.ROOT)));
        final Object labels = args.get("labels");
        if (labels != null && !String.valueOf(labels).isBlank()) {
            final ArrayList<String> list = new ArrayList<>();
            for (final String label : String.valueOf(labels).split(",")) {
                if (!label.isBlank()) {
                    list.add(label.trim());
                }
            }
            task.setLabels(list);
        }
        final Object author = args.get("author");
        task.setAuthor(author == null ? "agent" : String.valueOf(author));
        if (args.get("statusNote") != null) {
            task.setStatusNote(String.valueOf(args.get("statusNote")));
        }
        final Object body = args.get("body");
        if (body != null && !String.valueOf(body).isBlank()) {
            final TaskParagraphEntry paragraph = new TaskParagraphEntry();
            paragraph.setTitle("body");
            paragraph.setBody(String.valueOf(body));
            task.setParagraphs(new ArrayList<>(List.of(paragraph)));
        }
        task.setAcceptances(new ArrayList<>());
        task.syncSearchText();

        // THE SPARSE-SPACE JUMP: the attempt = its own tx; on the collision family
        // the id hops to the KB-era floor (max(occupied+1, 2000) + attempt).
        final boolean userChosen = args.get("id") != null;
        Long explicitId = null;
        if (userChosen) {
            try {
                final long v = Long.parseLong(String.valueOf(args.get("id")).trim());
                if (v != 0L) {
                    explicitId = v;
                    task.setId(v);
                }
            } catch (final NumberFormatException ignored) {
                // the non-numeric id = the engine allocation
            }
        }
        // THE BIRTH ASK (the base declarative contract): the task-add births the
        // common project too — the same purpose ask as docWrite
        final String purposeUsed = normalizePurpose(args.get("purpose"));
        boolean purposeDeclared = false;
        int attempt = 0;
        while (true) {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                purposeDeclared = ensureCommonProject(storage, tx, purposeUsed);
                storage.save(task, tx);
                storage.commitTransaction(tx);
                break;
            } catch (final Exception failure) {
                final String message = String.valueOf(failure.getMessage());
                final java.util.regex.Matcher occupied = java.util.regex.Pattern
                        .compile("with id (\\d+)").matcher(message);
                final boolean collision = message.contains("concurrent modification")
                        || message.contains("is exists") || message.contains("double insert");
                try {
                    storage.rollbackTransaction(tx);
                } catch (final Exception ignored) {
                    // the dead tx rolls itself
                }
                if (collision && attempt < 8 && !userChosen && occupied.find()) {
                    attempt++;
                    task.setId(Math.max(Long.parseLong(occupied.group(1)) + 1, 2000L) + attempt);
                    continue;
                }
                throw failure;
            }
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("ok", Boolean.TRUE);
        answer.put("op", "task-add");
        answer.put("class", TASKS);
        answer.put("id", task.getId());
        answer.put("slug", task.getSlug());
        answer.put("status", task.getStatus() == null ? null : task.getStatus().name());
        answer.put("base_purpose", purposeDeclared ? purposeUsed : null);
        if (!purposeDeclared) {
            answer.put("base_purpose_hint", XdBaseContract.purposeWarning()
                    + " The birth ask: pass purpose=\"…\" on any memory_write/"
                    + " memory_task_add, or run the base-init flow.");
        }
        return answer;
    }

    /** THE TASK UPDATE (gated): {slug, append_body?, title?, status?, status_note?,
     *  labels?(csv, replace)} — the semantic update of an EXISTING task (the twin
     *  of docUpdate's channels). The gap this closes (2026-12-23, the Qwen
     *  verify-journal-entry-001 reminder): taskAdd accepts the body only at
     *  CREATE, acceptance touches only the checklist — the body/labels/status of
     *  a living task had NO verb, so a reminder's content could never move into
     *  the task. The whole-record cascade update, one tx; the acceptances stay
     *  anchored (the loaded graph mutates, the engine cascades). */
    public static Map<String, Object> taskUpdate(final IXdFileStorage storage, final String folder,
                                                 final Map<String, Object> args) throws Exception {
        final String slug = String.valueOf(args.get("slug"));
        if (slug == null || slug.isBlank() || "null".equals(slug)) {
            throw new IllegalArgumentException("task update needs the slug (the unique identity)");
        }
        final String appendBody = args.get("append_body") == null ? null
                : String.valueOf(args.get("append_body"));
        final boolean bodyGiven = appendBody != null && !appendBody.isBlank();
        final boolean titleGiven = args.get("title") != null && !String.valueOf(args.get("title")).isBlank();
        final boolean statusGiven = args.get("status") != null && !String.valueOf(args.get("status")).isBlank();
        final boolean noteGiven = args.get("status_note") != null
                && !String.valueOf(args.get("status_note")).isBlank();
        final boolean labelsGiven = args.get("labels") != null && !String.valueOf(args.get("labels")).isBlank();
        if (!bodyGiven && !titleGiven && !statusGiven && !noteGiven && !labelsGiven) {
            throw new IllegalArgumentException("nothing to update — pass append_body and/or title"
                    + " and/or status and/or status_note and/or labels");
        }
        final Class<?> cl = XdAgentAccess.trustedClass(folder, TASKS);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Collection<?> found = storage.load(cl, "by_slug", eq(slug), tx);
            if (found.isEmpty()) {
                storage.rollbackTransaction(tx);
                throw new IllegalArgumentException("no " + TASKS + " with slug '" + slug
                        + "' — nothing to update; create it first with memory_task_add");
            }
            final TaskEntry task = (TaskEntry) found.iterator().next();
            if (titleGiven) {
                task.setTitle(String.valueOf(args.get("title")));
            }
            if (statusGiven) {
                task.setStatus(TaskStatus.valueOf(String.valueOf(args.get("status"))
                        .trim().toUpperCase(Locale.ROOT)));
            }
            if (noteGiven) {
                task.setStatusNote(String.valueOf(args.get("status_note")));
            }
            if (labelsGiven) {
                final ArrayList<String> list = new ArrayList<>();
                for (final String label : String.valueOf(args.get("labels")).split(",")) {
                    if (!label.isBlank()) {
                        list.add(label.trim());
                    }
                }
                task.setLabels(list);
            }
            final List<TaskParagraphEntry> paragraphs = task.getParagraphs();
            if (bodyGiven) {
                if (paragraphs.isEmpty()) {
                    final TaskParagraphEntry paragraph = new TaskParagraphEntry();
                    paragraph.setTitle("body");
                    paragraph.setBody(appendBody);
                    paragraphs.add(paragraph);
                } else {
                    final TaskParagraphEntry last = paragraphs.get(paragraphs.size() - 1);
                    last.setBody(last.getBody() == null || last.getBody().isEmpty()
                            ? appendBody : last.getBody() + "\n\n" + appendBody);
                }
            }
            task.syncSearchText();
            task.setUpdated(java.time.LocalDateTime.now());
            storage.update(task, tx);
            storage.commitTransaction(tx);
            final Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("ok", Boolean.TRUE);
            answer.put("op", "task-update");
            answer.put("class", TASKS);
            answer.put("slug", slug);
            answer.put("status", task.getStatus() == null ? null : task.getStatus().name());
            answer.put("paragraphs", paragraphs.size());
            answer.put("acceptances", task.getAcceptances().size());
            answer.put("labels", task.getLabels());
            return answer;
        } catch (final Exception failure) {
            storage.rollbackTransaction(tx);
            throw failure;
        }
    }

    /** THE INTEROP LOG WRITE: {author, slug, message} -> AgentInterOpLogEntry.
     *  The append-only coordination log between agents. The slug = the unique
     *  identity (the veto on duplicates). The message = the FTS-searchable body
     *  via the agent_work_memory index. */
    public static Map<String, Object> interopLogWrite(final IXdFileStorage storage, final String folder,
                                                      final Map<String, Object> args) throws Exception {
        final String slug = String.valueOf(args.get("slug"));
        if (slug == null || slug.isBlank() || "null".equals(slug)) {
            throw new IllegalArgumentException("interop log write needs the slug (the unique identity)");
        }
        final AgentInterOpLogEntry entry = new AgentInterOpLogEntry();
        entry.setSlug(slug.trim());
        entry.setCreated(java.time.LocalDateTime.now());
        final Object author = args.get("author");
        if (author != null && !"null".equals(String.valueOf(author))) {
            entry.setAuthor(String.valueOf(author));
        }
        final Object message = args.get("message");
        if (message != null && !"null".equals(String.valueOf(message))) {
            entry.setMessage(String.valueOf(message));
        }
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(entry, tx);
            storage.commitTransaction(tx);
        } catch (final Exception saveFailure) {
            try { storage.rollbackTransaction(tx); } catch (final Exception ignored) {}
            throw saveFailure;
        }
        final Map<String, Object> answer = new java.util.LinkedHashMap<>();
        answer.put("ok", Boolean.TRUE);
        answer.put("op", "interop-log");
        answer.put("slug", slug.trim());
        answer.put("author", author == null ? null : String.valueOf(author));
        return answer;
    }

    /** THE INTEROP MEMORY WRITE: {author, slug, nodes} -> AgentInterOpMemoryEntry.
     *  The shared working memory between agents — the graph nodes, the current
     *  state, the claims. The FTS-searchable via the agent_work_memory index. */
    public static Map<String, Object> interopMemoryWrite(final IXdFileStorage storage, final String folder,
                                                         final Map<String, Object> args) throws Exception {
        final String slug = String.valueOf(args.get("slug"));
        if (slug == null || slug.isBlank() || "null".equals(slug)) {
            throw new IllegalArgumentException("interop memory write needs the slug (the unique identity)");
        }
        final AgentInterOpMemoryEntry entry = new AgentInterOpMemoryEntry();
        entry.setSlug(slug.trim());
        entry.setCreated(java.time.LocalDateTime.now());
        final Object nodes = args.get("nodes");
        if (nodes != null && !"null".equals(String.valueOf(nodes))) {
            entry.setNodes(String.valueOf(nodes));
        }
        final Object author = args.get("author");
        if (author != null && !"null".equals(String.valueOf(author))) {
            entry.setAuthor(String.valueOf(author));
        }
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(entry, tx);
            storage.commitTransaction(tx);
        } catch (final Exception saveFailure) {
            try { storage.rollbackTransaction(tx); } catch (final Exception ignored) {}
            throw saveFailure;
        }
        final Map<String, Object> answer = new java.util.LinkedHashMap<>();
        answer.put("ok", Boolean.TRUE);
        answer.put("op", "interop-memory");
        answer.put("slug", slug.trim());
        answer.put("author", author == null ? null : String.valueOf(author));
        return answer;
    }

}
