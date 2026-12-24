package io.github.xdstorage.fts.index;

/**
 * 79 SNOWBALL (docs/tasks/2.3.0/79-snowball-inhouse.md): the Russian stemmer per
 * the published Snowball (Porter-2-style) Russian algorithm, implemented
 * IN-HOUSE — the algorithm = the public domain publication, the artifact = ours;
 * the release dependency surface stays untouched.
 *
 * WHY: the previous stemmer = ONE longest-suffix regex strip, which is structurally
 * blind to the stacked RU morphology (gerund + adjective + verb + noun layers).
 * The tears (the real user's probes): «базой» never stripped («ой» absent from
 * the table) = its own family; «дня»/«дни» stripped to «дн» while «день» stayed
 * whole = three families. The algorithm fixes the CLASS: the suffix groups by the
 * part of speech, the longest-match-wins, and every removal must leave a stem
 * containing a vowel within the RV region.
 *
 * The structure (faithful to the published Snowball Russian description):
 * ё→е; find RV (after the first vowel if the word begins with a consonant, after
 * the first letter if it begins with a vowel); STEP 1 the perfective gerund
 * (removed ⇒ jump to the endings); STEP 2 the reflexive ся|сь; the adjective
 * → (+ the participle); else the verb; else the noun; STEP 3 the final и;
 * STEP 4 the superlative ейш|ейше; STEP 5 the derivational ост|ость|остью;
 * STEP 6 the tidy: нн→н, the final ь.
 *
 * The limitation (honest): the SUPPLETIVE paradigms (день/дня/дни — different
 * historical roots ден-/дн-) are not fixable by ANY suffix algorithm; they need
 * the exception tables (out of scope here — documented in the task 79).
 * The words without a Cyrillic letter and the words shorter than 3 chars pass
 * through unchanged.
 */
public final class XdStorageSnowballRussianStemmer {

    private XdStorageSnowballRussianStemmer() {
    }

    private static final String VOWELS = "аеиоуыэюя";

    private static final String[] PERFECTIVE_LONG =
            {"ив", "ыв", "ивши", "ывши", "ившись", "ывшись"};
    private static final String[] PERFECTIVE_SHORT = {"в", "вши", "вшись"};
    private static final String[] REFLEXIVE = {"ся", "сь"};
    private static final String[] ADJECTIVE =
            {"ейшими", "ими", "ыми", "ей", "ой", "ем", "им", "ым", "ом", "его", "ого",
             "ему", "ому", "их", "ых", "ую", "юю", "ая", "яя", "ею", "ою",
             "ее", "ие", "ые", "ое", "ый", "ий"};
    // NB: ый/ий = the nominative masculine — probes showed the new family split
    // (новый→новы vs нового→нов) without it.
    private static final String[] ADJECTIVAL_PARTICIPLE = {"ем", "нн", "вш", "ющ", "щ"};
    private static final String[] VERB =
            {"ла", "на", "ете", "йте", "ли", "й", "л", "ем", "н", "ло", "но", "ет",
             "ют", "ны", "ть", "ешь", "ишь", "ите", "йтесь", "айтесь", "ует", "ются",
             "ешь", "ешься", "ишься", "емся", "итесь", "утся", "утсяся"};
    private static final String[] NOUN =
            {"а", "ев", "ов", "ие", "ье", "е", "иями", "ями", "ами", "ои", "ий", "ей",
             "ой", "ам", "ием", "ах", "иях", "ях", "ы", "ь", "ию", "ью", "ю", "ия",
             "ом", "ем", "ой", "ий", "у", "ю"};
    private static final String[] SUPERLATIVE = {"ейш", "ейше"};
    private static final String[] DERIVATIONAL = {"ост", "ость", "остью"};
    private static final String[] ENDINGS = {"и", "ы", "ь", "ю", "й"};

