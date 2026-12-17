package io.github.xdstorage.fts;

import java.util.*;
import java.util.stream.Collectors;

public final class XdStorageStringTermsHit {

    private final Object objectId;

    private final List<String> words;

    private final Object object;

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

    public static final class Builder {

        private final class HitData {
            private final Object object;
            private final Set<String> words = new LinkedHashSet<>();

            public HitData(Object object) {
                this.object = object;
            }
        }

        private final Map<Object, HitData> collector = new HashMap<>();

        Builder() {

        }

        public Builder addObject(Object objectId, String word, Object object) {
            HitData data = collector.computeIfAbsent(objectId, oId -> new HitData(object));
            data.words.add(word);
            return this;
        }

        public List<XdStorageStringTermsHit> build() {
            List<XdStorageStringTermsHit> result = new ArrayList<>();

            collector.forEach((objectId, objectData) -> result.add(
                    new XdStorageStringTermsHit(objectId, new ArrayList<>(objectData.words), objectData.object)));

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
