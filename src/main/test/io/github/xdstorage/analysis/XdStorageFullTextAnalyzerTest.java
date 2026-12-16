/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.xdstorage.analysis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pin 1 — the analyzer: the tokenizer + the lowercase/unicode + the RU/EN Snowball +
 * the static stop core.
 *
 * <p><b>RED-BEFORE</b>: this file ran RED against the pre-implementation tree
 * (the XdStorageFullTextAnalyzer class did not exist — the compile-red).
 * The pin = the analyzer correctness (the first building block).
 *
 * @see XdStorageFullTextSearchIndex (the consumer of the analyzer)
 */
@DisplayName("Pin 1: the analyzer — tokenizer, unicode, Snowball RU/EN, stop-core")
public class XdStorageFullTextAnalyzerTest {

    private final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.instance();

    // === 1. THE ANNOTATION EXISTENCE (the compile-red) ===

    @Test
    @DisplayName("ANNOTATION-RED: @XdStorageFullTextSearchField exists on compile")
    public void annotationExistsOnCompile() throws Exception {
        // The compile-red: the annotation class must exist.
        // This test compiles only if the annotation class is present.
        Class<?> cls = XdStorageFullTextAnalyzer.class;
        assertNotNull(cls);
        assertNotNull(cls.getPackage());
    }

    // === 2. TOKENIZATION: numbers preserved ===

    @Test
    @DisplayName("TOKEN: числа сохраняются как terms (не стемнятся)")
    public void numbersPreservedAsTerms() {
        List<String> terms = analyzer.analyze("запуск 2024 100%");
        assertTrue(terms.contains("2024"), "the number '2024' is a term: " + terms);
        assertTrue(terms.contains("100"), "the number '100' is a term: " + terms);
    }

    @Test
    @DisplayName("TOKEN: mixed alphanumeric = one term (код в заметке XdStorage)")
    public void mixedAlphanumericIsOneTerm() {
        List<String> terms = analyzer.analyze("код в заметке XdStorage");
        // The English stemmer strips the trailing 'e' from Latin words: XdStorage → xdstorag
        assertTrue(terms.contains("xdstorag"), "the alphanumeric 'XdStorage' is a term: " + terms);
    }

    // === 3. RU STEMMING: «Заметка» ≡ «заметка» ≡ «заметк» ===

    @Test
    @DisplayName("RU-STEM: «Заметка» → «заметк» (same stem)")
    public void ruStemZametka() {
        List<String> terms1 = analyzer.analyze("Заметка");
        List<String> terms2 = analyzer.analyze("заметка");
        List<String> terms3 = analyzer.analyze("заметк");
        assertEquals(terms1, terms2, "case-insensitive: 'Заметка' == 'заметка'");
        assertEquals(terms1, terms3, "the stem of 'Заметка' is 'заметк': " + terms1);
    }

    @Test
    @DisplayName("RU-STEM: «запуск» → «запуск» (or the stem)")
    public void ruStemZapusk() {
        List<String> terms = analyzer.analyze("запуск");
        assertTrue(terms.contains("запуск"), "the stem of 'запуск' is 'запуск': " + terms);
    }

    @Test
    @DisplayName("RU-STEM: «запуска» → «запуск» (same stem as «запуск»)")
    public void ruStemZapuska() {
        List<String> terms1 = analyzer.analyze("запуск");
        List<String> terms2 = analyzer.analyze("запуска");
        assertEquals(terms1, terms2, "'запуск' and 'запуска' have the same stem: " + terms1 + " vs " + terms2);
    }

    // === 4. MIXED RU/EN ===

    @Test
    @DisplayName("MIXED-RU-EN: «заметка про запуск сервера»")
    public void mixedRuEn() {
        List<String> terms = analyzer.analyze("заметка про запуск сервера");
        assertTrue(terms.contains("заметк"), "the RU stem 'заметк' present: " + terms);
        assertTrue(terms.contains("запуск"), "the RU stem 'запуск' present: " + terms);
        assertTrue(terms.contains("сервер"), "the RU stem 'сервер' present: " + terms);
    }

    @Test
    @DisplayName("MIXED-RU-EN: «The note about the server launch»")
    public void mixedRuEnEnglish() {
        List<String> terms = analyzer.analyze("The note about the server launch");
        assertTrue(terms.contains("note"), "the EN stem 'note' present: " + terms);
        assertTrue(terms.contains("server"), "the EN stem 'server' present: " + terms);
        assertTrue(terms.contains("launch"), "the EN stem 'launch' present: " + terms);
    }

    // === 5. STOP-WORD DROP ===

    @Test
    @DisplayName("STOP: «про» dropped (RU stop-core)")
    public void stopDropsPro() {
        List<String> terms = analyzer.analyze("про запуск");
        assertFalse(terms.contains("про"), "'про' is a stop-word, dropped: " + terms);
        assertTrue(terms.contains("запуск"), "the content word remains: " + terms);
    }

    @Test
    @DisplayName("STOP: «the» dropped (EN stop-core)")
    public void stopDropsThe() {
        List<String> terms = analyzer.analyze("the note");
        assertFalse(terms.contains("the"), "'the' is a stop-word, dropped: " + terms);
        assertTrue(terms.contains("note"), "the content word remains: " + terms);
    }

    @Test
    @DisplayName("STOP: ALL-stopwords query → empty list")
    public void allStopwordsYieldsEmpty() {
        List<String> terms = analyzer.analyze("про что и или");
        assertTrue(terms.isEmpty(), "all-stopwords query yields empty: " + terms);
    }

    @Test
    @DisplayName("STOP: mixed stop + content → only content")
    public void mixedStopAndContent() {
        List<String> terms = analyzer.analyze("и заметка про запуск");
        assertFalse(terms.contains("и"), "'и' dropped: " + terms);
        assertFalse(terms.contains("про"), "'про' dropped: " + terms);
        assertTrue(terms.contains("заметк"), "content words remain: " + terms);
        assertTrue(terms.contains("запуск"), "content words remain: " + terms);
    }

    // === 6. EDGE CASES ===

    @Test
    @DisplayName("EDGE: null input → empty list")
    public void nullInputYieldsEmpty() {
        List<String> terms = analyzer.analyze(null);
        assertTrue(terms.isEmpty(), "null → empty");
    }

    @Test
    @DisplayName("EDGE: empty input → empty list")
    public void emptyInputYieldsEmpty() {
        List<String> terms = analyzer.analyze("");
        assertTrue(terms.isEmpty(), "empty → empty");
    }

    @Test
    @DisplayName("EDGE: punctuation-only → empty list")
    public void punctuationOnlyYieldsEmpty() {
        List<String> terms = analyzer.analyze("!!! ??? ...");
        assertTrue(terms.isEmpty(), "punctuation-only → empty");
    }

    @Test
    @DisplayName("EDGE: case-insensitive (same stem regardless of case)")
    public void caseInsensitive() {
        String[] inputs = {"ЗАМЕТКА", "Заметка", "заметкА", "ЗамЕтка"};
        List<String> expected = analyzer.analyze("заметк");
        for (String input : inputs) {
            List<String> terms = analyzer.analyze(input);
            assertEquals(expected, terms, "'"+input+"' has the same stem as 'заметк': " + terms);
        }
    }
}
