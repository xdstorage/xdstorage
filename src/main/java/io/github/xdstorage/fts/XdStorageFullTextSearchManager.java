package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.fts.index.XdStorageFullTextAnalyzer;
import io.github.xdstorage.fts.index.XdStorageStringTermsCatalogue;
import io.github.xdstorage.fts.index.XdStorageStringTermsLeaf;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectIdField;
import io.github.xdstorage.utils.XdStorageObjectField;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

/** 47 FTS v2 «КОРЕНЬ → ОДНОКОРЕННЫЕ СЛОВА» (the maintainer's directive,
 *  2026-12-17). The index = THE FLAT ROOT CATALOGUE: the stem → the leaf (the
 *  same-root word forms + the document postings). ONE node update per term (the
 *  v1 char-trie = 11-15 ball updates per term × the cascade = the measured
 *  ~110 s/record verdict). The API = unchanged; the v1 char-trie resources in
 *  the existing bases = ignored by the field-shape seam and rebuilt from the
 *  writes. */
public class XdStorageFullTextSearchManager {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(XdStorageFullTextSearchManager.class);

    private final ReentrantLock lock = new ReentrantLock();

    private final IXdFileStorage storage;

    /** 74 FTSCALE L2: the write-hot delta segment (see XdStorageStringTermsDelta). */
    private final AtomicReference<io.github.xdstorage.fts.index.XdStorageStringTermsDelta> deltaReference =
            new AtomicReference<>();

    /** 74 FTSCALE L2: the fold trigger — the distinct documents in the delta before
     *  it merges into the base (one big write amortized over many records).
     *  Package-visible so the pin can tighten it. */
    static int DELTA_FOLD_DOCUMENTS = 500;

    /** 74 L2: the open-time strip cleaned something but could not persist (the
     *  strip runs in whatever context touched the catalogue first — often a read
     *  transaction, and a read tx never commits). The nearest WRITE operation
     *  flushes both catalogues inside its write transaction. */
    private boolean pendingStripPersist;

    private final AtomicReference<XdStorageStringTermsCatalogue> catalogueReference =
            new AtomicReference<>();

    /** Builds the manager over the storage (the catalogue and the deltas persist
     *  through the storage's own resources).
     *
     * @param storage the file storage backing the FTS catalogue
     */
    public XdStorageFullTextSearchManager(IXdFileStorage storage) {
        this.storage = storage;
    }

    /** The class-scoped search — the OR-RANKED default (the builder = the
     *  matched-roots dedupe per object) or the strict AND (the hits with ALL the
     *  query roots matched).
     *
     * @param cl              the entity class to search within
     * @param searchText      the query text (the quoted "..." = the phrase operator)
     * @param limit           the maximum hits returned
     * @param requireAllTerms the strict AND: the hits must contain ALL the query roots
     * @param transaction     the reader whose snapshot defines visibility
     * @return the hits ranked by the matched roots (or the AND-strict hits)
     * @throws io.github.xdstorage.exceptions.XdStorageException on a storage-level failure
     */
    public List<XdStorageStringTermsHit> find(final Class<?> cl, final String searchText,
            final int limit, final boolean requireAllTerms, final IXdStorageTransaction transaction)
            throws XdStorageException {
        return find(cl, null, searchText, limit, requireAllTerms, transaction);
    }

