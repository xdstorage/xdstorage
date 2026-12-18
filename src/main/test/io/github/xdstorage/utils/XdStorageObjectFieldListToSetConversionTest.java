package io.github.xdstorage.utils;

import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * THE LIST→SET CONVERSION (2026-12-19, the silent-loss round): the reader's
 * non-instantiable-collection fallback (the old-writer shapes like
 * ConcurrentHashMap$KeySetView have no usable constructor) lands a LIST where
 * the field holds a SET — the plain reflective set refused and the field
 * silently stayed at its construction default: THE DATA LOST on every reload
 * (the v2.1 FTS catalogue's words rode empty on the cold path). The set now
 * converts the List into a LinkedHashSet when the setter expects a Set — the
 * old-writer files heal on load without the rebuild.
 */
@DisplayName("XdStorageObjectField.set: the List converts into the Set field")
public class XdStorageObjectFieldListToSetConversionTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class SetHolder {
        @XdStorageObjectId
        private Long id;
        private Set<String> words = new LinkedHashSet<>();
        public Long getId() { return id; }
        public void setId(final Long v) { id = v; }
        public Set<String> getWords() { return words; }
        public void setWords(final Set<String> w) { words = w; }
    }

    @Test
    @DisplayName("a List value lands in a Set field as a LinkedHashSet with the items")
    public void listConvertsIntoSetField() throws Exception {
        final SetHolder holder = new SetHolder();
        holder.setId(1L);
        final XdStorageObjectField field = new XdStorageObjectField(
                SetHolder.class.getDeclaredField("words"),
                SetHolder.class.getMethod("setWords", Set.class),
                SetHolder.class.getMethod("getWords"),
                XdStorageClassMetadataRegistry.buildFieldInfo(
                        SetHolder.class.getDeclaredField("words"),
                        SetHolder.class.getMethod("getWords"))
        );
        final List<String> readBackedList = Arrays.asList("durability", "recovery");
        field.set(holder, readBackedList);
        final Set<String> words = holder.getWords();
        assertEquals(new LinkedHashSet<>(Arrays.asList("durability", "recovery")), words,
                "the items converted, the order kept");
        assertInstanceOf(LinkedHashSet.class, words, "the converted set type");
    }
}
