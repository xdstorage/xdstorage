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

package io.github.xdstorage.fts.index;

import java.util.*;
import java.util.Arrays;

/**
 * The analyzer pipeline for XdStorage FTS (Phase 1 — the Pin 1 target).
 *
 * <p>Pipeline: <b>tokenize</b> (unicode-letter/digit sequences) →
 * <b>lowercase</b> → <b>stem</b> (Snowball RU/EN) → <b>stop-core drop</b>.
 * Numbers are preserved as terms.
 *
 * <p>The analyzer is stateless — it can be shared across threads. The
 * {@code analyze(String)} method produces a sorted list of terms (the
 * postings' term key).
 *
 * @see io.github.xdstorage.fts.XdStorageFullTextSearchManager
 */
public final class XdStorageFullTextAnalyzer {

    /** The singleton ctor: the analyzer is stateless. */
    private XdStorageFullTextAnalyzer() {
    }

    /** The static stop-core for RU (~150 function words). The core is the
     * pure function-word vocabulary — language-stable, never corpus-dependent.
     * Includes both raw forms and pre-stemmed variants (the stemmer doesn't
     * change words like "или", "про", "за" — they must be present as-is). */
    private static final Set<String> RU_STOP_CORE = new HashSet<>(Arrays.asList(
            // conjunctions
            "а", "и", "но", "да", "то",
            // pronouns
            "он", "она", "оно", "они", "его", "её", "их", "ему", "ей", "им", "их",
            "я", "ты", "мы", "вы", "мне", "тебе", "нам", "вам", "меня", "тебя",
            "него", "нее", "них", "нём", "ней", "ими", "собой", "себя", "себе",
            "себе", "сам", "сама", "само", "сами",
            // prepositions
            "в", "на", "из", "с", "по", "у", "к", "о", "об", "от", "до", "для",
            "перед", "после", "над", "под", "через", "между", "около", "вокруг",
            "против", "без", "о", "обо", "за", "при", "с", "про",
            // particles
            "же", "ли", "бы", "б", "не", "ни",
            // demonstratives / relative
            "этот", "такой", "какой", "который",
            // "there is" etc.
            "есть", "быть", "было", "будет", "была",
            // "very" "also" "every" etc.
            "очень", "также", "весь", "всё", "всех", "всёй", "всему", "всём",
            "всякий", "каждый", "каждое", "каждый",
            // "the" equivalents
            "это", "тот", "та", "то", "те",
            // "what" "who" "where"
            "что", "кто", "где", "куда", "откуда", "где",
            // "when" "why" "how"
            "когда", "почему", "зачем", "как", "чем", "какой",
            // "if" "whether"
            "если", "ли", "чтобы", "чтоб",
            // the "или" stem-variant pair (stemmer returns "ил" for "или")
            "или", "ил"
    ));

    /** The static stop-core for EN (~150 function words). */
    private static final Set<String> EN_STOP_CORE = new HashSet<>(Arrays.asList(
            "a", "an", "the", "and", "or", "but", "nor", "yet",
            "in", "on", "at", "to", "for", "with", "about", "into",
            "through", "during", "before", "after", "above", "below",
            "between", "from", "of", "off", "up", "down", "out",
            "over", "under", "again", "further", "then", "once",
            "here", "there", "where", "when", "why", "how",
            "i", "me", "my", "myself", "we", "us", "our", "ours",
            "you", "your", "yours", "he", "him", "his", "she", "her", "hers",
            "it", "its", "they", "them", "their", "theirs", "this", "that",
            "these", "those", "am", "is", "are", "was", "were", "be", "been",
            "being", "have", "has", "had", "having", "do", "does", "did",
            "doing", "will", "would", "could", "should", "shall", "may",
            "might", "must", "can", "need", "dare", "ought",
            "not", "no", "n't", "so", "too", "very", "just", "only",
            "also", "even", "else", "still", "already", "always",
            "never", "often", "sometimes", "seldom", "rarely",
            "if", "unless", "whether", "whether", "though", "although",
            "because", "since", "while", "as", "than", "than", "that",
            "which", "who", "whom", "whose", "what", "which"
    ));

    /** The stemmer suffix patterns — declared BEFORE the STOP_CORE static block:
     *  the block pre-stems the stop-core, which calls the stemmers; a later
     *  declaration left the patterns null at that moment (the static-init-order
     *  NPE — the ExceptionInInitializerError on ANY first analyzer use; the
     *  round-trip revealer caught it). */
    private static final java.util.regex.Pattern RU_ENDINGS = java.util.regex.Pattern.compile(
            "(иями|ями|ами|иях|ях|ах|ов|ев|ей|ом|ем|им|ым|ою|ею|ую|юю|ая|яя|ое|ее|ие|ия|ий|ые|ого" +
                    "|его|ому|ему|их|ых|ть|ти|л|ла|ло|ли|ет|ут|ют|ит|ат|ят|ешь|ишь|ем|им|ете|ите|а|я|о|е|и|ы|у|ю|ь)$"
    );