    /** The class- AND index-scoped search (2026-12-18 «FTS по конкретному индексу»):
     *  indexName (the @XdStorageFullTextSearchField index attribute) keeps a hit only
     *  when the document has a match in a field BELONGING to that index; null/blank =
     *  all the indexes (the legacy behavior). Query-time filter over the resolved
     * @throws io.github.xdstorage.exceptions.XdStorageException on the XdStorageException condition
     *  documents — no catalogue-format change.
     *
     * @param cl              the entity class to search within
     * @param indexName       the @XdStorageFullTextSearchField index attribute filter
     *                        (null/blank = all the indexes)
     * @param searchText      the query text (the quoted "..." = the phrase operator)
     * @param limit           the maximum hits returned
     * @param requireAllTerms the strict AND: the hits must contain ALL the query roots
     * @param transaction     the reader whose snapshot defines visibility
     * @return the hits scoped to the class and the index
     * @throws io.github.xdstorage.exceptions.XdStorageException on a storage-level failure
     */
    public List<XdStorageStringTermsHit> find(final Class<?> cl, final String indexName,
            final String searchText, final int limit, final boolean requireAllTerms,
            final IXdStorageTransaction transaction) throws XdStorageException {
        // 73 SEARCHFIX (the QWEN addendum #16): the class with no
        // @XdStorageFullTextSearchField fields has nothing indexed — the honest
        // zero without the catalogue walk. The legacy shape walked every root and
        // answered the stale postings of the exited classes as shell cards
        // (score=0.0, the words empty — the live DocumentParagraphEntry run).
        if (cl != null) {
            try {
                if (XdStorageObjectUtils.getClassInfo(cl).getFtsFields().isEmpty()) {
                    return new ArrayList<>();
                }
            } catch (final Throwable unknownShape) {
                // the metadata derivation refused — the legacy path decides below
            }
        }
        // 84 PHRASE: detect the quoted phrase «"..."» in the query — the phrase
        // words must appear CONTIGUOUSLY (in order, as a subsequence of the
        // stemmed document tokens). The phrase = the precision operator: the
        // stem search finds the candidates, the post-verification narrows to
        // the documents where the words actually appear in the query's order.
        String phrase = null;
        String searchQuery = searchText;
        if (searchText != null && searchText.contains("\"")) {
            final java.util.regex.Matcher pm = java.util.regex.Pattern
                    .compile("\"([^\"]+)\"").matcher(searchText);
            if (pm.find()) {
                phrase = pm.group(1);
                searchQuery = searchText.replace("\"" + phrase + "\"", phrase);
            }
        }
        final String phraseRef = phrase;
        final String queryRef = searchQuery;

        final List<XdStorageStringTermsHit> hits = search(queryRef, limit);

        // 84 PHRASE: post-verify the quoted phrase — each hit's document text
        // must contain the stemmed phrase tokens as an ordered subsequence
        if (phrase != null && !phrase.trim().isEmpty()) {
            final java.util.List<String> phraseTokens =
                    XdStorageFullTextAnalyzer.getInstance().analyze(phrase);
            if (!phraseTokens.isEmpty()) {
                final java.util.Iterator<XdStorageStringTermsHit> hit_it = hits.iterator();
                while (hit_it.hasNext()) {
                    final XdStorageStringTermsHit h = hit_it.next();
                    if (!phraseTokensPresent(h.getObject(), phraseTokens)) {
                        hit_it.remove();
                    }
                }
            }
        }
        final List<XdStorageStringTermsHit> out = new ArrayList<>();
        final boolean scopeByIndex = indexName != null && !indexName.trim().isEmpty();
        final List<String> queryWords =
                XdStorageFullTextAnalyzer.getInstance().analyze(searchText);
        for (final XdStorageStringTermsHit hit : hits) {
            if (cl != null && !cl.isInstance(hit.getObject())) {
                continue;   // the class filter
            }
            // W1 (task 2.4.0/11): the STALE-STEM post-verification — the index is
            // the eventual-consistency surface (the update's replaced terms stay
            // in the delta until the fold), but the ANSWER must be honest: a hit
            // whose document no longer contains ANY of its matched stems = the
            // stale posting, dropped here (the same post-verify shape as 84
            // PHRASE above). The document text = the FTS fields of the hit's
            // loaded object.
            try {
                final XdStorageClassInfo hitInfo =
                        XdStorageObjectUtils.getClassInfo(hit.getObject().getClass());
                final StringBuilder current = new StringBuilder();
                for (final XdStorageObjectField field : hitInfo.getFtsFields().values()) {
                    for (final String text : textsOf(field.get(hit.getObject()))) {
                        current.append(' ').append(text);
                    }
                }
                final java.util.Set<String> currentStems = new java.util.HashSet<>(
                        XdStorageFullTextAnalyzer.getInstance().analyze(current.toString()));
                boolean anyStemPresent = false;
                for (final String word : hit.getWords()) {
                    if (currentStems.contains(word)) {
                        anyStemPresent = true;
                        break;
                    }
                }
                if (!anyStemPresent) {
                    continue;   // the stale posting: the document no longer matches
                }
            } catch (final Throwable staleCheckFailure) {
                // the verification is best-effort: the unresolvable shape keeps
                // the hit (the legacy behavior)
            }
            if (scopeByIndex && !hitMatchesIndex(hit, indexName)) {
                continue;   // the index filter: the match must live in the index's field
            }
            if (requireAllTerms && !hit.getWords().containsAll(queryWords)) {
                continue;   // the strict AND: all the query roots must match
            }
            out.add(hit);
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }

    /** true when the hit's matched fields intersect the named index's fields of the
     *  hit's own class. The class metadata = cached by the registry (cheap per hit).
     *  THE UNWRAP: the hit's object = the generated wrapper on a cold find —
     *  getEntityClass does NOT strip the SimpleWrapper naming, so the class info of
     *  a wrapper class has EMPTY getFtsFields() and the filter would refuse
     * @param searchText the searchText value
     * @param limit the limit value
     * @throws io.github.xdstorage.exceptions.XdStorageException on the XdStorageException condition
     *  everything; unwrap to the delegate first (the enrichCard pattern). */
    private static boolean hitMatchesIndex(final XdStorageStringTermsHit hit, final String indexName) {
        if (hit.getObject() == null) {
            return false;
        }
        final Object owner = XdStorageObjectUtils.getWrappedObjectOrSameObject(hit.getObject());
        final XdStorageClassInfo hitInfo = XdStorageObjectUtils.getClassInfo(owner.getClass());
        for (final XdStorageObjectField field : hitInfo.getFtsFields().values()) {
            if (indexName.equals(field.getFieldInfo().getFtsIndexName())
                    && hit.getMatchedFields().contains(field.getName())) {
                return true;
            }
        }
        return false;
    }

    /** The flat root lookup per query stem. The MVCC-consistent document loads;
     *  the deleted documents drop out naturally.
     *
     * @param searchText the query text (the stems drive the lookup)
     * @param limit      the maximum hits returned
     * @return the hits with the matched roots deduped per document
     * @throws io.github.xdstorage.exceptions.XdStorageException on a storage-level failure
     */
    public List<XdStorageStringTermsHit> search(String searchText, int limit)
            throws XdStorageException {
        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        final XdStorageStringTermsCatalogue catalogue = peekCatalogue();
        final io.github.xdstorage.fts.index.XdStorageStringTermsDelta searchDelta = peekDelta();

        final XdStorageStringTermsHit.Builder hitsBuilder = XdStorageStringTermsHit.builder();
        final Map<String, Boolean> stemFuzzy = new java.util.LinkedHashMap<>();   // the stem → the fuzzy match?
        if (catalogue != null || searchDelta != null) {
            // the matched forms per stem — the card material (v3)
            final Map<String, java.util.Set<String>> matchedForms = new java.util.LinkedHashMap<>();
            for (final String stem : analyzer.analyze(searchText)) {
                // 74 L2: the merged view — (base − tombstones) ∪ delta
                XdStorageStringTermsLeaf leaf = leafView(stem, catalogue, searchDelta);
                // 67 FTYSPOSTEM: THE TYPO MATCH = THE EXACT ROOT + ALL THE WITHIN-TIER
                // ROOTS (the union of their documents). The phase-2 original ran the
                // Damerau scan ONLY on the exact miss and took the FIRST hit in the
                // hash order — on a multi-class base the exact root of ANOTHER class
                // won the race and the class filter dropped every hit (the honest zero
                // that started this task). The union makes the answer deterministic:
                // the class filter keeps the documents it knows, per class. The scan
                // cost = the O(roots) Damerau per query stem (~ms at 14k roots; the
                // BK-tree = the future optimization). The builder merges by the
                // document id, so the union is safe.
                final List<String> matchedRoots = new ArrayList<>();
                if (leaf != null) {
                    matchedRoots.add(stem);
                }
                final int tier = XdStorageFullTextAnalyzer.typoTier(stem);
                if (tier > 0) {
                    // 67 FOLLOW-UP: the BK-tree pruned walk (the O(roots) brute-force
                    // scan retired; the candidates verified against the live map below)
                    for (final String key : catalogue.typoCandidates(stem, tier)) {
                        if (!matchedRoots.contains(key)
                                && XdStorageFullTextAnalyzer.damerauLevenshtein(key, stem) <= tier) {
                            matchedRoots.add(key);
                        }
                    }
                    // 74 L2: the delta's own roots join the fuzzy pool — the fresh
                    // writes live in the delta, the base's BK-tree does not know them
                    // yet (the fold introduces them). The delta is small (the fold
                    // threshold), the O(delta-roots) scan = ms-level.
                    if (searchDelta != null) {
                        for (final String key : searchDelta.getRoots().keySet()) {
                            if (!matchedRoots.contains(key)
                                    && XdStorageFullTextAnalyzer.damerauLevenshtein(key, stem) <= tier) {
                                matchedRoots.add(key);
                            }
                        }
                    }
                }
                for (final String key : matchedRoots) {
                    final XdStorageStringTermsLeaf rootLeaf = leafView(key, catalogue, searchDelta);
                    if (rootLeaf == null) {
                        continue;
                    }
                    stemFuzzy.put(key, !key.equals(stem));   // the non-exact roots = the fuzzy markers
                    if (!rootLeaf.getWords().isEmpty()) {
                        matchedForms.put(key, rootLeaf.getWords());
                    }
                    for (final Map.Entry<String, String> entry : rootLeaf.getDocuments().entrySet()) {
                        // 73 SEARCHFIX: the composite class#id key — the id rides
                        // after the first '#'; the legacy bare-id keys (the pre-73
                        // catalogues) = the whole key
                        final String postingObjectId = XdStorageStringTermsLeaf.postingId(entry.getKey());
                        final Object document;
                        try {
                            document = resolveDocument(storage, postingObjectId, entry.getValue());
                        } catch (final XdStorageException resolutionFailure) {
                            // 67 THE TOLERANT READER: the unloadable-class posting must
                            // not kill the whole search (the narrow-classpath mount hit
                            // this live: the stale postings named a class outside the
                            // runtime's classpath). Skip loudly; fts-rebuild heals.
                            log.warn("FTS posting unresolved: class=" + entry.getValue()
                                    + " id=" + postingObjectId + " root=" + key + " — "
                                    + resolutionFailure.getMessage()
                                    + "; fts-rebuild heals the catalogue");
                            continue;
                        }
                        if (document != null) {
                            // the collector key = the posting key (the composite
                            // class#id — 73; the legacy bare id = unique per leaf anyway)
                            hitsBuilder.addObject(entry.getKey(),
                                    postingObjectId, key, document);
                        } else {
                            // 67: the absent/deleted posting = the LOUD line — the
                            // silent null hid the stale catalogue (the live run: the
                            // scan matched a root whose postings named another class;
                            // the answer was the honest zero, the cause invisible).
                            log.warn("FTS posting unresolved: class=" + entry.getValue()
                                    + " id=" + entry.getKey() + " root=" + key
                                    + " — the stale posting; fts-rebuild heals the catalogue");
                        }
                    }
                }
            }
            // v3 «карточка знаний» + phase-2 (the score, the fuzzy, the field)
            final List<XdStorageStringTermsHit> hits = hitsBuilder.build();
            for (final XdStorageStringTermsHit hit : hits) {
                enrichCard(hit, hit.getObject(), matchedForms);
                enrichPhase2(hit, catalogue, searchDelta, matchedForms);
                // 74 FTSCALE L1: the honest partial-index marker — the document's
                // FTS field carries a maxChars limit and the FULL text exceeded it
                try {
                    boolean partial = false;
                    int bodyChars = 0;
                    for (final XdStorageObjectField field : XdStorageObjectUtils
                            .getClassInfo(hit.getObject().getClass()).getFtsFields().values()) {
                        final int maxChars = field.getFieldInfo().getFtsMaxChars();
                        for (final String text : textsOf(field.get(hit.getObject()))) {
                            bodyChars += text.length();
                            if (maxChars > 0 && text.length() > maxChars) {
                                partial = true;
                            }
                        }
                    }
                    hit.setIndexedPartial(partial);
                    // 78 AGENTUX: the whole-document FTS-text size
                    hit.setBodyChars(bodyChars);
                } catch (final Throwable probeFailure) {
                    // the markers are the honesty garnish, never a search killer
                }
                boolean anyFuzzy = false;
                for (final String w : hit.getWords()) {
                    if (Boolean.TRUE.equals(stemFuzzy.get(w))) {
                        anyFuzzy = true;
                    }
                }
                hit.setFuzzy(anyFuzzy);
            }
            // THE TWO-LEVEL RANK (D-RANK §7.1): (1) the distinct matched roots DESC,
            // (2) the BM25 score DESC (the builder's list = unmodifiable → the copy).
            // 76 RUSTEM: the EXACT beats the FUZZY at the same matched-count level —
            // the BM25 idf favors the rare fuzzy root (the real user's case: «щукой»
            // outranked the exact «рукой»); the fuzzy = the degraded confidence, the
            // tiebreak before the score.
            final List<XdStorageStringTermsHit> ranked = new ArrayList<>(hits);
            ranked.sort((x, y) -> {
                final int byCount = Integer.compare(y.getWords().size(), x.getWords().size());
                if (byCount != 0) {
                    return byCount;
                }
                final int byFuzzy = Boolean.compare(x.isFuzzy(), y.isFuzzy());
                if (byFuzzy != 0) {
                    return byFuzzy;
                }
                return Double.compare(y.getScore(), x.getScore());
            });
            return ranked;
        }
        return hitsBuilder.build();
    }

    /** 84 PHRASE: checks if the stemmed phrase tokens appear as an ordered
     *  subsequence of the document's stemmed token stream (the concatenated FTS
     *  field texts, analyzed through the same pipeline as the index embed).
     *  The check = stem-level, order-sensitive, gap-tolerant (the stop words
     *  may intervene between the phrase tokens). */
    private boolean phraseTokensPresent(final Object document,
            final java.util.List<String> phraseTokens) {
        try {
            final Object unwrapped = XdStorageObjectUtils.getWrappedObjectOrSameObject(document);
            final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(unwrapped.getClass());
            final StringBuilder concat = new StringBuilder();
            for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
                for (final String text : textsOf(field.get(unwrapped))) {
                    if (concat.length() > 0) {
                        concat.append(' ');
                    }
                    concat.append(text);
                }
            }
            if (concat.length() == 0) {
                return phraseTokens.isEmpty();
            }
            final java.util.List<String> docTokens =
                    XdStorageFullTextAnalyzer.getInstance().analyze(concat.toString());
            int pi = 0;
            for (final String dt : docTokens) {
                if (pi < phraseTokens.size() && dt.equals(phraseTokens.get(pi))) {
                    pi++;
                }
                if (pi == phraseTokens.size()) {
                    return true;
                }
            }
            return pi == phraseTokens.size();
        } catch (final Throwable probeFailure) {
            return false;
        }
    }

