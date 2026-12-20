package io.github.xdstorage.fts.index;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageMachineObject;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 47 FTS v2.1 «КОРЕНЬ → ОДНОКОРЕННЫЕ СЛОВА» (the maintainer's directive,
 *  2026-12-17: «Нужно пословесно это делать: корень - однокоренные слова.
 *  каталог строится по корням слов»). THE CATALOGUE = ONE DOCUMENT: the plain
 *  (non-AutoSave, non-lazy) root map — the leaves serialize INSIDE the
 *  catalogue file. WHY: the v2 lazy/AutoSave map = the live-run minefield (the
 *  first-find-after-open = the silent empty, the lazy access outside the
 *  owning transaction = the loud refusal) and the cascade/FK enforcement per
 *  node update = the measured non-linearity. The plain field = none of that:
 *  one file, one update per write, no lazy surprises. The per-character trie
 *  (v1) and the per-node AutoSave shape (v2) = the measured history.
 *  The pre-v2 bases carry the old char-trie resources — their field shape
 *  ({@code catalogue}) does not match {@code roots}, so the old index is
 *  ignored and rebuilt from the writes (the clean seam). */
@XdStorageMachineObject
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
public class XdStorageStringTermsCatalogue {

    /** 47 FTS: the deterministic root id — the load-at-open key (the rebuild-at-open:
     *  the persisted index reloads as the graph instead of the empty restart). */
    public static final String FTS_CATALOGUE_ID = "fts-fulltext-catalogue";

    @XdStorageObjectId
    private String id;

    /** THE ROOT CATALOGUE: the stem (the analyzer's root form) → the leaf (the
     *  same-root words + the document postings). THE PLAIN FIELD — the leaves
     *  live inside this catalogue document; no lazy, no cascade, no FK. */
    private Map<String, XdStorageStringTermsLeaf> roots = new ConcurrentHashMap<>();

    /** 67 FOLLOW-UP: THE TYPO ACCELERATOR — the BK-tree over the root keys. The
     *  build = lazy at the first typo query (the roots snapshot); the runtime
     *  putIfAbsent inserts incrementally; the wholesale replacement (the load-at-
     *  open, the rebuild) resets via setRoots. The dead keys (the fold evictions)
     *  linger harmlessly: the caller verifies each candidate against the live map. */
    private final XdStorageFullTextBkTree typoTree = new XdStorageFullTextBkTree();
    private volatile boolean typoTreeBuilt;

    public XdStorageStringTermsCatalogue() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Map<String, XdStorageStringTermsLeaf> getRoots() {
        return roots;
    }

    public void setRoots(Map<String, XdStorageStringTermsLeaf> roots) {
        this.roots = roots;
        typoTree.reset();   // the wholesale replacement → the next typo query rebuilds
    }

    /** The root leaf access (get-or-create; the caller persists the catalogue
     *  once per the write batch). */
    public XdStorageStringTermsLeaf getOrCreateRoot(String stem) {
        if (roots.putIfAbsent(stem, new XdStorageStringTermsLeaf(stem)) == null && typoTreeBuilt) {
            typoTree.insert(stem);   // the incremental insert keeps the tree exact
        }
        return roots.get(stem);
    }

    /** The read-only root lookup. */
    public XdStorageStringTermsLeaf getRoot(String stem) {
        return roots.get(stem);
    }

    /** 67 FOLLOW-UP: the BK-tree radius query — the pruned candidates within the
     *  tier (replacing the O(roots) brute-force scan at the manager). The lazy
     *  build at the first call; the caller verifies each candidate against the
     *  live map (the dead keys cost the probe only). */
    public List<String> typoCandidates(final String stem, final int tier) {
        synchronized (typoTree) {
            if (!typoTreeBuilt) {
                typoTree.build(roots.keySet());
                typoTreeBuilt = true;
            }
        }
        return typoTree.radiusCandidates(stem, tier);
    }
}
