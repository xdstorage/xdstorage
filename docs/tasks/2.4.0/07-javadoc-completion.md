---
title: "[2.4.0][DOCS] Javadoc completion — clear ~100 missing-doc warnings, restore the strict release gate"
labels: [2.4.0-train, docs, quality]
status: open (2026-12-22) — the 2.3.0 release unblocker documented honestly
---

## The debt

The release profile gates the javadoc jar on `doclint missing+syntax,
failOnWarnings=true`. The December waves (76/79/82/84/86 + the search-query
era) grew ~100 missing-doc warnings (the analyzer's Damerau/tier methods,
the blob family's early stubs, the find overloads' params, IndexVerifyReport's
record components, the search-query operators, XdStorageConfig) — the strict
gate blocked the 2.3.0 tag (the run of 2026-12-22).

The blob family, the interfaces' find/findNearest, the analyzer's top
methods and the search manager were documented PROPERLY in the 2.3.0 round;
the remainder = the mechanical completion.

## The acceptance

- [ ] `mvn -Prelease javadoc:jar` = zero warnings;
- [ ] the pom returns to `failOnWarnings=true`;
- [ ] the docs written to the house standard (the semantics, not the
      «the X value» stubs).
