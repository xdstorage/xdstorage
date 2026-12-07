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

package io.github.xdstorage.model;

import io.github.xdstorage.serialization.yaml.YamlLineToken;
import io.github.xdstorage.serialization.yaml.XdStorageYamlTokenizer;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * DATACLI 83 (docs/tasks/2.2.0/83): the STRUCTURE-only reader over the engine's CANYAML
 * tokenizer — a CANYAML-form file comes back as the plain nested maps/lists WITHOUT
 * resolving or instantiating any class named in it. The trust boundary (TRUSTBDY 37)
 * stays load-bearing: this reader is the metadata-level walk the exports use (the
 * field values as the stored scalars and the nested blocks), never the entity
 * materialization the typed reader performs.
 *
 * <p>The values it returns are the strings and the nested maps/lists. A key with no
 * inline value and no children parses to the empty string. Engine-internal — the
 * model namespace's companion, not a public serialization API.</p>
 */
public final class YamlStructureReader {

    private final List<YamlLineToken> tokens;
    private int position;

    private YamlStructureReader(final String text) throws IOException {
        this.tokens = new ArrayList<>();
        final XdStorageYamlTokenizer tokenizer = new XdStorageYamlTokenizer(new StringReader(text));
        YamlLineToken token;
        while ((token = tokenizer.nextToken()) != null) {
            if (!XdStorageYamlTokenizer.EOF_SENTINEL_KEY.equals(token.key)) {
                tokens.add(token);
            }
        }
    }

    /**
     * Parses the whole document into the nested maps/lists.
     *
     * @param text the CANYAML-form text
     * @return the root mapping
     * @throws IOException when the tokenizer fails
     */
    public static Map<String, Object> parse(final String text) throws IOException {
        return new YamlStructureReader(text).parseMapping(0, -1);
    }

    private Map<String, Object> parseMapping(final int level, final int stopItemLevel) throws IOException {
        final Map<String, Object> result = new LinkedHashMap<>();
        while (position < tokens.size()) {
            final YamlLineToken token = tokens.get(position);
            if (token.level < level) {
                break;
            }
            if (token.isListItem && token.level <= stopItemLevel) {
                break;
            }
            if (token.level != level) {
                position++;
                continue;
            }
            position++;
            if (token.value != null) {
                result.put(token.key, token.value);
                continue;
            }
            final YamlLineToken next = position < tokens.size() ? tokens.get(position) : null;
            if (next != null && next.isListItem && next.level == level) {
                result.put(token.key, parseList(level));
            } else if (next != null && !next.isListItem && next.level == level + 1) {
                result.put(token.key, parseMapping(level + 1, stopItemLevel));
            } else if (next != null && next.isListItem && next.level == level + 1) {
                result.put(token.key, parseList(level + 1));
            } else {
                result.put(token.key, "");
            }
        }
        return result;
    }

    private List<Object> parseList(final int itemLevel) throws IOException {
        final List<Object> result = new ArrayList<>();
        while (position < tokens.size()) {
            final YamlLineToken token = tokens.get(position);
            if (token.level != itemLevel || !token.isListItem) {
                break;
            }
            position++;
            if (token.value != null && (token.key == null || token.key.isEmpty())) {
                result.add(token.value);
                continue;
            }
            final Map<String, Object> entry = new TreeMap<>();
            if (token.key != null && !token.key.isEmpty()) {
                entry.put(token.key, token.value != null ? token.value : "");
            }
            entry.putAll(parseMapping(itemLevel + 1, itemLevel));
            result.add(entry);
        }
        return result;
    }
}
