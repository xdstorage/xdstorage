package io.github.xdstorage.fts;

import java.util.*;
import java.util.stream.Collectors;

/** One FTS search hit: the document id, the matched query roots (the stemmed
 *  words), the matched field names, the fuzzy flag, and the honest
 *  partial-index marker. */
public final class XdStorageStringTermsHit {

    /** The document's record id. */
    private final Object objectId;

    /** The matched query roots (the stemmed forms). */
    private final List<String> words;

    private final Object object;

    /** 47 FTS v3 «карточка знаний» (the maintainer's format, 2026-12-17): the
     *  compact hit for the context-limited models — not the whole body: the id,
     *  the title (the slug), the matched words with the per-document counts,
     *  the tags, the sentences containing the matches. */
    private String title;
    private Map<String, Integer> wordCounts = new LinkedHashMap<>();
    private List<String> tags = new ArrayList<>();
    private List<String> sentences = new ArrayList<>();

    /** 47 FTS phase-2: the BM25 score (Σ idf × tf-saturation; the ranking
     *  secondary after the matched-root count). */
    private double score;
    /** phase-2: true when ANY matched root = the fuzzy (Damerau) match, not the exact. */
    private boolean fuzzy;
    /** phase-2: THE FIELD where the match landed (the best-field by the counts). */
    private String field;
    /** 74 FTSCALE L1: true when THIS document's FTS field carries an indexed-prefix
     *  limit (maxChars) and the full text EXCEEDED it — the mid-body matches may be
     *  missing from the index; load the document for the full text. */
    private boolean indexedPartial;
    /** 78 AGENTUX: the document's total FTS-text size (the chars) — the context
     *  budget signal BEFORE the read (the user's longest note = 346K chars; one
     *  full read would flood the agent's context). */
    private int bodyChars;
    /** 83 AUDIT2: true when the card enrichment ran on the TRUNCATED texts (the
     *  60K-per-field cap) — the word counts/sentences = head-based, the tail not
     *  scanned. The giant notes answer fast and the hint names it. */
    private boolean enrichmentCapped;
    /** 83 AUDIT2: the count of the DISTINCT MATCHED STEMS for this document
     *  (not the surface forms — one root = many forms). The weakOr detector:
     *  the multi-word query answered entirely by the single-stem matches = the
     *  common-word trap. */
    private int matchedStems;
    /** THE FTS INDEX SCOPE (2026-12-18): the FTS fields of THIS document where ANY
     *  matched form occurs — the carrier for the find(cl, indexName, ...) filter. */
    /** The field names where the query matched. */
    private Set<String> matchedFields = new LinkedHashSet<>();

    /** Starts the builder chain.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }
    private XdStorageStringTermsHit(Object objectId, List<String> words, Object object) {
        this.objectId = objectId;
        this.words = words;
        this.object = object;
    }

    /** The document's record id.
     *
     * @return the id
     */
    public Object getObjectId() {
        return objectId;
    }

    /** The matched query roots.
     *
     * @return the stemmed words
     */
    public List<String> getWords() {
        return words;
    }

    /** The loaded document object (the materialized hit).
     *
     * @return the document object
     */
    public Object getObject() {
        return object;
    }

    /** The the hit document title.
     *
     * @return the hit document title
     */
    public String getTitle() {
        return title;
    }

    /** Sets the hit document title.
     *
     * @param title the hit document title
     */
    public void setTitle(String title) {
        this.title = title;
    }

    /** The the per-word occurrence counts.
     *
     * @return the per-word occurrence counts
     */
    public Map<String, Integer> getWordCounts() {
        return wordCounts;
    }

    /** Sets the per-word occurrence counts.
     *
     * @param wordCounts the per-word occurrence counts
     */
    public void setWordCounts(Map<String, Integer> wordCounts) {
        this.wordCounts = wordCounts;
    }

    /** The the document tags.
     *
     * @return the document tags
     */
    public List<String> getTags() {
        return tags;
    }

    /** Sets the document tags.
     *
     * @param tags the document tags
     */
    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    /** The the matching sentences (the context snippets).
     *
     * @return the matching sentences (the context snippets)
     */
    public List<String> getSentences() {
        return sentences;
    }

    /** Sets the matching sentences (the context snippets).
     *
     * @param sentences the matching sentences (the context snippets)
     */
    public void setSentences(List<String> sentences) {
        this.sentences = sentences;
    }

    /** The the relevance score.
     *
     * @return the relevance score
     */
    public double getScore() {
        return score;
    }

    /** Sets the relevance score.
     *
     * @param score the relevance score
     */
    public void setScore(double score) {
        this.score = score;
    }

    /** The the fuzzy-match flag.
     *
     * @return the fuzzy-match flag
     */
    public boolean isFuzzy() {
        return fuzzy;
    }