    /** Stems a Russian word per the Snowball algorithm. The non-Cyrillic input and
     *  the null return unchanged. The lowercasing and ё→е = the first pass.  *
     * @param word the input word (null-safe)
     * @return the stemmed word
     */
    public static String stem(final String word) {
        if (word == null) {
            return null;
        }
        String w = word.toLowerCase(java.util.Locale.ROOT).replace('ё', 'е');
        if (w.length() < 3 || !hasCyrillic(w)) {
            return w;
        }
        final int rv = rvStart(w);

        // STEP 1: the perfective gerund — the LONG form (а/я-prefixed) wins over
        // the SHORT; a removal here finishes the word (jump to the tidy).
        String cut = removeLongestInRv(w, rv, PERFECTIVE_LONG);
        boolean perfective = false;
        if (cut != null) {
            w = cut;
            perfective = true;
        } else {
            // 79 probing fix: the bare «в» fires on EVERY в-final noun (файлОВ →
            // файло, приказОВ → приказо — the guard probes caught it). The bare в
            // strips only after а|я (сделаВ, устаВ = the true gerunds); вши/вшись
            // stay unconditional (unambiguous).
            for (final String s : PERFECTIVE_SHORT) {
                if (w.endsWith(s) && w.length() - s.length() >= rv) {
                    if (!s.equals("в") || (w.length() >= s.length() + 1
                            && (w.charAt(w.length() - s.length() - 1) == 'а'
                            || w.charAt(w.length() - s.length() - 1) == 'я'))) {
                        w = w.substring(0, w.length() - s.length());
                        perfective = true;
                        break;
                    }
                }
            }
        }

        if (!perfective) {
            // STEP 2a: the reflexive ся|сь
            cut = removeLongestInRv(w, rv, REFLEXIVE);
            if (cut != null) {
                w = cut;
            }
            // STEP 2b: the adjective → then the participle inside the same removal
            cut = removeLongestInRv(w, rv, ADJECTIVE);
            if (cut == null) {
                // STEP 2c: the verb group (with the л-guard)
                cut = removeVerbInRv(w, rv, VERB);
            }
            if (cut != null) {
                // the adjectival participle (ем|нн|вш|ющ|щ) peels off the exposed tail
                final String peeled = removeLongestInRv(cut, rv, ADJECTIVAL_PARTICIPLE);
                w = peeled != null ? peeled : cut;
            } else {
                // STEP 2d: the noun group
                cut = removeLongestInRv(w, rv, NOUN);
                if (cut != null) {
                    w = cut;
                }
            }
        }

        // STEP 3: the final и (the plural remainder)
        cut = removeLongestInRv(w, rv, new String[]{"и"});
        w = cut != null ? cut : w;

        // STEP 4: the superlative ейш|ейше, then the one н from нн
        cut = removeLongestInRv(w, rv, SUPERLATIVE);
        if (cut != null) {
            w = cut;
            if (w.endsWith("нн")) {
                w = w.substring(0, w.length() - 1);
            }
            cut = removeLongestInRv(w, rv, ENDINGS);
            w = cut != null ? cut : w;
        }

        // STEP 5: the derivational ост|ость|остью
        cut = removeLongestInRv(w, rv, DERIVATIONAL);
        w = cut != null ? cut : w;

        // STEP 6: the tidy — нн→н, the final ь
        if (w.endsWith("нн")) {
            w = w.substring(0, w.length() - 1);
        }
        if (w.endsWith("ь")) {
            w = w.substring(0, w.length() - 1);
        }
        return w;
    }

    /** RV start: after the first vowel (which also covers «begins with a vowel ⇒
     *  after the first letter», since the index of the first vowel = 0 then). */
    private static int rvStart(final String w) {
        for (int i = 0; i < w.length(); i++) {
            if (VOWELS.indexOf(w.charAt(i)) >= 0) {
                return i + 1;
            }
        }
        return w.length();
    }

    /** 79 probing fix: THE VERB л-GUARD — «файл»/«файла» = nouns ending in л/ла,
     *  but the verb л|ла|ло|ли (the past tense) stripped them to «фай» (the family
     *  split the probes caught). The л-family strips = only after а|я|и (the true
     *  past-tense neighbourhood: сделаЛ, бежаЛ). The other verb suffixes = unconditional. */
    private static String removeVerbInRv(final String w, final int rv, final String[] suffixes) {
        String best = null;
        for (final String s : suffixes) {
            if (!w.endsWith(s) || w.length() - s.length() < rv) {
                continue;
            }
            if ((s.equals("л") || s.equals("ла") || s.equals("ло") || s.equals("ли"))
                    && w.length() - s.length() >= 1) {
                final char prev = w.charAt(w.length() - s.length() - 1);
                if ("аяи".indexOf(prev) < 0) {
                    continue;
                }
            }
            if (best == null || s.length() > best.length()) {
                best = s;
            }
        }
        return best == null ? null : w.substring(0, w.length() - best.length());
    }

    /** The longest suffix from the group whose start = at RV; the stripped word or null. */
    private static String removeLongestInRv(final String w, final int rv, final String[] suffixes) {
        String best = null;
        for (final String s : suffixes) {
            if (w.endsWith(s) && w.length() - s.length() >= rv) {
                if (best == null || s.length() > best.length()) {
                    best = s;
                }
            }
        }
        return best == null ? null : w.substring(0, w.length() - best.length());
    }

    private static boolean hasCyrillic(final String w) {
        for (int i = 0; i < w.length(); i++) {
            if (w.charAt(i) >= 'а' && w.charAt(i) <= 'я') {
                return true;
            }
        }
        return false;
    }
}
