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

package io.github.xdstorage.utils;

import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.XdStorageVerifyReport.FileReport;
import io.github.xdstorage.XdStorageVerifyReport.State;
import io.github.xdstorage.XdStorageVerifyReport.Verdict;
import io.github.xdstorage.serialization.yaml.XdStorageYamlCommitJournal;
import io.github.xdstorage.serialization.yaml.XdStorageYamlTokenizer;
import io.github.xdstorage.serialization.yaml.YamlLineToken;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * VERIFY (docs/tasks/2.1.0/26): the read-only integrity walk behind
 * {@code XdStorageProvider.verify(folder)} — the mechanized after-a-power-loss recipe.
 *
 * <p>Everything is STRUCTURAL: files are tokenized (never materialized into objects), so no
 * entity classes are needed and nothing is written. Per content file: the S-1 EOF sentinel
 * state and the entry count (level-1 list items — objects, index records, references, or
 * journal records, whatever the file carries). On top of the per-file rows: the format
 * marker, orphaned journals (no base), stale {@code .tmp} litter, the per-class data-vs-id-index
 * count consistency (enforced only on clean folders — with journals present the counts
 * reconcile at replay), and the folder-lock probe (a live storage makes the results
 * unreliable; reported, never refused).
 *
 * <p>Boundaries, loudly drawn: verify never repairs; it does not open a storage and never
 * takes the folder lock; B+tree key-set reconciliation stays FP-5's scope (this walk checks
 * the tree files' sentinels and reports their entry counts).
 */
public final class XdStorageFolderVerifier {

    private static final Logger log = LoggerFactory.getLogger(XdStorageFolderVerifier.class);

    /** Engine-infra directories under data/ (B+tree heads and nodes) — no per-class consistency anchor. */
    private static final String BTREE_DIR = "XdStorageBTree";
    private static final String BTREE_NODE_DIR = "XdStorageBTreeNode";

    private static final String DATA_DIR = "data";
    private static final String INDEX_DIR = "indexes";
    private static final String STRUCTURE_DIR = "structure";
    private static final java.util.regex.Pattern BLOB_HEX = java.util.regex.Pattern.compile("[0-9a-f]{64}");

    /**
     * PORTREL (docs/tasks/2.2.0/52): a quoted scalar carrying a FOLDER-PREFIXED recorded
     * spelling — the legacy shape (an absolute path, a CWD-anchored {@code ./db} spelling,
     * a backupTo-rewritten prefix). The storage-relative form has no prefix, so the prefix
     * between the opening quote and the root dir names a legacy value. YAML files only
     * (the verifier's scope); the doubled-apostrophe prefix case is not matched — folder
     * spellings do not carry apostrophes.
     */
    private static final java.util.regex.Pattern LEGACY_RECORDED_PREFIX =
            java.util.regex.Pattern.compile("'[^'\"\n]+/(data|indexes|structure)/[A-Za-z0-9_$]+/");

    private XdStorageFolderVerifier() {
    }