    private static final java.util.regex.Pattern EN_ENDINGS = java.util.regex.Pattern.compile(
            "(ational|tional|enci|anci|izer|abli|alli|entli|eli|ousli|ization|ation|ator|" +
                    "alism|iveness|fulness|ousness|aliti|iviti|biliti|ing|ed|ly|es|s)$"
    );

    /** The combined stop-core set (RU + EN). The analyzer drops these terms.
     * The core is stored in STEMMED forms (the Snowball-shipped lists = the stem forms). */
    private static final Set<String> STOP_CORE;
    static {
        // Pre-stem the RU stop-core to catch stemmed variants (e.g. "или"→"ил")
        Set<String> preStemmed = new HashSet<>();
        for (String word : RU_STOP_CORE) {
            preStemmed.add(word);
            String s = preStemRussian(word); // also add the stem
            if (!s.equals(word)) preStemmed.add(s);
        }
        for (String word : EN_STOP_CORE) {
            preStemmed.add(word);
            String s = preStemEnglish(word);
            if (!s.equals(word)) preStemmed.add(s);
        }
        STOP_CORE = Collections.unmodifiableSet(preStemmed);
    }

    private static final int MAX_TERM_LENGTH = 64;

    /**
     * Analyzes the input text and returns the list of terms.
     *
     * <p>The pipeline: tokenize (unicode-letter/digit sequences) →
     * lowercase → Snowball stem (RU/EN auto-detected) → drop stopwords.
     * Numbers are preserved as terms.
     *
     * @param text the raw text to analyze (may be null → empty)
     * @return the sorted list of unique terms (lowercased, stemmed)
     */
    public List<String> analyze(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> terms = new LinkedHashSet<>();
        for (final String token : splitTokens(text)) {
            String term = tokenizeTerm(token);
            if (term != null) {
                terms.add(term);
            }
        }
        return new ArrayList<>(terms);
    }

    /** 47 FTS v2 tokenization (the live-run fix, 2026-12-17): the token boundary =
     *  ANY non-letter/digit RUN, not just the whitespace — the markdown paths, the
     *  refs and the versions used to glue into the garbage roots («фазу/фикс-блок»,
     *  «id=1613»); now they split honestly («фазу», «фикс», «блок», «id», «1613»).
     *  The numbers inside split too («2.3.0» → 2, 3, 0 — the searchable parts). */
    private static final java.util.regex.Pattern TOKEN_BOUNDARY =
            java.util.regex.Pattern.compile("[^\\p{L}\\p{N}]+");

