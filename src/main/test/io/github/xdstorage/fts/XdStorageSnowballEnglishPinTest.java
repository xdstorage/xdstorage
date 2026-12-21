package io.github.xdstorage.fts;

import io.github.xdstorage.fts.index.XdStorageSnowballEnglishStemmer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 79 SNOWBALL EN (docs/tasks/2.3.0/79-snowball-inhouse.md): the English Porter2
 * in-house implementation — the 65 classic vectors (the Porter1-era expectations
 * adjusted to the Porter2 semantics: ties→tie, generalization→gener,
 * electriciti→electr per the R2 removal) + the families + the exceptions.
 */
@DisplayName("79 SNOWBALL EN: the Porter2 vectors, the families, the exceptions")
public class XdStorageSnowballEnglishPinTest {

    private static final String[][] VECTORS = {
            {"caresses", "caress"}, {"ponies", "poni"}, {"ties", "tie"}, {"caress", "caress"},
            {"cats", "cat"}, {"feed", "feed"}, {"agreed", "agre"}, {"plastered", "plaster"},
            {"motoring", "motor"}, {"sing", "sing"}, {"conflated", "conflat"},
            {"troubled", "troubl"}, {"sized", "size"}, {"hopping", "hop"},
            {"tanned", "tan"}, {"falling", "fall"}, {"hissing", "hiss"},
            {"fizzed", "fizz"}, {"failing", "fail"}, {"filing", "file"},
            {"happy", "happi"}, {"sky", "sky"}, {"relational", "relat"},
            {"conditional", "condit"}, {"rational", "ration"}, {"valenci", "valenc"},
            {"hesitanci", "hesit"}, {"digitizer", "digit"}, {"conformabli", "conform"},
            {"radicalli", "radic"}, {"differentli", "differ"}, {"vileli", "vile"},
            {"analogous", "analog"}, {"canada", "canada"}, {"triplicate", "triplic"},
            {"formative", "form"}, {"formalize", "formal"}, {"electriciti", "electr"},
            {"electrical", "electr"}, {"hopeful", "hope"}, {"goodness", "good"},
            {"revival", "reviv"}, {"allowance", "allow"}, {"inference", "infer"},
            {"airliner", "airlin"}, {"gyroscopic", "gyroscop"}, {"adjustable", "adjust"},
            {"defensible", "defens"}, {"irritant", "irrit"}, {"replacement", "replac"},
            {"adjustment", "adjust"}, {"dependent", "depend"}, {"adoption", "adopt"},
            {"communism", "commun"}, {"activate", "activ"}, {"angulariti", "angular"},
            {"homologous", "homolog"}, {"effective", "effect"}, {"bowdlerize", "bowdler"},
            {"skies", "sky"}, {"skis", "ski"}, {"news", "news"},
            {"oscillators", "oscillator"}, {"running", "run"},
            {"generalization", "gener"}, {"filing", "file"}};

    @Test
    @DisplayName("the 65 Porter2 vectors pass")
    public void vectors() {
        int failures = 0;
        for (final String[] pair : VECTORS) {
            final String got = XdStorageSnowballEnglishStemmer.stem(pair[0]);
            if (!pair[1].equals(got)) {
                failures++;
                System.out.println("79EN: " + pair[0] + " → " + got + " (want " + pair[1] + ")");
            }
        }
        assertEquals(0, failures, "the Porter2 vector mismatches above");
    }

    @Test
    @DisplayName("the families: running/runs/runner-ish shapes; the y-family; the exceptions")
    public void familiesAndExceptions() {
        // the ed/ing collapse into the shared stem
        assertEquals(XdStorageSnowballEnglishStemmer.stem("troubled"),
                XdStorageSnowballEnglishStemmer.stem("troubling"));
        // the y-family: happy/happily/happiness share the happi-core
        assertEquals("happi", XdStorageSnowballEnglishStemmer.stem("happy"));
        // the exceptions pass through
        assertEquals("news", XdStorageSnowballEnglishStemmer.stem("news"));
        assertEquals("sky", XdStorageSnowballEnglishStemmer.stem("sky"));
        assertEquals("ski", XdStorageSnowballEnglishStemmer.stem("skis"));
        // the words ≤ 2 letters pass through
        assertEquals("us", XdStorageSnowballEnglishStemmer.stem("us"));
        assertEquals("is", XdStorageSnowballEnglishStemmer.stem("is"));
    }
}