    /**
     * Runs the read-only structural integrity walk over a storage folder: checks the format
     * marker, tokenizes every content file for its EOF-sentinel state and level-1 entry count
     * (never materializing objects), flags journals without a base, stale {@code .tmp} litter
     * and unexpected files, and compares per-class data counts against their id-index file
     * (only on journal-free folders). A live folder lock is reported but not refused.
     *
     * @param folder the storage folder to inspect read-only (never modified, never locked)
     * @return the structured report: per-file rows, findings, format version and the overall
     *         verdict ({@code OK} / {@code WARNINGS} / {@code CORRUPT})
     */
    public static XdStorageVerifyReport verify(final File folder) {
        log.debug("[VERIFY] START folder=" + folder);
        final List<FileReport> files = new ArrayList<>();
        final List<String> findings = new ArrayList<>();
        final String folderPath = folder.toString();

        // ---- the folder itself -------------------------------------------------------
        if (!folder.isDirectory()) {
            findings.add("NO SUCH FOLDER: " + folderPath + " does not exist or is not a directory");
            return new XdStorageVerifyReport(folderPath, Verdict.CORRUPT, null, false, files, findings);
        }

        // ---- the format marker -------------------------------------------------------
        String formatVersion = null;
        boolean corrupt = false;
        boolean warnings = false;
        Properties metaRead = null;
        try {
            metaRead = XdStorageFormatMeta.read(folder);
        } catch (final RuntimeException e) {
            findings.add("UNREADABLE MARKER: " + XdStorageFormatMeta.META_FILE_NAME + " cannot be read (" + e
                    .getMessage() + ")");
            corrupt = true;
        }
        final Properties meta = metaRead;
        if (meta == null) {
            if (!corrupt) {
                findings.add("NO FORMAT MARKER: " + XdStorageFormatMeta.META_FILE_NAME + " absent — "
                        + "a legacy 1.x folder or not a storage folder");
                warnings = true;
            }
        } else {
            formatVersion = meta.getProperty("formatVersion");
            try {
                final int version = Integer.parseInt(formatVersion.trim());
                if (version > XdStorageFormatMeta.FORMAT_VERSION) {
                    findings.add("NEWER FORMAT: formatVersion=" + version + ", this library writes up to v"
                            + XdStorageFormatMeta.FORMAT_VERSION + " — upgrade xdstorage before opening");
                    corrupt = true;
                }
            } catch (final RuntimeException e) {
                findings.add("UNREADABLE MARKER: formatVersion='" + formatVersion + "' is not a number");
                corrupt = true;
            }
        }
        files.add(new FileReport(XdStorageFormatMeta.META_FILE_NAME, "marker",
                meta == null ? State.MISSING_SENTINEL : State.OK, 0,
                new File(folder, XdStorageFormatMeta.META_FILE_NAME).length(), false,
                meta == null ? Collections.singletonList("marker absent") : null));

        // ---- the folder lock: report a live storage, never refuse --------------------
        final LockHolder holder = probeFolderLock(new File(folder, XdStorageFolderLock.LOCK_FILE_NAME));
        final boolean inUse = holder != LockHolder.NONE;
        if (holder == LockHolder.THIS_JVM) {
            // TMEFIX 82 E5 (docs/tasks/2.3.0/06): the same-JVM holder gets its OWN truth.
            // The bland shared text made the application read its OWN live storage as
            // "the folder has warnings" (the filed shape: verify while open → WARNINGS,
            // records 0 / estimatedRecords 1 — a mid-write snapshot). The answer now
            // names the holder: this JVM's own live storage, the snapshot caveat, and
            // the way to the final answer. The severity model is unchanged: the results
            // ARE unreliable, so the verdict stays in the WARNINGS family.
            findings.add("IN USE (this JVM — expected while the sidecar is live): "
                    + "a live storage of THIS process holds the folder — "
                    + "the results are a mid-write snapshot, not the committed state; "
                    + "shut the storage down and verify again for the final answer");
            warnings = true;
        } else if (holder == LockHolder.OTHER_PROCESS) {
            findings.add("IN USE: a live storage of ANOTHER process holds the folder lock — the results are unreliable "
                    + "(files were read while being written)");
            warnings = true;
        }

        // ---- the walk ----------------------------------------------------------------
        final List<Path> contentFiles = new ArrayList<>();
        final List<Path> blobFiles = new ArrayList<>(); // 82 BLOB: the content-addressed layer
        try (final Stream<Path> walk = Files.walk(folder.toPath())) {
            for (final Path path : walk.filter(Files::isRegularFile).collect(Collectors.toList())) {
                final String name = path.getFileName().toString();
                if (name.equals(XdStorageFormatMeta.META_FILE_NAME) || name.equals(XdStorageFolderLock.LOCK_FILE_NAME))
                        {
                    continue;
                }
                if (name.equals(io.github.xdstorage.model.XdStorageModelDescriptor.MODEL_FILE_NAME)) {
                    continue; // DATACLI 83: the folder's own model descriptor — a system file, not data
                }
                if (name.equals(io.github.xdstorage.transaction.XdStorageTxJournalV2.JOURNAL_NAME)) {
                    continue; // TXJOURNAL 19: the transaction coordinator journal (v2) — engine-owned
                }
                if (name.endsWith(".tmp")) {
                    findings.add("STALE TMP: " + relative(folder, path) + " (S-5 sweeps it at the next open)");
                    warnings = true;
                    continue;
                }
                if (relative(folder, path).replace('\\', '/').startsWith("blobs/")) {
                    blobFiles.add(path); // 82 BLOB: audited by the blob layer, not the file loop
                    continue;
                }
                contentFiles.add(path);
            }
        } catch (final IOException e) {
            findings.add("WALK FAILED: the folder tree cannot be walked (" + e.getMessage() + ")");
            corrupt = true;
        }
        Collections.sort(contentFiles);

        final boolean legacyFolder = meta == null
                || (formatVersion != null && formatVersion.trim().startsWith("1"));
        boolean sawContentFile = false;
        final java.util.Set<String> tabIndentWarned = new java.util.HashSet<>();

        for (final Path path : contentFiles) {
            final String relative = relative(folder, path);
            final String name = path.getFileName().toString();
            sawContentFile = true;

            if (!name.endsWith(".yaml")) {
                findings.add("UNEXPECTED FILE: " + relative + " is not engine-owned content");
                warnings = true;
                continue;
            }

            final boolean journal = name.endsWith(XdStorageYamlCommitJournal.JOURNAL_SUFFIX)
                    || name.endsWith(XdStorageYamlCommitJournal.LEGACY_JOURNAL_SUFFIX);
            final boolean legacyNaming = name.endsWith(XdStorageYamlCommitJournal.LEGACY_JOURNAL_SUFFIX);

            // COMMITMARK (docs/tasks/2.2.0/50): the cross-resource commit journal lives at
            // the folder root — its own kind, its own parse (the commit blocks), and a
            // torn tail reported as the designed lost-marker semantics (the transaction it
            // named never reached its point of no return; recovery skips it whole)
            if (relative.equals(io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal.COMMIT_JOURNAL_FILE)) {
                final List<String> commitNotes = new ArrayList<>();
                final java.util.List<io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal.CommitEntry>
                        entries;
                try {
                    entries = io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal.readEntries(path);
                    // AGELIFE-57 FINDING #2 (docs/tasks/2.2.0/57): the CONTENTLESS journal is
                    // the DESIGNED retained-nothing state — the createEmpty marker form, and
                    // the form the open-time compaction leaves after a clean shutdown folded
                    // every resource journal (nothing retains a serial). The recovery reads
                    // it as no markers, and nothing is prepared — healthy. A journal with
                    // ANY content whose last block lacks the EOF sentinel stays torn (the
                    // interrupted-marker semantics stand).
                    final String lastLine = lastNonBlankLine(path);
                    State commitState = State.OK;
                    if (lastLine == null) {
                        commitNotes.add("the retained-nothing form: the journal is empty (nothing"
                                + " committed, or the open-time compaction dropped every marker after"
                                + " a clean shutdown) — the recovery reads it as no markers");
                    } else if (!lastLine.equals(XdStorageYamlTokenizer.EOF_SENTINEL_LINE)) {
                        commitState = State.TORN_TAIL;
                        commitNotes.add("torn tail: the last commit block has no EOF sentinel — the marker "
                                + "append was interrupted; that transaction never reached its point of no "
                                + "return and its prepared batches are skipped at recovery");
                        findings.add("COMMIT JOURNAL TORN: " + relative + " ends in an unterminated commit "
                                + "block — the interrupted marker is discarded at recovery");
                        warnings = true;
                    }
                    files.add(new FileReport(relative, "commit-journal", commitState, entries.size(),
                            Files.size(path), false, commitNotes));
                } catch (final IOException commitReadFailure) {
                    findings.add("COMMIT JOURNAL UNREADABLE: " + relative + " (" + commitReadFailure.getMessage()
                            + ") — recovery cannot name its transactions; restore the folder from a backup");
                    corrupt = true;
                    long unreadableSize = 0L;
                    try {
                        unreadableSize = Files.size(path);
                    } catch (final IOException sizeFailure) {
                        // the size is reporting detail — the UNREADABLE finding stands
                    }
                    files.add(new FileReport(relative, "commit-journal", State.PARSE_FAILED, 0,
                            unreadableSize, false, commitNotes));
                }
                continue;
            }

            final Parsed parsed = parseStructurally(path, journal);
            final State state = parsed.state;
            final String kind = kindOf(relative, name, journal);

            final List<String> notes = new ArrayList<>();
            if (legacyNaming) {
                notes.add("2.0.0-era journal naming — migrates automatically at the file's replay");
            }
            if (state == State.MISSING_SENTINEL && !journal && legacyFolder) {
                notes.add("legacy v1 file without an EOF sentinel (opens with acceptMissingEofSentinel)");
            }

            // PORTREL: the recorded-spelling scan — the id-index file, everything under
            // indexes/ and the id-index journal are where the recorded resource ids live.
            // An unmigrated legacy spelling WARNs (it resolves via the tail cut at open and
            // migrates on the record's next write); a prefix that exists on disk OUTSIDE
            // this folder is named as the copy-redirect shape.
            final boolean recordedValueCarrier = relative.startsWith(INDEX_DIR + "/")
                    || relative.endsWith("/index.yaml") || relative.equals("index.yaml")
                    || name.equals("index" + XdStorageYamlCommitJournal.JOURNAL_SUFFIX);
            if (recordedValueCarrier) {
                try {
                    final java.util.regex.Matcher matcher = LEGACY_RECORDED_PREFIX
                            .matcher(new String(Files.readAllBytes(path), java.nio.charset.StandardCharsets.UTF_8));
                    int legacyCount = 0;
                    String redirectPrefix = null;
                    while (matcher.find()) {
                        legacyCount++;
                        if (redirectPrefix == null) {
                            final String matched = matcher.group();
                            final String prefix = matched.substring(1, matched.lastIndexOf("/" + matcher.group(1)
                                    + "/"));
                            if (Files.exists(java.nio.file.Paths.get(prefix))
                                    && !folderPath.startsWith(prefix)) {
                                redirectPrefix = prefix;
                            }
                        }
                    }
                    if (legacyCount > 0) {
                        findings.add("RECORDED PREFIX (legacy spelling): " + relative + " carries " + legacyCount
                                + " unmigrated recorded path(s) — they resolve via the tail cut at open and"
                                + " migrate to the storage-relative form on the record's next write");
                        warnings = true;
                        notes.add(legacyCount + " legacy recorded spelling(s) (PORTREL read-compat)");
                        if (redirectPrefix != null) {
                            findings.add("REDIRECT SHAPE: " + relative + "'s recorded prefix '" + redirectPrefix
                                    + "' exists on disk OUTSIDE this folder — the pre-PORTREL copy-redirect"
                                    + " shape; the values still resolve here (the tail cut), but migrate them"
                                    + " (a record write or a backupTo copy) to drop the foreign prefix");
                            notes.add("the recorded prefix names another folder (the redirect shape)");
                        }
                    }
                } catch (final IOException scanFailure) {
                    // the spelling scan is advisory — the structural verdict above stands
                    log.debug("[VERIFY] the recorded-spelling scan skipped for " + relative + ": "
                            + scanFailure.getMessage());
                }
            }
            // CANYAML (docs/tasks/2.2.0/53): the legacy tab indentation = the unmigrated
            // marker — the standard YAML tooling (python-yaml, yq, the IDEs) rejects the
            // tab-indented files. The file migrates to the canonical space form on its
            // next rewrite; until then it reads fine (the tolerant tokenizer).
            if (!tabIndentWarned.contains(relative)) {
                try {
                    boolean tabbed = false;
                    for (final String line : Files.readAllLines(path, java.nio.charset.StandardCharsets.UTF_8)) {
                        if (line.startsWith("\t")) {
                            tabbed = true;
                            break;
                        }
                    }
                    if (tabbed) {
                        findings.add("TAB-INDENTED FILE: " + relative + " uses the legacy tab indentation —"
                                + " standard YAML tooling rejects it; it reads fine (the tolerant tokenizer)"
                                + " and migrates to the canonical space form on the next rewrite");
                        warnings = true;
                        notes.add("the legacy tab indentation (CANYAML read-compat)");
                        tabIndentWarned.add(relative);
                    }
                } catch (final IOException tabScanFailure) {
                    // the advisory scan — the structural verdict above stands
                    log.debug("[VERIFY] the tab-indent scan skipped for " + relative + ": "
                            + tabScanFailure.getMessage());
                }
            }
            files.add(new FileReport(relative, kind, state, parsed.entries, parsed.bytes, legacyNaming, notes));

            switch (state) {
                case MISSING_SENTINEL:
                    if (journal) {
                        findings.add("JOURNAL TORN: " + relative + " has no EOF sentinel (mid-append crash) — "
                                + parsed.entries + " record(s) before the cut replay, the tail is discarded");
                        warnings = true;   // designed lost-tail semantics (task 23)
                    } else if (legacyFolder) {
                        // legacy note only — already on the FileReport
                    } else {
                        findings.add("TRUNCATED: " + relative + " has no EOF sentinel (v2 file) — "
                                + "the open refuses it loudly, never a silent partial base");
                        corrupt = true;
                    }
                    break;
                case TORN_TAIL:
                    findings.add("JOURNAL TORN: " + relative + " carries " + parsed.entries
                            + " record(s) AFTER its last sentinel — that tail is discarded at replay");
                    warnings = true;
                    break;
                case PARSE_FAILED:
                    findings.add("UNREADABLE: " + relative + " cannot be tokenized (" + parsed.error + ")");
                    corrupt = true;
                    break;
                default:
                    break;
            }

            if (journal) {
                final String baseName = baseOfJournal(name);
                // the journal directory spelling: the base is the PARENT of the journal dir
                final Path journalParent = path.getParent();
                final File baseDir = journalParent == null || journalParent.getFileName() == null
                        ? folder
                        : XdStorageYamlCommitJournal.JOURNAL_DIR.equals(journalParent.getFileName().toString())
                        && journalParent.getParent() != null ? journalParent.getParent().toFile() : journalParent
                                .toFile();
                final File base = new File(baseDir, baseName);
                if (!base.isFile()) {
                    // THE W-4b AWARENESS (task 18): the search-index journals (the
                    // W-4b layer, the ON-by-default flip) carry the INDEX NAME as
                    // the base (range_idx, by_slug, agent_work_memory...) — their
                    // base = the index TREE (a different resource), not the data
                    // record. The missing base = their normal pre-checkpoint
                    // state (the own 16MB lifecycle), not the litter. The
                    // RECORD-journal orphans (the numeric/uuid base = the record
                    // id) keep the loud finding.
                    final boolean searchIndexJournal =
                            !baseName.matches("[0-9]+") && !baseName.matches("[0-9a-fA-F-]{8,}");
                    if (searchIndexJournal) {
                        findings.add("SEARCH-INDEX JOURNAL (no tree base yet — the W-4b"
                                + " layer, the own checkpoint): " + relative);
                        warnings = true;
                    } else {
                        findings.add("ORPHANED JOURNAL: " + relative + " has no base file ("
                                + baseName + ") — un-checkpointed commits or crash litter; the open replays it");
                        warnings = true;
                    }
                }
            }
        }

        if (!sawContentFile && !new File(folder, DATA_DIR).isDirectory() && !new File(folder, STRUCTURE_DIR)
                .isDirectory()) {
            findings.add("EMPTY FOLDER: no storage content (a fresh folder, or the wrong path?)");
            warnings = true;
        }

        // ---- per-class data vs id-index count consistency ----------------------------
        final File dataDir = new File(folder, DATA_DIR);
        final File[] classDirs = dataDir.listFiles();
        if (classDirs != null) {
            for (final File classDir : classDirs) {
                if (!classDir.isDirectory()) {
                    continue;
                }
                final String dirName = classDir.getName();
                final boolean infra = dirName.startsWith("XdStorage");
                final File indexFile = new File(classDir, "index.yaml");
                if (infra || !indexFile.isFile()) {
                    continue;
                }
                long baseEntries = 0;
                boolean journalsPresent = false;
                final String classDirPath = DATA_DIR + "/" + dirName;
                final String classJournalDirPath = classDirPath + "/" + XdStorageYamlCommitJournal.JOURNAL_DIR;
                for (final FileReport row : files) {
                    final String parent = row.path.contains("/") ? row.path.substring(0, row.path.lastIndexOf('/')) :
                            "";
                    if (!parent.equals(classDirPath) && !parent.equals(classJournalDirPath)) {
                        continue;
                    }
                    if ("journal".equals(row.kind) && row.state != State.EMPTY) {
                        journalsPresent = true;
                    } else if ("base".equals(row.kind)) {
                        baseEntries += row.entries;
                    }
                }
                if (journalsPresent) {
                    continue;   // un-checkpointed commits — the counts reconcile at replay
                }
                final Parsed indexParsed = parseStructurally(indexFile.toPath(), false);
                if (indexParsed.state == State.OK && indexParsed.entries != baseEntries) {
                    findings.add("COUNT MISMATCH: " + DATA_DIR + "/" + dirName + "/ holds " + baseEntries
                            + " data object(s) vs " + indexParsed.entries + " id-index entries — "
                            + "hand-edited or partially lost content");
                    corrupt = true;
                }
            }
        }

        log.debug("[VERIFY] after data/index.yaml check, moving to id-index check");

        // ---- StoreAsClassObjects: data dir vs id-index (indexes/<Class>/) count check ----
        final File indexDir = new File(folder, INDEX_DIR);
        log.debug("[VERIFY-IDX] folder=" + folder + " INDEX_DIR=" + INDEX_DIR + " indexDir=" + indexDir +
                " exists=" + indexDir.isDirectory() + " dataDir=" + dataDir + " dataDirExists=" + dataDir.isDirectory()
                + " dataDirFiles=" + java.util.Arrays.toString(dataDir.listFiles()));
        if (indexDir.isDirectory()) {
            final File[] indexClassDirs = indexDir.listFiles();
            if (indexClassDirs != null) {
                for (final File indexClassDir : indexClassDirs) {
                    if (!indexClassDir.isDirectory()) {
                        continue;
                    }
                    final String idxDirName = indexClassDir.getName();
                    log.debug("[VERIFY-IDX] class=" + idxDirName + " indexesDir=" + indexClassDir + " dataDir="
                            + new File(dataDir, idxDirName));
                    // match against a data dir by the same name
                    final File dataClassDir = new File(dataDir, idxDirName);
                    if (!dataClassDir.isDirectory()) {
                        continue;
                    }
                    // sum id-index entries from index/<Class>/ (may be fragmented)
                    long idxEntries = 0;
                    final File[] idxFiles = indexClassDir.listFiles();
                    if (idxFiles != null) {
                        for (final File idxFile : idxFiles) {
                            if (!idxFile.isFile() || !idxFile.getName().endsWith(".yaml")) {
                                continue;
                            }
                            final Parsed p = parseStructurally(idxFile.toPath(), false);
                            if (p.state == State.OK) {
                                idxEntries += p.entries;
                                log.debug("[VERIFY-IDX]   idxFile=" + idxFile.getName() + " entries=" + p
                                        .entries);
                            }
                        }
                    }
                    // sum data entries from data/<Class>/ (fragmented)
                    long dbEntries = 0;
                    final File[] dbFiles = dataClassDir.listFiles();
                    if (dbFiles != null) {
                        for (final File dbFile : dbFiles) {
                            if (!dbFile.isFile() || !dbFile.getName().endsWith(".yaml")) {
                                continue;
                            }
                            final Parsed p = parseStructurally(dbFile.toPath(), false);
                            if (p.state == State.OK) {
                                dbEntries += p.entries;
                                log.debug("[VERIFY-IDX]   dbFile=" + dbFile.getName() + " entries=" + p
                                        .entries);
                            }
                        }
                    }
                    log.debug("[VERIFY-IDX]   " + idxDirName + " data=" + dbEntries + " index=" + idxEntries);
                    if (idxEntries != dbEntries) {
                        findings.add("COUNT MISMATCH: " + DATA_DIR + "/" + idxDirName + "/ holds " + dbEntries
                                + " data object(s) vs " + idxEntries + " id-index entries — "
                                + "hand-edited or partially lost content");
                        corrupt = true;
                    }
                }
            }
        }

        // ---- 82 BLOB: the content-addressed layer -----------------------------------
        final BlobStats blobStats = verifyBlobLayer(folder, blobFiles, findings);
        if (blobStats.corrupt) {
            corrupt = true;
        }
        if (blobStats.warnings) {
            warnings = true;
        }

        final Verdict verdict = corrupt ? Verdict.CORRUPT : warnings ? Verdict.WARNINGS : Verdict.OK;
        log.info("verify {}: {} ({} file(s), {} finding(s))", folderPath, verdict, files.size(), findings.size());
        return new XdStorageVerifyReport(folderPath, verdict, formatVersion, inUse, files, findings);
    }

