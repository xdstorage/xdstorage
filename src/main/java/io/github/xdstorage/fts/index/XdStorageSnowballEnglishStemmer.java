package io.github.xdstorage.fts.index;

/**
 * 79 SNOWBALL EN: the English stemmer per the published Snowball (Porter2)
 * English algorithm, implemented IN-HOUSE (no dependency; the algorithm = the
 * public domain publication). The analyzer's EN path = swapped to this (the
 * previous = the single-regex suffix strip — the same structural blindness as
 * the RU one had).
 *
 * The structure (faithful to the published Porter2 description):
 * the y-vowel rule (y = a vowel when preceded by a non-vowel and not the first
 * letter); the R1/R2 regions; Step 0 the plural/apostrophe shapes; Step 1a
 * sses/ied/ies/s; Step 1b ed/edly/ing/ingly (+ at→ate/bl→ble/iz→ize, the double
 * consonant collapse, the short-word e); 1c y→i; Step 2 the 21 suffix pairs;
 * Step 3 icate/ative/alize/ical/ful/ness; Step 4 the R2 removals; Step 5 the
 * e/l removals.
 *
 * The known Porter2 exceptions carried: skis→ski, skies→sky, sky→sky, news→news,
 * howe→howe; the words ≤ 2 letters pass through.
 */
public final class XdStorageSnowballEnglishStemmer {

    private XdStorageSnowballEnglishStemmer() {
    }

    private static final String VOWELS = "aeiou";

    private static boolean isVowel(final String w, final int i) {
        final char c = w.charAt(i);
        if (VOWELS.indexOf(c) >= 0) {
            return true;
        }
        if (c == 'y' && i > 0) {
            return VOWELS.indexOf(w.charAt(i - 1)) < 0;   // the y after a non-vowel = the vowel
        }
        return false;
    }

    private static boolean containsVowel(final String w, final int from) {
        for (int i = from; i < w.length(); i++) {
            if (isVowel(w, i)) {
                return true;
            }
        }
        return false;
    }

    private static boolean endsDoubleConsonant(final String w) {
        return w.length() >= 2 && w.charAt(w.length() - 1) == w.charAt(w.length() - 2)
                && "bdfgmnprt".indexOf(w.charAt(w.length() - 1)) >= 0;
    }

    private static boolean endsShortSyllable(final String w) {
        final int len = w.length();
        return len >= 3 && !isVowel(w, len - 3) && isVowel(w, len - 2)
                && !isVowel(w, len - 1) && "wxy".indexOf(w.charAt(len - 1)) < 0;
    }

    private static boolean isShortWord(final String w, final int r1) {
        return r1 >= w.length() && endsShortSyllable(w);
    }

    /** R1 = the region after the first non-vowel following a vowel, or the word end. */
    private static int r1(final String w) {
        for (int i = 1; i < w.length(); i++) {
            if (isVowel(w, i - 1) && !isVowel(w, i)) {
                return i + 1;
            }
        }
        return w.length();
    }

    /** R2 = the same within R1. */
    private static int r2(final String w, final int r1) {
        for (int i = r1 + 1; i < w.length(); i++) {
            if (isVowel(w, i - 1) && !isVowel(w, i)) {
                return i + 1;
            }
        }
        return w.length();
    }