    /** phase-2: the BM25 score (k1=1.2; the length normalization b = deferred) +
     *  the best-field attribution. The corpus N + the per-stem df = from the
     *  catalogue (the leaf postings sizes; the union-walk for N). */
    private void enrichPhase2(final XdStorageStringTermsHit hit,
            final XdStorageStringTermsCatalogue catalogue,
            final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta,
            final Map<String, java.util.Set<String>> matchedForms) {
        // N = the distinct documents across the matched roots' leaves (the honest
        // local corpus = the union of the matched stems' postings)
        final java.util.Set<String> corpus = new java.util.HashSet<>();
        double score = 0;
        for (final String stem : matchedForms.keySet()) {
            final XdStorageStringTermsLeaf leaf = leafView(stem, catalogue, delta);
            if (leaf == null) {
                continue;
            }
            corpus.addAll(leaf.getDocuments().keySet());
            // the per-doc tf for this stem = already counted in the card (wordCounts
            // = per form; the stem's tf = Σ its forms' counts)
        }
        final int n = Math.max(1, corpus.size());
        final double k1 = 1.2;
        for (final String stem : matchedForms.keySet()) {
            final XdStorageStringTermsLeaf leaf = leafView(stem, catalogue, delta);
            if (leaf == null) {
                continue;
            }
            final double df = Math.max(1, leaf.getDocuments().size());
            final double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
            int tf = 0;
            for (final String form : matchedForms.get(stem)) {
                final Integer c = hit.getWordCounts().get(form);
                if (c != null) {
                    tf += c;
                }
            }
            score += idf * (tf * (k1 + 1)) / (tf + k1);
        }
        hit.setScore(score);
        // 84 FTBOOST: the field-name-based multiplier — the title matches are
        // worth more than the body matches at the same BM25 tier
        hit.setScore(score * fieldBoost(hit.getField()));
    }