    /** The blob-layer outcome flags threaded back into the verdict. */
    private static final class BlobStats {
        boolean corrupt;
        boolean warnings;
    }

    /**
     * 82 BLOB: audits the content-addressed layer. The naming (the 2-hex dir + the
     * 62-hex file = the 64-hex sha256), the integrity (the content hashes to its
     * name), the missing (a referenced hash with no file), the orphan (a file no
     * record references — the sweep candidate, a warning not a corruption).
     * @return the blob-layer audit summary (the counts and the warnings)
     */
    private static BlobStats verifyBlobLayer(final File folder, final List<Path> blobFiles,
                                             final List<String> findings) {
        final BlobStats stats = new BlobStats();
        final java.util.Set<String> referenced = collectBlobReferences(folder);
        final java.util.Set<String> present = new java.util.HashSet<>();

        for (final Path file : blobFiles) {
            final String rel = relative(folder, file).replace('\\', '/');
            final String[] parts = rel.split("/");
            if (parts.length != 3 || !BLOB_HEX.matcher(parts[1] + parts[2]).matches()
                    || parts[1].length() != 2 || parts[2].length() != 62) {
                findings.add("BLOB NAME MALFORMED: " + rel + " is not a sha256 fan-out name (the sweep candidate)");
                stats.warnings = true;
                continue;
            }
            final String hash = parts[1] + parts[2];
            present.add(hash);
            try {
                final byte[] content = Files.readAllBytes(file);
                final String actual = new io.github.xdstorage.blob.XdStorageBlobStore(folder.toPath()).hashOf(content);
                if (!actual.equals(hash)) {
                    findings.add("BLOB CORRUPT: " + rel + " content hashes to " + actual);
                    stats.corrupt = true;
                }
            } catch (final IOException e) {
                findings.add("BLOB UNREADABLE: " + rel + " (" + e.getMessage() + ")");
                stats.corrupt = true;
            }
        }

        for (final String hash : referenced) {
            if (!present.contains(hash)) {
                findings.add("BLOB MISSING: the record references blobs/" + hash.substring(0, 2) + "/"
                        + hash.substring(2) + " but the file is absent — the blob content is lost");
                stats.corrupt = true;
            }
        }
        for (final String hash : present) {
            if (!referenced.contains(hash)) {
                findings.add("BLOB ORPHAN: blobs/" + hash.substring(0, 2) + "/" + hash.substring(2)
                        + " is not referenced by any record (sweepBlobs removes it)");
                stats.warnings = true;
            }
        }
        return stats;
    }