    /** Stems an English word per the Porter2 algorithm. The null passes through;
     *  the words ≤ 2 letters and the non-letters-heavy shorts pass unchanged.  *
     * @param word the input word (null-safe)
     * @return the stemmed word
     */
    public static String stem(final String word) {
        if (word == null) {
            return null;
        }
        String w = word.toLowerCase(java.util.Locale.ROOT);
        if (w.length() <= 2) {
            return w;
        }
        // the Porter2 exception list (the words the algorithm would damage)
        if (w.equals("skis")) return "ski";
        if (w.equals("skies")) return "sky";
        if (w.equals("sky")) return "sky";
        if (w.equals("news")) return "news";
        if (w.equals("howe")) return "howe";

        w = w.replace('’', '\'');
        // Step 0: the trailing apostrophe, the initial apostrophe + y
        while (w.endsWith("'")) {
            w = w.substring(0, w.length() - 1);
        }
        if (w.startsWith("'")) {
            w = "'" + w.substring(1);
        }

        final int r1 = r1(w);
        final int r2 = r2(w, r1);

        // ── Step 1a ──
        if (w.endsWith("sses")) {
            w = w.substring(0, w.length() - 2);   // sses → ss
        } else if (w.endsWith("ied") || w.endsWith("ies")) {
            if (w.length() > 4) {
                w = w.substring(0, w.length() - 2);   // ied/ies → i
            } else {
                w = w.substring(0, w.length() - 1);   // the short: ie
            }
        } else if (w.endsWith("s") && !w.endsWith("us") && !w.endsWith("ss")
                && containsVowel(w, 0) && containsVowel(w, w.length() - 3)) {
            w = w.substring(0, w.length() - 1);
        }

        // ── Step 1b ──
        if (w.endsWith("eedly")) {
            if (r1 <= w.length() - 5) {
                w = w.substring(0, w.length() - 3);   // eedly → ee
            }
        } else if (w.endsWith("eed")) {
            if (r1 <= w.length() - 3) {
                w = w.substring(0, w.length() - 1);   // eed → ee
            }
        } else {
            boolean stripped = false;
            for (final String suf : new String[]{"ingly", "edly", "ing", "ed"}) {
                if (w.endsWith(suf)) {
                    final String stem = w.substring(0, w.length() - suf.length());
                    if (containsVowel(stem, 0)) {
                        w = stem;
                        stripped = true;
                    }
                    break;
                }
            }
            if (stripped) {
                if (w.endsWith("at") || w.endsWith("bl") || w.endsWith("iz")) {
                    w = w + "e";
                } else if (endsDoubleConsonant(w)
                        && !w.endsWith("l") && !w.endsWith("s") && !w.endsWith("z")) {
                    w = w.substring(0, w.length() - 1);
                } else if (isShortWord(w, r1)) {
                    w = w + "e";
                }
            }
        }

        // ── Step 1c: y → i — preceded by a NON-VOWEL which is not the first letter
        // (the probe caught: happy stayed happy because the y itself counted as a
        // vowel by the definition and blocked its own swap)
        for (int i = 2; i < w.length(); i++) {
            if (w.charAt(i) == 'y' && !isVowel(w, i - 1)) {
                w = w.substring(0, i) + 'i' + w.substring(i + 1);
            }
        }

        // ── Step 2 (in R1) ──
        final String[][] STEP2 = {
                {"ational", "ate"}, {"tional", "tion"}, {"enci", "ence"}, {"anci", "ance"},
                {"abli", "able"}, {"entli", "ent"}, {"izer", "ize"}, {"ization", "ize"},
                {"ational", "ate"}, {"fulness", "ful"}, {"ousness", "ous"},
                {"iveness", "ive"}, {"alism", "al"}, {"aliti", "al"}, {"iviti", "ive"},
                {"biliti", "ble"}, {"ogi", "og"}, {"fulli", "ful"}, {"lessli", "less"},
                {"alli", "al"}};
        for (final String[] pair : STEP2) {
            if (w.endsWith(pair[0]) && w.length() - pair[0].length() >= r1) {
                w = w.substring(0, w.length() - pair[0].length()) + pair[1];
                break;
            }
        }
        if (w.endsWith("li") && w.length() - 2 >= r1) {
            final char pre = w.length() >= 3 ? w.charAt(w.length() - 3) : 0;
            if ("cdeghkmnrt".indexOf(pre) >= 0) {
                w = w.substring(0, w.length() - 2);
            }
        }

        // ── Step 3 ──
        final String[][] STEP3 = {
                {"ational", "ate"}, {"tional", "tion"}, {"alize", "al"}, {"icate", "ic"},
                {"iciti", "ic"}, {"ical", "ic"}, {"ative", ""}, {"ful", ""}, {"ness", ""}};
        for (final String[] pair : STEP3) {
            if (w.endsWith(pair[0]) && w.length() - pair[0].length() >= r1) {
                w = w.substring(0, w.length() - pair[0].length()) + pair[1];
                break;
            }
        }

        // ── Step 4 (in R2) ──
        final String[] STEP4 = {"al", "ance", "ence", "er", "ic", "able", "ible", "ant",
                "ement", "ment", "ent", "ism", "ate", "iti", "ous", "ive", "ize"};
        for (final String suf : STEP4) {
            if (w.endsWith(suf) && w.length() - suf.length() >= r2) {
                w = w.substring(0, w.length() - suf.length());
                break;
            }
        }
        if (w.endsWith("ion") && w.length() - 3 >= r2
                && "st".indexOf(w.charAt(w.length() - 4)) >= 0) {
            w = w.substring(0, w.length() - 3);
        }

        // ── Step 5 ──
        if (w.endsWith("e")) {
            final boolean inR2 = w.length() - 1 >= r2;
            final boolean inR1Short = w.length() - 1 >= r1 && !isShortWord(w.substring(0, w.length() - 1), r1);
            if (inR2 || inR1Short) {
                w = w.substring(0, w.length() - 1);
            }
        }
        if (w.endsWith("l") && w.length() - 1 >= r2
                && w.length() >= 2 && w.charAt(w.length() - 2) == 'l') {
            w = w.substring(0, w.length() - 1);
        }
        return w;
    }
}
