/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.fts.index;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 47 FTS: the analyzer unit pack — the pipeline tokenize → lowercase → stem →
 * stop-core drop. The stems pin the REAL regex-stemmer outputs (the leftmost
 * $-anchored suffix strip): the tests double as the contract for the trie terms.
 */
@DisplayName("47 FTS: the analyzer pipeline")
public class XdStorageFullTextAnalyzerTest {

    private final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();

    @Test
    @DisplayName("RU: восстановление → восстановлен")
    public void ruStemNoun() {
        assertEquals(Arrays.asList("восстановлен"), analyzer.analyze("Восстановление"));
    }

    @Test
    @DisplayName("RU: словоизменение −ние/−ния сводится к одному стему")
    public void ruInflectionFamilyCollapses() {
        assertEquals(
                analyzer.analyze("восстановление"),
                analyzer.analyze("восстановления"),
                "the inflected forms must share the stem (the recall contract)");
    }

    @Test
    @DisplayName("RU: журнал → журна (усечение −а/−л хвоста)")
    public void ruStemTruncatesTail() {
        assertEquals(Arrays.asList("журна"), analyzer.analyze("журнал"));
        assertEquals(Arrays.asList("журна"), analyzer.analyze("журнала"));
    }

    @Test
    @DisplayName("RU: версия → верс (ия-семейство)")
    public void ruIyaFamily() {
        assertEquals(Arrays.asList("верс"), analyzer.analyze("версия"));
    }

    @Test
    @DisplayName("EN: running → run (79 Snowball — the family merged)")
    public void enStemming() {
        assertEquals(Arrays.asList("run"), analyzer.analyze("running"));
        assertEquals(Arrays.asList("checkpoint"), analyzer.analyze("checkpoint"));
    }

    @Test
    @DisplayName("стоп-слова RU и EN выпадают полностью")
    public void stopWordsDroppedBothLanguages() {
        assertEquals(Arrays.asList(), analyzer.analyze("и или в на под"));
        assertEquals(Arrays.asList(), analyzer.analyze("the and or in of"));
        assertEquals(Arrays.asList("журна", "checkpoint"),
                analyzer.analyze("журнал и checkpoint the"),
                "the stop-words drop, the content words survive");
    }

    @Test
    @DisplayName("смешанный текст: стемы + EN + число, порядок = порядок токенов")
    public void mixedTextPipeline() {
        assertEquals(Arrays.asList("журна", "checkpoint", "2"), analyzer.analyze("Журнал and checkpoint 2"));
    }

    @Test
    @DisplayName("числа сохраняются как термы (включая точечные версии)")
    public void numbersPreserved() {
        assertEquals(Arrays.asList("2", "100"), analyzer.analyze("2 100"));
        // 47 FTS v2: the versions split honestly (was [2.3.0] — the dot-glued garbage)
        assertEquals(Arrays.asList("2", "3", "0"), analyzer.analyze("2.3.0"));
    }

    @Test
    @DisplayName("null/пустой/пробельный текст → пустой список")
    public void nullAndEmptySafe() {
        assertEquals(Arrays.asList(), analyzer.analyze(null));
        assertEquals(Arrays.asList(), analyzer.analyze(""));
        assertEquals(Arrays.asList(), analyzer.analyze("   \t\n"));
    }

    @Test
    @DisplayName("терм обрезается до 64 символов")
    public void termLengthCapped() {
        final List<String> terms = analyzer.analyze(new String(new char[100]).replace('\0', 'а'));
        assertEquals(1, terms.size());
        assertEquals(64, terms.get(0).length(), "MAX_TERM_LENGTH = 64");
    }

    @Test
    @DisplayName("дубликаты слов схлопываются, регистр не важен")
    public void duplicatesCollapseCaseInsensitive() {
        assertEquals(Arrays.asList("журна"), analyzer.analyze("журнал ЖУРНАЛ Журнал"));
    }

    @Test
    @DisplayName("слэши/равно/точки режут токены: пути и ссылки без мусорных корней")
    public void punctuationBoundariesSplit() {
        // 47 FTS v2 (the live-run fix): «фазу/фикс-блок» = the garbage root before
        assertEquals(Arrays.asList("фаз", "фикс", "блок"), analyzer.analyze("фазу/фикс-блок"));
        assertEquals(Arrays.asList("id", "1613"), analyzer.analyze("id=1613"));
        assertEquals(Arrays.asList("branch", "2", "3", "0"), analyzer.analyze("branch:2.3.0"));
        // the analyzeByRoot: the same boundary for the per-word grouping
        final java.util.Map<String, java.util.Set<String>> byRoot =
                analyzer.analyzeByRoot("журнал/чекпоинт");
        assertEquals(new java.util.LinkedHashSet<>(Arrays.asList("журнал")),
                byRoot.get("журна"));
        assertEquals(new java.util.LinkedHashSet<>(Arrays.asList("чекпоинт")),
                byRoot.get("чекпоинт"));
    }

    @Test
    @DisplayName("isStopWord различает стоп-ядро и содержательные слова")
    public void stopWordProbe() {
        assertTrue(XdStorageFullTextAnalyzer.isStopWord("и"));
        assertTrue(XdStorageFullTextAnalyzer.isStopWord("the"));
        assertFalse(XdStorageFullTextAnalyzer.isStopWord("журна"));
        assertFalse(XdStorageFullTextAnalyzer.isStopWord("checkpoint"));
    }

    @Test
    @DisplayName("стоп-ядра RU/EN непусты и read-only")
    public void stopCoresExposed() {
        assertFalse(XdStorageFullTextAnalyzer.getRuStopCore().isEmpty());
        assertFalse(XdStorageFullTextAnalyzer.getEnStopCore().isEmpty());
    }
}