    /** Marks the hit as a fuzzy match (the Damerau-tier candidate).
     *
     * @param fuzzy the fuzzy flag
     */
    public void setFuzzy(boolean fuzzy) {
        this.fuzzy = fuzzy;
    }

    /** 74 FTSCALE L1: the honest partial-index marker (see the field javadoc).
     *
     * @return the partial-index flag
     */
    public boolean isIndexedPartial() {
        return indexedPartial;
    }

    /** Sets the honest partial-index marker.
     *
     * @param indexedPartial the flag
     */
    public void setIndexedPartial(boolean indexedPartial) {
        this.indexedPartial = indexedPartial;
    }

    /** 78 AGENTUX: the whole-document FTS-text size (the chars).
     *
     * @return the body chars
     */
    public int getBodyChars() {
        return bodyChars;
    }

    /** 78 AGENTUX: sets the whole-document FTS-text size.
     *
     * @param bodyChars the size
     */
    public void setBodyChars(int bodyChars) {
        this.bodyChars = bodyChars;
    }

    /** 83 AUDIT2: the head-based enrichment marker (see the field javadoc).
     * @return the enrichment capped
     */
    public boolean isEnrichmentCapped() {
        return enrichmentCapped;
    }

    /** Sets the enrichment capped.
      * @param enrichmentCapped the enrichment capped
     */
    public void setEnrichmentCapped(boolean enrichmentCapped) {
        this.enrichmentCapped = enrichmentCapped;
    }

    /** 83 AUDIT2: the distinct matched stems (see the field javadoc).
     * @return the matched stems
     */
    public int getMatchedStems() {
        return matchedStems;
    }

    /** Sets the matched stem count.
     *
     * @param matchedStems the matched stem count
     */
    public void setMatchedStems(int matchedStems) {
        this.matchedStems = matchedStems;
    }

    /** The the field the hit came from.
     *
     * @return the field the hit came from
     */
    public String getField() {
        return field;
    }

    /** Sets the field the hit came from.
     *
     * @param field the field the hit came from
     */
    public void setField(String field) {
        this.field = field;
    }

    /** The FTS field names of THIS document holding at least one matched form.
     * @return the matched fields
     */
    public Set<String> getMatchedFields() {
        return matchedFields;
    }

    /** Sets the field names where the query matched.
     *
     * @param matchedFields the field names where the query matched
     */
    public void setMatchedFields(Set<String> matchedFields) {
        this.matchedFields = matchedFields != null ? matchedFields : new LinkedHashSet<>();
    }

    /** The member.
     */
    public static final class Builder {

        private final class HitData {
            private final Object object;
            private final Set<String> words = new LinkedHashSet<>();

            private Object hitId;

            public HitData(Object object) {
                this.object = object;
            }
        }

        private final Map<Object, HitData> collector = new HashMap<>();

        Builder() {

        }

        /** Adds one word occurrence for the object keyed by its bare id.
         * @param objectId the owning object's id (the collector key)
         * @param word     the stemmed word occurrence
         * @param object   the loaded record instance
         * @return this builder
         */
        public Builder addObject(Object objectId, String word, Object object) {
            return addObject(objectId, objectId, word, object);
        }

        /** 67 FTYSPOSTEM: the COLLECTOR key = the (class + id) composite — the bare id
         *  collided across the classes (two records with id=1 merged into one hit and
         *  the class filter silently dropped the survivor's neighbor). The HIT id
         *  stays the bare doc id (the card shape the consumers pin).
         * @param collectorKey the (class + id) composite collector key
         * @param hitId        the bare document id (the hit card id)
         * @param word         the stemmed word occurrence
         * @param object       the loaded record instance
         * @return this builder
         */
        public Builder addObject(Object collectorKey, Object hitId, String word, Object object) {
            HitData data = collector.computeIfAbsent(collectorKey, k -> new HitData(object));
            data.hitId = hitId;
            data.words.add(word);
            return this;
        }

        /** Build.
          * @return the build
         */
        public List<XdStorageStringTermsHit> build() {
            List<XdStorageStringTermsHit> result = new ArrayList<>();

            collector.forEach((collectorKey, objectData) -> result.add(
                    new XdStorageStringTermsHit(objectData.hitId,
                            new ArrayList<>(objectData.words), objectData.object)));

            // 47 FTS D-RANK (§7.1): the OR-ranked primary = the DISTINCT matched-term
            // count DESC — the documents matching more query words rank first; the
            // previous sort was ASCENDING (the weakest first — the anti-ranking)
            return Collections.unmodifiableList(
                    result.stream().sorted(Comparator.comparingInt((XdStorageStringTermsHit h) -> h.words.size())
                                    .reversed()).collect(Collectors.toList())
            );
        }
    }
}