    /**
     * 82 BLOB: the referenced blob hashes, scanned text-level from the data record
     * files — the record YAML carries the hash in the '[B'-typed field's value
     * (the fixed writer shape: name, then type, then value). Used by verify for the
     * missing/orphan findings and by {@code XdStorageProvider.sweepBlobs} for the
     * referenced set of the orphan sweep.
     *
     * @param folder the storage folder to scan
     * @return the referenced blob hashes found in the data records
     */
    public static java.util.Set<String> collectBlobReferences(final File folder) {
        final java.util.Set<String> referenced = new java.util.HashSet<>();
        final File dataDir = new File(folder, DATA_DIR);
        final File[] classDirs = dataDir.listFiles(File::isDirectory);
        if (classDirs == null) {
            return referenced;
        }
        for (final File classDir : classDirs) {
            final File[] yamlFiles = classDir.listFiles((dir, name) -> name.endsWith(".yaml"));
            if (yamlFiles == null) {
                continue;
            }
            for (final File yamlFile : yamlFiles) {
                collectFromRecordFile(yamlFile, referenced);
            }
        }
        return referenced;
    }

    private static void collectFromRecordFile(final File yamlFile, final java.util.Set<String> referenced) {
        boolean blobFieldPending = false;
        try (final java.io.BufferedReader reader =
                     io.github.xdstorage.utils.XdStorageTextDecode.openTextReader(yamlFile)) {
            String line;
            while ((line = reader.readLine()) != null) {
                final String trimmed = line.trim();
                if (trimmed.startsWith("name:")) {
                    blobFieldPending = false; // a new field entry started
                } else if (trimmed.startsWith("type:") && trimmed.contains("[B")) {
                    blobFieldPending = true;
                } else if (blobFieldPending && trimmed.startsWith("value:")) {
                    String scalar = trimmed.substring("value:".length()).trim();
                    if (scalar.length() >= 2 && scalar.charAt(0) == '\''
                            && scalar.charAt(scalar.length() - 1) == '\'') {
                        scalar = scalar.substring(1, scalar.length() - 1).replace("''", "'");
                    }
                    if (BLOB_HEX.matcher(scalar).matches()) {
                        referenced.add(scalar);
                    }
                    blobFieldPending = false;
                }
            }
        } catch (final IOException unreadable) {
            // the record layer reports its own damage; the blob scan just sees fewer refs
        }
    }