    /** 84 FTBOOST: the per-field importance multiplier applied to the BM25 score.
     *  The convention-based mapping (no annotation needed — the field names carry
     *  the semantics). The search needs the family recall more than the perfect
     *  weights; the multipliers = the measured-good defaults.
     *  title/slug ×3.0 — the most informative per character;
     *  description ×2.0 — the second-pass summary;
     *  labels ×1.5 — the tag matches = the human-chosen metadata;
     *  everything else (body, searchText, ...) ×1.0. */
    static double fieldBoost(final String fieldName) {
        if (fieldName == null) {
            return 1.0;
        }
        final String lower = fieldName.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("title") || lower.contains("slug")) {
            return 3.0;
        }
        if (lower.contains("description")) {
            return 2.0;
        }
        if (lower.contains("label")) {
            return 1.5;
        }
        return 1.0;
    }

    /** The hit-card enrichment (v3): the title = the slug (the getter probe), the
     *  tags = the entity's tags, the word counts = the form occurrences in THIS
     *  document's FTS fields, the sentences = the matched-form sentences (the cap
     *  5). All = the light reflection over the entity contract (the getters). */
    private void enrichCard(final XdStorageStringTermsHit hit, final Object document,
            final Map<String, java.util.Set<String>> matchedForms) {
        hit.setTitle(probeString(document, "getSlug", "getTitle", "getName"));
        if (hit.getTitle() == null) {
            hit.setTitle(String.valueOf(hit.getObjectId()));
        }
        final java.util.List<String> tags = probeTags(document);
        if (tags != null) {
            hit.setTags(tags);
        }
        // THE COLD-RESOLVE FIX (2026-12-18, the live KB base): a resolved document =
        // the generated WRAPPER — its state lives in the DELEGATE, the reflection
        // field.get on the wrapper reads NULL (the getters delegate, the fields do
        // not). Unwrap first — the same pattern the cascade engine uses. The warm
        // path (the same-JVM cache hit = the raw saved POJO) masked this: the cards
        // rode empty wordCounts/sentences/best-field on every cold find until now.
        final Object unwrapped = XdStorageObjectUtils.getWrappedObjectOrSameObject(document);
        // the metadata = from the UNWRAPPED object's class: the generated wrapper
        // carries no FTS annotations, and getEntityClass does NOT strip the
        // SimpleWrapper naming — getClassInfo of a wrapper class has EMPTY
        // getFtsFields(), which zeroed the whole enrichment on every cold
        // (post-reopen) find: the cards rode empty wordCounts/sentences/matched
        // fields until now (the warm same-JVM path masked it — the cache returns
        // the raw saved POJO)
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(unwrapped.getClass());
        final List<String> texts = new ArrayList<>();
        // 83 AUDIT2: THE GIANT-NOTE ENRICHMENT CAP — the 300K-char note × the forms
        // scan made the card seconds-long (the real user's 1.4-2.6 s measurement).
        // The card = the head material: per field the first 60K chars feed the
        // counts/sentences; the full text = memory_read with the windows. The cap
        // marks the hit (enrichmentCapped) so the tools can hint honestly.
        final boolean[] capped = {false};
        for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
            for (final String text : textsOf(field.get(unwrapped))) {
                if (text.length() > 60000) {
                    texts.add(text.substring(0, 60000));
                    capped[0] = true;
                } else {
                    texts.add(text);
                }
            }
        }
        hit.setEnrichmentCapped(capped[0]);
        // 83 AUDIT2: the distinct matched STEMS (the weakOr detector fuel — the
        // forms ≠ stems: one root = many surface forms)
        hit.setMatchedStems(matchedForms.size());
        // the word counts: the form occurrences across THIS document's FTS fields
        final Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (final java.util.Set<String> forms : matchedForms.values()) {
            for (final String form : forms) {
                int n = 0;
                for (final String text : texts) {
                    n += countForm(text, form);
                }
                if (n > 0) {
                    counts.put(form, n);
                }
            }
        }
        hit.setWordCounts(counts);
        // phase-2: THE BEST-FIELD attribution — where did the matches land;
        // THE INDEX SCOPE: every field with a match lands in matchedFields
        int bestCount = -1;
        String bestField = null;
        final java.util.Set<String> matchedFields = new java.util.LinkedHashSet<>();
        for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
            final Object fieldValue = field.get(unwrapped);   // the Object: the collection fields!
            if (fieldValue == null) {
                continue;
            }
            int fieldCount = 0;
            for (final java.util.Set<String> forms : matchedForms.values()) {
                for (final String form : forms) {
                    fieldCount += countForm(String.valueOf(fieldValue), form);
                }
            }
            if (fieldCount > 0) {
                matchedFields.add(field.getName());
            }
            if (fieldCount > bestCount) {
                bestCount = fieldCount;
                bestField = field.getName();
            }
        }
        hit.setField(bestField);
        hit.setMatchedFields(matchedFields);
        // the sentences: the matched-form sentences, deduped, capped at 5
        final java.util.Set<String> sentences = new java.util.LinkedHashSet<>();
        for (final String text : texts) {
            for (final String sentence : text.split("(?<=[.!?…])\\s+")) {
                if (sentences.size() >= 5) {
                    break;
                }
                final String lower = sentence.toLowerCase(java.util.Locale.ENGLISH);
                for (final java.util.Set<String> forms : matchedForms.values()) {
                    for (final String form : forms) {
                        if (XdStorageFullTextAnalyzer.splitTokens(lower).contains(form)) {
                            sentences.add(sentence.trim());
                        }
                    }
                }
            }
        }
        hit.setSentences(new ArrayList<>(sentences));
    }

    /** The occurrences of the form in the text (the token-exact, case-insensitive). */
    private static int countForm(final String text, final String form) {
        int n = 0;
        for (final String token : XdStorageFullTextAnalyzer.splitTokens(
                text.toLowerCase(java.util.Locale.ENGLISH))) {
            if (token.equals(form)) {
                n++;
            }
        }
        return n;
    }

    /** The first non-null String getter result (the entity-contract probe). The
     *  method = resolved on the ENTITY class (the document = possibly the generated
     *  wrapper — the before-image load); the invoke = fine (the inheritance). */
    private static String probeString(final Object document, final String... getters) {
        final Class<?> entity = XdStorageObjectUtils.getEntityClass(document.getClass());
        for (final String getter : getters) {
            try {
                final Object value = entity.getMethod(getter).invoke(document);
                if (value instanceof String && !((String) value).isEmpty()) {
                    return (String) value;
                }
            } catch (final Exception ignored) {
                // the next probe
            }
        }
        return null;
    }

    /** The entity's tags (the List<String> via getTags), else null. */
    @SuppressWarnings("unchecked")
    private static java.util.List<String> probeTags(final Object document) {
        // 83 AUDIT2 (the real user's finding): the KB model carries the tags in
        // LABELS (DocumentEntry.labels) — the cards used to answer tags:[] while
        // the records held the labels. Probe getTags first, then getLabels; the
        // first NON-EMPTY list wins (the empty getTags must not shadow the labels).
        for (final String getter : new String[] {"getTags", "getLabels"}) {
            try {
                final Object value = XdStorageObjectUtils.getEntityClass(document.getClass())
                        .getMethod(getter).invoke(document);
                if (value instanceof java.util.List) {
                    final java.util.List<String> out = new ArrayList<>();
                    for (final Object item : (java.util.List<Object>) value) {
                        if (item != null) {
                            out.add(String.valueOf(item));
                        }
                    }
                    if (!out.isEmpty()) {
                        return out;
                    }
                }
            } catch (final Exception ignored) {
                // the next getter / the no-tags entity
            }
        }
        return null;
    }

    /** Cascades the FTS insert: indexes the object's FTS fields into the catalogue
     *  and the delta (the no-FTS classes return quietly without creating the
     *  Catalogue).
     *
     * @param object the saved object to index
     * @throws io.github.xdstorage.exceptions.XdStorageException on a storage-level failure
     */
    public void insert(Object object) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        if (clInfo.getFtsFields().isEmpty()) {
            // the no-FTS classes must not create/persist the Catalogue — the guard
            // keeps the plain saves Catalogue-free
            return;
        }
        final Object objectId = clInfo.getIdField().get(object);
        final String entityFqcn = XdStorageObjectUtils.getEntityClass(object.getClass()).getName();

        final XdStorageStringTermsCatalogue catalogue = getOrCreateTermsCatalogue();
        final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta = getOrCreateDelta();
        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();

        boolean mutated = false;
        for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
            // the String field or the String collection (the tags) — per-element
            final int maxChars = field.getFieldInfo().getFtsMaxChars();
            for (final String text : textsOf(field.get(object))) {
                // 74 FTSCALE L1: the indexed-prefix limit (0 = the unlimited)
                final String limited = limitText(text, maxChars);
                // 74 L2: the postings land in the DELTA — the small write; the base
                // catalogue is touched only by the fold
                for (final Map.Entry<String, java.util.Set<String>> root
                        : analyzer.analyzeByRoot(limited).entrySet()) {
                    final XdStorageStringTermsLeaf leaf = delta.getOrCreateRoot(root.getKey());
                    leaf.addDocument(objectId, entityFqcn, root.getValue());
                    mutated = true;
                }
            }
        }
        if (mutated) {
            flushPendingStrip(catalogue, delta);
            delta.setDocumentCount(delta.getDocumentCount() + 1);
            storage.update(delta);   // the small delta write (the base untouched)
            maybeFold(delta);
        }
    }

    /** 74 FTSCALE L2: the fold — the delta merged into the base once the delta's
     *  document count crosses the threshold. THE ORDER IS CRASH-SAFE BOTH WAYS:
     *  the base write lands FIRST, the delta clear SECOND — a crash between them
     *  leaves the document in both sides and the search's collector dedups by
     *  the composite key (the next fold heals); a crash before it leaves
     *  everything in the delta. */
    private void maybeFold(final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta)
            throws XdStorageException {
        if (delta.getDocumentCount() < DELTA_FOLD_DOCUMENTS) {
            return;
        }
        final long t0 = System.currentTimeMillis();
        final XdStorageStringTermsCatalogue catalogue = getOrCreateTermsCatalogue();
        // 1. the tombstones applied to the base (the retracted postings dropped)
        int retractedApplied = 0;
        for (final Map.Entry<String, java.util.Set<String>> e : delta.getRetracted().entrySet()) {
            final XdStorageStringTermsLeaf baseLeaf = catalogue.getRoot(e.getKey());
            if (baseLeaf == null) {
                continue;   // the base never had this root — the tombstone is dead
            }
            for (final String key : e.getValue()) {
                final int hash = key.indexOf('#');
                if (hash <= 0) {
                    continue;
                }
                if (baseLeaf.removeDocument(key.substring(0, hash), key.substring(hash + 1))) {
                    retractedApplied++;
                }
            }
        }
        // 2. the postings merged into the base (the direct map merge — exact)
        int mergedPostings = 0;
        for (final XdStorageStringTermsLeaf leaf : delta.getRoots().values()) {
            final XdStorageStringTermsLeaf baseLeaf = catalogue.getOrCreateRoot(leaf.getId());
            baseLeaf.getWords().addAll(leaf.getWords());
            for (final Map.Entry<String, String> posting : leaf.getDocuments().entrySet()) {
                if (baseLeaf.getDocuments().put(posting.getKey(), posting.getValue()) == null) {
                    mergedPostings++;
                }
            }
        }
        // 3. the ONE big base write, then the delta cleared
        storage.update(catalogue);
        delta.getRoots().clear();
        delta.getRetracted().clear();
        delta.setDocumentCount(0);
        storage.update(delta);
        log.info("74-L2 fold: " + mergedPostings + " postings merged, " + retractedApplied
                + " tombstones applied, " + delta.getDocumentCount() + " docs since — "
                + (System.currentTimeMillis() - t0) + " ms");
    }

    /** 74 FTSCALE L1: the indexed-prefix limit — the first maxChars chars, cut
     *  back to the last whitespace so no half-word stem pollutes the roots;
     * @throws io.github.xdstorage.exceptions.XdStorageException on the XdStorageException condition
     * @param newObject the newObject value
     *  maxChars <= 0 or the shorter text = unchanged. */
    private static String limitText(final String text, final int maxChars) {
        if (maxChars <= 0 || text.length() <= maxChars) {
            return text;
        }
        String cut = text.substring(0, maxChars);
        final int lastSpace = cut.lastIndexOf(' ');
        if (lastSpace > maxChars / 2) {
            cut = cut.substring(0, lastSpace);
        }
        return cut;
    }

    /** THE ATOMIC RE-INDEX (v2.1.1, the live-run fix 2026-12-17): the old
     *  delete()+insert() pair staged THE SAME catalogue resource TWICE in one
     *  tx — the committed state kept the retraction but lost the re-embed
     *  (the rebuild-walk replica: 3 docs → 0). Now: one in-memory pass (the
     *  old roots out, the new roots in, the forms updated), ONE persist.
     *
     * @param oldObject the before-image (may be a fresh wrapper of the same id)
     * @param newObject the after-image to re-index
     * @throws io.github.xdstorage.exceptions.XdStorageException on a storage-level failure
     */
    public void update(Object oldObject, Object newObject) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(newObject.getClass());
        if (clInfo.getFtsFields().isEmpty()) {
            return;
        }
        final Object objectId = clInfo.getIdField().get(newObject);
        // THE ENTITY CLASS (the wrapper-fix): the before-image load carries the
        // generated wrapper class — the postings must name the ENTITY
        final String entityFqcn = XdStorageObjectUtils.getEntityClass(newObject.getClass()).getName();
        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        final XdStorageStringTermsCatalogue catalogue = peekCatalogue();
        final io.github.xdstorage.fts.index.XdStorageStringTermsDelta existingDelta = peekDelta();
        if (catalogue == null && existingDelta == null) {
            return;
        }
        // 74 L2: the retraction and the additions both land in the DELTA — the
        // base catalogue is never mutated per record (the tombstones exclude the
        // base postings until the fold applies them)
        final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta = getOrCreateDelta();
        boolean mutated = false;
        // the old roots out (the walk-only retraction) — the SAME prefix limit as
        // the embed computed (74 L1: the symmetric root sets)
        if (oldObject != null) {
            for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
                final int maxChars = field.getFieldInfo().getFtsMaxChars();
                for (final String text : textsOf(field.get(oldObject))) {
                    final String limited = limitText(text, maxChars);
                    for (final String stem : analyzer.analyze(limited)) {
                        // the delta's own posting retracts directly (the delta = the truth)
                        if (delta.removeDocument(stem, entityFqcn, objectId)) {
                            mutated = true;
                        }
                        // 74 L2: the base-side posting = the tombstone until the fold
                        delta.retract(stem, XdStorageStringTermsLeaf.postingKey(entityFqcn, objectId));
                        mutated = true;
                    }
                }
            }
        }
        // the new roots in
        for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
            final int maxChars = field.getFieldInfo().getFtsMaxChars();
            for (final String text : textsOf(field.get(newObject))) {
                final String limited = limitText(text, maxChars);
                for (final Map.Entry<String, java.util.Set<String>> root
                        : analyzer.analyzeByRoot(limited).entrySet()) {
                    final XdStorageStringTermsLeaf leaf = delta.getOrCreateRoot(root.getKey());
                    leaf.addDocument(objectId, entityFqcn, root.getValue());
                    mutated = true;
                }
            }
        }
        if (mutated) {
            flushPendingStrip(catalogue, delta);
            storage.update(delta);   // the small delta write
            maybeFold(delta);
        }
    }

    /** Cascades the FTS delete: retracts the object's postings from the catalogue
     *  and the delta (the no-FTS classes: nothing to remove).
     *
     * @param object the deleted object to retract
     * @throws io.github.xdstorage.exceptions.XdStorageException on a storage-level failure
     */
    public void delete(Object object) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        if (clInfo.getFtsFields().isEmpty()) {
            return;   // the no-FTS classes: nothing to remove
        }
        final Object objectId = clInfo.getIdField().get(object);
        // THE ENTITY CLASS (the wrapper-fix, the addDocument contract): the
        // before-image load carries the generated wrapper class
        final String entityFqcn = XdStorageObjectUtils.getEntityClass(object.getClass()).getName();

        final XdStorageStringTermsCatalogue catalogue = peekCatalogue();
        final io.github.xdstorage.fts.index.XdStorageStringTermsDelta existingDelta = peekDelta();
        if (catalogue == null && existingDelta == null) {
            return;   // nothing indexed — nothing to retract
        }
        final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta = getOrCreateDelta();

        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        boolean mutated = false;
        for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
            final int maxChars = field.getFieldInfo().getFtsMaxChars();
            for (final String text : textsOf(field.get(object))) {
                // the walk-only removal by the roots: nothing is created here
                // (74 L1: the same prefix limit as the embed — the symmetric roots)
                for (final String stem : analyzer.analyze(limitText(text, maxChars))) {
                    // 74 L2: the delta's own posting retracts directly, the base's
                    // through the tombstone
                    if (delta.removeDocument(stem, entityFqcn, objectId)) {
                        mutated = true;
                    }
                    delta.retract(stem, XdStorageStringTermsLeaf.postingKey(entityFqcn, objectId));
                    mutated = true;
                }
            }
        }
        if (mutated) {
            flushPendingStrip(catalogue, delta);
            storage.update(delta);   // the small delta write
            maybeFold(delta);
        }
    }

    /** The field value → the non-empty texts (the String itself / the String
     *  collection elements). */
    private List<String> textsOf(final Object value) {
        final List<String> texts = new ArrayList<>();
        if (value instanceof Collection) {
            for (final Object element : (Collection<?>) value) {
                if (element != null && !String.valueOf(element).trim().isEmpty()) {
                    texts.add(String.valueOf(element));
                }
            }
        } else if (value != null && !String.valueOf(value).trim().isEmpty()) {
            texts.add(String.valueOf(value));
        }
        return texts;
    }

    /** The posting resolution — the class FQCN from the posting, the load by the
     *  id in the current (thread-bound) transaction; the absent/deleted = null. */
    private Object resolveDocument(final IXdFileStorage storage, final String objectId,
            final String className) throws XdStorageException {
        try {
            final Class<?> cl = Class.forName(className);
            // THE ID TYPE RESTORE (the live run 2026-12-17): the postings = the STRING
            // ids (the plain map contract), but the documents carry the TYPED ids —
            // the Long-id record = load(class, "1") = the type mismatch = the
            // not-found = the hit silently dropped. The id type = the class metadata.
            final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
            final XdStorageObjectIdField idField = clInfo.getIdField();
            final Object typedId;
            final Class<?> idType = idField != null && idField.field != null
                    ? idField.field.getType() : String.class;
            if (idType == Long.class || idType == long.class) {
                typedId = Long.valueOf(objectId);
            } else if (idType == Integer.class || idType == int.class) {
                typedId = Integer.valueOf(objectId);
            } else {
                typedId = objectId;
            }
            return storage.load(cl, typedId);
        } catch (final ClassNotFoundException e) {
            throw new XdStorageException("the FTS posting names an unloadable class " + className, e);
        }
    }

    /** 73 SEARCHFIX (the QWEN addendum #16): the postings of the classes that
     *  RESOLVE on the classpath but carry no {@code @XdStorageFullTextSearchField}
     *  fields anymore are the stale state — the model moved the searchable text to
     *  the owner/mirror class and the live base answered the paragraph-class
     *  search with the shell cards (score=0.0, the words empty). The load-time
     *  strip drops them once per open, before the catalogue is published; the
     *  next catalogue save persists the stripped state. The UNRESOLVABLE class
     *  name is kept (the narrow-classpath mount may index it elsewhere — the
     *  tolerant reader governs at the query time, fts-rebuild heals those). */
    private void stripExitedPostings(final XdStorageStringTermsCatalogue catalogue)
            throws XdStorageException {
        final java.util.Set<String> names = new java.util.HashSet<>();
        for (final XdStorageStringTermsLeaf leaf : catalogue.getRoots().values()) {
            names.addAll(leaf.getDocuments().values());
        }
        boolean anyStripped = false;
        for (final String fqcn : names) {
            final boolean exited;
            try {
                final Class<?> cl = Class.forName(fqcn);
                exited = XdStorageObjectUtils.getClassInfo(cl).getFtsFields().isEmpty();
            } catch (final Throwable unresolvedOrForeign) {
                continue;   // keep — the tolerant reader governs at the query time
            }
            if (!exited) {
                continue;
            }
            int stripped = 0;
            for (final XdStorageStringTermsLeaf leaf : catalogue.getRoots().values()) {
                for (final java.util.Iterator<Map.Entry<String, String>> postings =
                        leaf.getDocuments().entrySet().iterator(); postings.hasNext(); ) {
                    if (fqcn.equals(postings.next().getValue())) {
                        postings.remove();
                        stripped++;
                    }
                }
            }
            if (stripped > 0) {
                log.warn("FTS hygiene: stripped " + stripped + " stale postings of " + fqcn
                        + " — the class resolves but carries no @XdStorageFullTextSearchField"
                        + " fields (the searchable text moved to the owner/mirror class)");
                anyStripped = true;
            }
        }
        // 74 L2: the strip DEFERS its persist to the nearest write operation —
        // the strip runs in whatever context touched the catalogue first (often a
        // read transaction, and a read tx never commits; an update here would be
        // silently lost). Under the delta regime the per-record writes never touch
        // the base, so the old defer-to-next-save never fired either — the flag +
        // the write-path flush is the honest middle.
        if (anyStripped) {
            pendingStripPersist = true;
        }
    }

    /** 74 L2: the write-path flush of the deferred strip — called from the write
     *  operations whose transaction is a WRITE transaction (the persist commits). */
    private void flushPendingStrip(final XdStorageStringTermsCatalogue catalogue,
            final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta)
            throws XdStorageException {
        if (!pendingStripPersist) {
            return;
        }
        pendingStripPersist = false;
        if (catalogue != null) {
            storage.update(catalogue);   // the stripped graph persists (the write tx)
        }
        if (delta != null) {
            storage.update(delta);       // the stripped delta persists
        }
    }

    /** The read-only catalogue access: the live reference or the load-at-open —
     *  NEVER creates (the status/search probes stay side-effect-free). */
    private XdStorageStringTermsCatalogue peekCatalogue() throws XdStorageException {
        XdStorageStringTermsCatalogue catalogue = catalogueReference.get();
        if (catalogue != null) {
            return catalogue;
        }
        lock.lock();
        try {
            catalogue = catalogueReference.get();
            if (catalogue != null) {
                return catalogue;
            }
            // REBUILD-AT-OPEN: the persisted index reloads as the whole graph
            catalogue = storage.load(XdStorageStringTermsCatalogue.class,
                    XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID);
            if (catalogue != null) {
                stripExitedPostings(catalogue);
                catalogueReference.set(catalogue);
            }
            // 74 L2: the delta gets the same open-time hygiene (its tombstones of
            // the exited classes are dead weight; its postings the same walk).
            // peekDelta() FORCES the load — the reference may still be empty here.
            final io.github.xdstorage.fts.index.XdStorageStringTermsDelta openDelta = peekDelta();
            if (openDelta != null) {
                stripDeltaExitedPostings(openDelta);
            }
            return catalogue;
        } finally {
            lock.unlock();
        }
    }

    /** 74 L2: the open-time hygiene for the delta — the exited-class postings
     *  and their tombstones dropped (the small document: persist immediately). */
    private void stripDeltaExitedPostings(final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta)
            throws XdStorageException {
        final java.util.Set<String> names = new java.util.HashSet<>();
        for (final XdStorageStringTermsLeaf leaf : delta.getRoots().values()) {
            names.addAll(leaf.getDocuments().values());
        }
        boolean mutated = false;
        for (final String fqcn : names) {
            try {
                final Class<?> cl = Class.forName(fqcn);
                if (!XdStorageObjectUtils.getClassInfo(cl).getFtsFields().isEmpty()) {
                    continue;
                }
            } catch (final Throwable unresolvedOrForeign) {
                continue;   // keep — the tolerant reader governs at the query time
            }
            int removed = 0;
            for (final XdStorageStringTermsLeaf leaf : delta.getRoots().values()) {
                final int before = leaf.getDocuments().size();
                leaf.getDocuments().entrySet().removeIf(p -> fqcn.equals(p.getValue()));
                removed += before - leaf.getDocuments().size();
            }
            final int tombs = delta.stripRetractedOf(fqcn);
            if (removed > 0 || tombs > 0) {
                mutated = true;
                log.warn("74-L2 hygiene: the delta stripped " + (removed + tombs)
                        + " stale postings/tombstones of " + fqcn);
            }
        }
        if (mutated) {
            // the delta's strip defers to the write-path flush as well — the same
            // read-tx-context constraint (a read tx never commits)
            pendingStripPersist = true;
        }
    }

    private XdStorageStringTermsCatalogue getOrCreateTermsCatalogue() throws XdStorageException {
        final XdStorageStringTermsCatalogue existing = peekCatalogue();
        if (existing != null) {
            return existing;
        }
        lock.lock();
        try {
            if (catalogueReference.get() == null) {
                final XdStorageStringTermsCatalogue fresh = new XdStorageStringTermsCatalogue();
                fresh.setId(XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID);
                if (catalogueReference.compareAndSet(null, fresh)) {
                    storage.save(fresh);
                }
            }
            return catalogueReference.get();
        } finally {
            lock.unlock();
        }
    }

    /** 74 L2: the read-only delta access (the live reference or the load-at-open;
     *  the absent delta = null — the pre-L2 bases never wrote one). */
    private io.github.xdstorage.fts.index.XdStorageStringTermsDelta peekDelta() throws XdStorageException {
        io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta = deltaReference.get();
        if (delta != null) {
            return delta;
        }
        lock.lock();
        try {
            delta = deltaReference.get();
            if (delta != null) {
                return delta;
            }
            delta = storage.load(io.github.xdstorage.fts.index.XdStorageStringTermsDelta.class,
                    io.github.xdstorage.fts.index.XdStorageStringTermsDelta.FTS_DELTA_ID);
            if (delta != null) {
                // THE TOMBSTONE SHAPE SANITIZER (2026-12-23): a pre-fix session could
                // persist the LinkedList fallback verbatim (an instantiable class — the
                // reader cannot tell disease from data); every Set-typed consumer
                // checkcasts, so normalize ONCE at the load-at-open, before any retract.
                final int converted = delta.normalizeRetractedShapes();
                if (converted > 0) {
                    log.warn("the FTS delta carried {} tombstone value(s) in a List shape"
                            + " — converted to LinkedHashSet (the Qwen append_body CCE heal)",
                            converted);
                }
                deltaReference.set(delta);
            }
            return delta;
        } finally {
            lock.unlock();
        }
    }

    /** 74 L2: the delta for the writes — creates (and persists) when absent. */
    private io.github.xdstorage.fts.index.XdStorageStringTermsDelta getOrCreateDelta()
            throws XdStorageException {
        final io.github.xdstorage.fts.index.XdStorageStringTermsDelta existing = peekDelta();
        if (existing != null) {
            return existing;
        }
        lock.lock();
        try {
            if (deltaReference.get() == null) {
                final io.github.xdstorage.fts.index.XdStorageStringTermsDelta fresh =
                        new io.github.xdstorage.fts.index.XdStorageStringTermsDelta();
                fresh.setId(io.github.xdstorage.fts.index.XdStorageStringTermsDelta.FTS_DELTA_ID);
                if (deltaReference.compareAndSet(null, fresh)) {
                    storage.save(fresh);
                }
            }
            return deltaReference.get();
        } finally {
            lock.unlock();
        }
    }

    /** 74 L2: THE MERGED ROOT VIEW — {@code (base − tombstones) ∪ delta}, or null
     *  when neither side has the stem. The search and the BM25 read through this:
     *  the per-record writes never touch the base, the view stitches the truth
     *  together at the query time. The tombstoned base postings are skipped; the
     *  delta's postings win (they are the fresher truth for the same document). */
    private XdStorageStringTermsLeaf leafView(final String stem,
            final XdStorageStringTermsCatalogue catalogue,
            final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta) {
        final XdStorageStringTermsLeaf baseLeaf = catalogue == null ? null : catalogue.getRoot(stem);
        final XdStorageStringTermsLeaf deltaLeaf = delta == null ? null : delta.getRoot(stem);
        final java.util.Set<String> tombstones =
                delta == null ? null : delta.getRetracted().get(stem);
        if (baseLeaf == null && deltaLeaf == null) {
            return null;
        }
        boolean needsStitch = deltaLeaf != null || (tombstones != null && !tombstones.isEmpty());
        if (!needsStitch) {
            return baseLeaf;   // the pure-base root: the hot path, no copy
        }
        final XdStorageStringTermsLeaf merged = new XdStorageStringTermsLeaf(stem);
        if (baseLeaf != null) {
            merged.getWords().addAll(baseLeaf.getWords());
            for (final Map.Entry<String, String> posting : baseLeaf.getDocuments().entrySet()) {
                if (tombstones == null || !tombstones.contains(posting.getKey())) {
                    merged.getDocuments().put(posting.getKey(), posting.getValue());
                }
            }
        }
        if (deltaLeaf != null) {
            merged.getWords().addAll(deltaLeaf.getWords());
            merged.getDocuments().putAll(deltaLeaf.getDocuments());
        }
        return merged;
    }

    /** 47 FTS (the design §2): the class's FTS state — the fields from the class
     *  metadata, the state from the catalogue presence, the doc count = the
     *  distinct postings of the class (the read-only walk).
     *
     * @param clazz the entity class to report
     * @return the status (the fields, the state, the doc count, the truncation limits)
     * @throws io.github.xdstorage.exceptions.XdStorageException on a storage-level failure
     */
    public XdStorageFullTextStatus statusOf(final Class<?> clazz) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(clazz);
        final List<String> fields = new ArrayList<>(clInfo.getFtsFields().keySet());
        // the status serves OUTSIDE the transactions — the load + the walk run in
        // the short internal probe tx (the explain pattern), rolled back immediately;
        // the LAZY leaf fields = accessible only in-transaction (the live run caught it)
        XdStorageStringTermsCatalogue catalogue = catalogueReference.get();
        int documents = -1;
        if (catalogue != null) {
            documents = countClassDocuments(catalogue, clazz.getName());
        } else {
            final IXdStorageTransaction probeTx = storage.beginTransaction();
            try {
                catalogue = storage.load(XdStorageStringTermsCatalogue.class,
                        XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID);
                if (catalogue != null) {
                    documents = countClassDocuments(catalogue, clazz.getName());
                    catalogueReference.compareAndSet(null, catalogue);
                }
            } finally {
                storage.rollbackTransaction(probeTx);
            }
        }
        // 74 FTSCALE L1: the indexed-prefix limits named honestly
        final java.util.Map<String, Integer> truncated = new java.util.LinkedHashMap<>();
        for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
            final int maxChars = field.getFieldInfo().getFtsMaxChars();
            if (maxChars > 0) {
                truncated.put(field.getName(), Integer.valueOf(maxChars));
            }
        }
        final XdStorageFullTextStatus status;
        if (fields.isEmpty() || catalogue == null) {
            status = new XdStorageFullTextStatus(clazz.getName(),
                    XdStorageFullTextStatus.State.MISSING, fields, 0);
        } else {
            status = new XdStorageFullTextStatus(clazz.getName(),
                    XdStorageFullTextStatus.State.BUILT, fields, documents);
        }
        status.setTruncatedFields(truncated);
        return status;
    }

    private int countClassDocuments(final XdStorageStringTermsCatalogue catalogue,
            final String fqcn) {
        final java.util.Set<String> ids = new java.util.HashSet<>();
        for (final XdStorageStringTermsLeaf leaf : catalogue.getRoots().values()) {
            for (final Map.Entry<String, String> posting : leaf.getDocuments().entrySet()) {
                if (fqcn.equals(posting.getValue())) {
                    ids.add(posting.getKey());
                }
            }
        }
        // 74 L2: the delta's postings count too — WITHOUT the tombstone filter.
        // The tombstones strike the BASE side only (the search's leafView merges
        // the delta postings unfiltered — the delta is the fresher truth for the
        // same document); the delta's own postings for a deleted record are
        // removed physically, so the filter protected nothing. The old filter
        // shadowed every UPDATED document: the update tombstones the old stems
        // and re-embeds the same composite keys, so the count read 0 while the
        // search answered (the senior-java live finding 2026-12-28: 46 records
        // rebuilt → documents=0). The crash-window double (the doc in both the
        // base and the delta) dedups by the composite key in the id set.
        try {
            final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta = peekDelta();
            if (delta != null) {
                for (final XdStorageStringTermsLeaf leaf : delta.getRoots().values()) {
                    for (final Map.Entry<String, String> posting : leaf.getDocuments().entrySet()) {
                        if (fqcn.equals(posting.getValue())) {
                            ids.add(posting.getKey());
                        }
                    }
                }
            }
        } catch (final XdStorageException ignore) {
            // the status probe stays side-effect-free on the delta read failure
        }
        return ids.size();
    }
}
