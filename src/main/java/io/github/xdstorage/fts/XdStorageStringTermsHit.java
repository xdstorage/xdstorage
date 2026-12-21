package io.github.xdstorage.fts;

import java.util.*;
import java.util.stream.Collectors;

public final class XdStorageStringTermsHit {

    private final Object objectId;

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
    private Set<String> matchedFields = new LinkedHashSet<>();

    public static Builder builder() {
        return new Builder();
    }
    private XdStorageStringTermsHit(Object objectId, List<String> words, Object object) {
        this.objectId = objectId;
        this.words = words;
        this.object = object;
    }

    public Object getObjectId() {
        return objectId;
    }

    public List<String> getWords() {
        return words;
    }

    public Object getObject() {
        return object;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Map<String, Integer> getWordCounts() {
        return wordCounts;
    }

    public void setWordCounts(Map<String, Integer> wordCounts) {
        this.wordCounts = wordCounts;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public List<String> getSentences() {
        return sentences;
    }

    public void setSentences(List<String> sentences) {
        this.sentences = sentences;
    }

    public double getScore() {
        return score;
    }

    public void setScore(double score) {
        this.score = score;
    }

    public boolean isFuzzy() {
        return fuzzy;
    }

    public void setFuzzy(boolean fuzzy) {
        this.fuzzy = fuzzy;
    }

    /** 74 FTSCALE L1: the honest partial-index marker (see the field javadoc). */
    public boolean isIndexedPartial() {
        return indexedPartial;
    }

    public void setIndexedPartial(boolean indexedPartial) {
        this.indexedPartial = indexedPartial;
    }

    /** 78 AGENTUX: the whole-document FTS-text size (the chars). */
    public int getBodyChars() {
        return bodyChars;
    }

    public void setBodyChars(int bodyChars) {
        this.bodyChars = bodyChars;
    }

    /** 83 AUDIT2: the head-based enrichment marker (see the field javadoc). */
    public boolean isEnrichmentCapped() {
        return enrichmentCapped;
    }

    public void setEnrichmentCapped(boolean enrichmentCapped) {
        this.enrichmentCapped = enrichmentCapped;
    }

    /** 83 AUDIT2: the distinct matched stems (see the field javadoc). */
    public int getMatchedStems() {
        return matchedStems;
    }

    public void setMatchedStems(int matchedStems) {
        this.matchedStems = matchedStems;
    }

    public String getField() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }

    /** The FTS field names of THIS document holding at least one matched form. */
    public Set<String> getMatchedFields() {
        return matchedFields;
    }

    public void setMatchedFields(Set<String> matchedFields) {
        this.matchedFields = matchedFields != null ? matchedFields : new LinkedHashSet<>();
    }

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

        public Builder addObject(Object objectId, String word, Object object) {
            return addObject(objectId, objectId, word, object);
        }

        /** 67 FTYSPOSTEM: the COLLECTOR key = the (class + id) composite — the bare id
         *  collided across the classes (two records with id=1 merged into one hit and
         *  the class filter silently dropped the survivor's neighbor). The HIT id
         *  stays the bare doc id (the card shape the consumers pin). */
        public Builder addObject(Object collectorKey, Object hitId, String word, Object object) {
            HitData data = collector.computeIfAbsent(collectorKey, k -> new HitData(object));
            data.hitId = hitId;
            data.words.add(word);
            return this;
        }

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