    // ------------------------------------------------------------------ helpers

    /** One structural parse: entry count + sentinel state, never materializing objects. */
    private static Parsed parseStructurally(final Path file, final boolean journal) {
        final long bytes = file.toFile().length();
        if (bytes == 0) {
            return new Parsed(State.EMPTY, 0, bytes, null);
        }
        long entries = 0;
        boolean sentinelSeen = false;
        // task 51: pinned cross-OS
        try (final BufferedReader reader = io.github.xdstorage.utils.XdStorageTextDecode
                .openTextReader(file.toFile())) { // UTF8COLD 63
            final XdStorageYamlTokenizer tokenizer = new XdStorageYamlTokenizer(reader);
            YamlLineToken token;
            while ((token = tokenizer.nextToken()) != null) {
                if (XdStorageYamlTokenizer.EOF_SENTINEL_KEY.equals(token.key)) {
                    sentinelSeen = true;
                    continue;
                }
                if (token.level == 1 && token.isListItem) {
                    if (sentinelSeen) {
                        // journal-only: record blocks after the last sentinel = the torn tail
                        return new Parsed(State.TORN_TAIL, entries + 1, bytes, null);
                    }
                    entries++;
                }
            }
        } catch (final Throwable e) {
            return new Parsed(State.PARSE_FAILED, entries, bytes, e.getMessage() == null ? e.toString() : e
                    .getMessage());
        }
        if (!sentinelSeen) {
            return new Parsed(State.MISSING_SENTINEL, entries, bytes, null);
        }
        return new Parsed(State.OK, entries, bytes, null);
    }