    /** 47 FTS phase-2 (D-TYPO): the Damerau-Levenshtein distance (the insertions,
     *  the deletions, the substitutions + the transpositions). The typo tiers use
     *  it over the catalogue root keys.
     *
     * @param a the first string (typically the catalogue root)
     * @param b the second string (typically the query stem)
     * @return the edit distance (0 = identical) */
    public static int damerauLevenshtein(final String a, final String b) {
        final int la = a.length(), lb = b.length();
        final int[][] d = new int[la + 1][lb + 1];
        for (int i = 0; i <= la; i++) {
            d[i][0] = i;
        }
        for (int j = 0; j <= lb; j++) {
            d[0][j] = j;
        }
        for (int i = 1; i <= la; i++) {
            for (int j = 1; j <= lb; j++) {
                final int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(
                        d[i - 1][j] + 1,          // the deletion
                        d[i][j - 1] + 1),         // the insertion
                        d[i - 1][j - 1] + cost);  // the substitution
                if (i > 1 && j > 1
                        && a.charAt(i - 1) == b.charAt(j - 2)
                        && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1); // the transposition
                }
            }
        }
        return d[la][lb];
    }

    /** The typo tier per the stem length (D-TYPO): ≤4 = exact only (0), 5–7 = 1
     *  edit, ≥8 = 2 edits. The tier bounds the fuzzy candidate search: the short
     *  stems stay exact (the short-string edit collisions), the long stems get
     *  the wider net.
     *
     * @param stem the query stem whose length decides the tier
     * @return the allowed edit distance (0, 1 or 2) */
    public static int typoTier(final String stem) {
        if (stem.length() <= 4) {
            return 0;
        }
        return stem.length() <= 7 ? 1 : 2;
    }

    /** The token splitter — THE PUBLIC utility (the hit-v3 cards reuse it for the
     *  word counts and the sentence matching: the same boundaries everywhere).
     *
     * @param text the text to split on the non-letter/non-digit boundaries
     * @return the non-empty tokens in the order of appearance */
    public static List<String> splitTokens(final String text) {
        final List<String> tokens = new ArrayList<>();
        for (final String token : TOKEN_BOUNDARY.split(text)) {
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    /**
     * Tokenizes a single token into a term:
     * - strips non-alphanumeric chars from the ends (keeps the core)
     * - lowercases
     * - applies Snowball stemmer (auto-detected by first non-digit char)
     * - caps at MAX_TERM_LENGTH
     * - returns null if the result is a stop-word
     */
    private String tokenizeTerm(String token) {
        // Strip leading/trailing non-alphanumeric (keep the core alphanumeric)
        String core = stripNonAlpha(token);
        if (core.isEmpty()) {
            return null;
        }
        // Lowercase
        String lower = core.toLowerCase(Locale.ENGLISH);
        // Apply stemmer (auto-detect: if first char is Cyrillic → RU, else → EN)
        String stemmed = stem(lower);
        // Drop stopwords
        if (STOP_CORE.contains(stemmed)) {
            return null;
        }
        // Cap length
        if (stemmed.length() > MAX_TERM_LENGTH) {
            stemmed = stemmed.substring(0, MAX_TERM_LENGTH);
        }
        return stemmed;
    }

    /** Strip non-alphanumeric chars from the token edges, return the core. */
    private String stripNonAlpha(String token) {
        int start = 0, end = token.length();
        while (start < end && !Character.isLetterOrDigit(token.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetterOrDigit(token.charAt(end - 1))) {
            end--;
        }
        return token.substring(start, end);
    }

    /**
     * Applies Snowball stemming. Auto-detects language:
     * if the first non-digit char is in the Cyrillic range → Russian,
     * otherwise → English.
     * Numbers (all digits) pass through without stemming.
     */
    private String stem(String word) {
        if (word.isEmpty()) {
            return word;
        }
        // Check if it's all digits → pass through (numbers preserved)
        boolean allDigits = true;
        for (int i = 0; i < word.length(); i++) {
            if (!Character.isDigit(word.charAt(i))) {
                allDigits = false;
                break;
            }
        }
        if (allDigits) {
            return word;
        }
        // Detect language: first non-digit char
        char first = word.charAt(0);
        boolean isCyrillic = (first >= '\u0400' && first <= '\u04FF')
                || (first >= '\u0500' && first <= '\u052F');
        if (isCyrillic) {
            return stemRussian(word);
        }
        return stemEnglish(word);
    }

    /** Simple Russian suffix stripping. */
    private static String stemRussian(String word) {
        // 79 SNOWBALL: the published Snowball Russian algorithm, in-house. The
        // suffix-table regex above is retired (kept for the historical reference);
        // the tears (базой/файлам/день-семьи) = its structural property, see the
        // task 79. The words ≤ 2 chars and the non-Cyrillic pass through inside.
        if (word == null || word.isEmpty()) {
            return word;
        }
        return XdStorageSnowballRussianStemmer.stem(word);
    }

    private static String stemEnglish(String word) {
        // 79 SNOWBALL: the published Porter2 English algorithm, in-house. The
        // single-regex strip above = retired (the same structural blindness the
        // RU one had — see the task 79).
        if (word == null || word.isEmpty()) {
            return word;
        }
        return XdStorageSnowballEnglishStemmer.stem(word);
    }

    /** Pre-stem helper for the static initializer. */
    private static String preStemRussian(String word) {
        return stemRussian(word);
    }

    private static String preStemEnglish(String word) {
        return stemEnglish(word);
    }

    /** 47 FTS v2 «КОРЕНЬ → ОДНОКОРЕННЫЕ СЛОВА»: the PER-WORD analysis — the word
     *  forms grouped under their stems (the roots). The stop-words drop. The
     *  catalogue keys = the roots; the leaf vocabulary = the forms.
     *
     * @param text the text to analyze (the whole field value)
     * @return the stem → the set of the word forms seen under it, in the
     *         first-appearance order */
    public java.util.Map<String, java.util.Set<String>> analyzeByRoot(String text) {
        if (text == null || text.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        final java.util.Map<String, java.util.Set<String>> byRoot = new java.util.LinkedHashMap<>();
        for (final String token : splitTokens(text)) {
            final String core = stripNonAlpha(token);
            if (core.isEmpty()) {
                continue;
            }
            final String form = core.toLowerCase(java.util.Locale.ENGLISH);
            final String stem = tokenizeTerm(token);
            if (stem == null) {
                continue;   // the stop-word / the degenerate
            }
            byRoot.computeIfAbsent(stem, k -> new java.util.LinkedHashSet<>()).add(form);
        }
        return byRoot;
    }

    /**
     * Checks whether a term is in the stop-core.
     *
     * @param term the lowercase term to test
     * @return {@code true} when the term is a function word the index drops
     */
    public static boolean isStopWord(String term) {
        return STOP_CORE.contains(term);
    }

    /**
     * Returns the RU stop-core (read-only view). Used by the DF-cap tests.
     *
     * @return the unmodifiable Russian stop-word set
     */
    public static Set<String> getRuStopCore() {
        return Collections.unmodifiableSet(RU_STOP_CORE);
    }

    /**
     * Returns the EN stop-core (read-only view). Used by the DF-cap tests.
     *
     * @return the unmodifiable English stop-word set
     */
    public static Set<String> getEnStopCore() {
        return Collections.unmodifiableSet(EN_STOP_CORE);
    }

    /** The analyzer singleton (stateless — safe to share across threads). */
    private static final XdStorageFullTextAnalyzer INSTANCE = new XdStorageFullTextAnalyzer();

    /** The singleton accessor (the analyzer is stateless — safe to share).
     *
     * @return the shared instance
     */
    public static XdStorageFullTextAnalyzer getInstance() {
        return INSTANCE;
    }
}