    /** Who holds the folder lock, as far as the read-only probe can tell. */
    private enum LockHolder {
        /** No live holder (no lock file, or a stale one that locks nothing). */
        NONE,
        /** A live holder in another process (the OS lock is taken). */
        OTHER_PROCESS,
        /** A live holder in THIS jvm (the OverlappingFileLockException signature). */
        THIS_JVM
    }

    /** A live holder keeps the OS lock; a stale lock file locks nothing. Read-only probe: open, try, release. */
    private static LockHolder probeFolderLock(final File lockFile) {
        if (!lockFile.isFile()) {
            return LockHolder.NONE;
        }
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(lockFile, "rw");
            try {
                return raf.getChannel().tryLock() == null ? LockHolder.OTHER_PROCESS : LockHolder.NONE;
            } catch (final OverlappingFileLockException e) {
                return LockHolder.THIS_JVM;   // held by THIS jvm
            }
        } catch (final IOException e) {
            return LockHolder.NONE;   // cannot even open — do not guess
        } finally {
            if (raf != null) {
                try {
                    raf.close();
                } catch (final IOException ignored) {
                }
            }
        }
    }

    /** Whether the file's last non-empty line is the EOF sentinel (the torn-tail check for the commit journal). */
    /**
     * The file's last non-blank line (trimmed), or {@code null} when the file carries no
     * content at all (0 bytes / whitespace only) — the empty-form distinction of the
     * AGELIFE-57 finding #2 fix.
     *
     * @param path the file to read
     * @return the last non-blank trimmed line, or {@code null} when contentless
     * @throws IOException when the file cannot be read
     */
    private static String lastNonBlankLine(final Path path) throws IOException {
        String last = null;
        try (BufferedReader reader = io.github.xdstorage.utils.XdStorageTextDecode
                .openTextReader(path.toFile())) { // UTF8COLD 63
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    last = line.trim();
                }
            }
        }
        return last;
    }

    private static String kindOf(final String relative, final String name, final boolean journal) {
        if (journal) {
            return "journal";
        }
        if (relative.startsWith(STRUCTURE_DIR + "/")) {
            return "structure";
        }
        if (relative.contains("/" + BTREE_DIR + "/") || relative.startsWith(BTREE_DIR + "/")) {
            return "btree";
        }
        if (relative.contains("/" + BTREE_NODE_DIR + "/") || relative.startsWith(BTREE_NODE_DIR + "/")) {
            return "btree-node";
        }
        if (name.equals("index.yaml")) {
            return "index";
        }
        if (name.equals("references.yaml")) {
            return "references";
        }
        return "base";
    }

    /** The base file a journal belongs to: the suffix spelling strips to the extension-less base + ".yaml". */
    private static String baseOfJournal(final String journalName) {
        final String name = journalName;
        if (name.endsWith(XdStorageYamlCommitJournal.JOURNAL_SUFFIX)) {
            return name.substring(0, name.length() - XdStorageYamlCommitJournal.JOURNAL_SUFFIX.length()) + ".yaml";
        }
        return name.substring(0, name.length() - XdStorageYamlCommitJournal.LEGACY_JOURNAL_SUFFIX.length());
    }

    private static String relative(final File folder, final Path path) {
        return folder.toPath().relativize(path).toString().replace(File.separatorChar, '/');
    }

    private static final class Parsed {
        final State state;
        final long entries;
        final long bytes;
        final String error;

        Parsed(final State state, final long entries, final long bytes, final String error) {
            this.state = state;
            this.entries = entries;
            this.bytes = bytes;
            this.error = error;
        }
    }
}
