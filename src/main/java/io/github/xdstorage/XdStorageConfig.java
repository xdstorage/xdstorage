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

package io.github.xdstorage;

import io.github.xdstorage.resource.XdStorageIsolationLevel;

/**
 * Immutable open-time configuration for a storage instance (SRE-OPTIMIZATION-PLAN phases S/O).
 * Every default reproduces the pre-config engine behavior exactly, so passing
 * {@link #defaults()} (or using the old provider overloads) changes nothing.
 *
 * <p>Knobs:</p>
 * <ul>
 *   <li>{@code durableWrites} — S-2: fsync the resource file before the atomic rename and
 *       fsync the parent directory after it. Default OFF: commits are process-crash-safe only.
 *       With it ON, commits are power-loss-safe at the cost of one fsync per written file.</li>
 *   <li>{@code acceptMissingEofSentinel} — S-1: when false (default), a resource file without
 *       the EOF sentinel fails loudly at open (truncation detection). Set true only to migrate
 *       a pre-sentinel (legacy) storage: the first commit rewrites every touched file with the
 *       sentinel.</li>
 *   <li>{@code daemonWorkerThreads} — S-4: worker pool threads are daemon, so a forgotten
 *       {@code shutdown()} cannot hang JVM exit. Default OFF (pre-config behavior).</li>
 *   <li>{@code registerShutdownHook} — S-4: best-effort {@code shutdown()} on JVM exit.
 *       Cannot replace {@code daemonWorkerThreads}: hooks run only after the last non-daemon
 *       thread exits, so a non-daemon idle pool blocks JVM exit before hooks ever run.</li>
 *   <li>{@code workerPoolSize} — internal worker pool size (default 15, pre-config value).</li>
 *   <li>{@code defaultTransactionTimeoutMillis} — timeout used by the no-arg
 *       {@code beginTransaction()} (default 15000 since 2.1.2/2.2.0 — the cold-JVM first
 *       transaction pays the runtime codegen, which exceeded the old 3000 budget;
 *       previously 3000).</li>
 *   <li>{@code isolationLevel} — MVCC isolation applied to every resource cache of the
 *       storage at open (default SNAPSHOT, pre-config value; previously unreachable via the
 *       public API).</li>
 * </ul>
 */
public final class XdStorageConfig {

    private final boolean durableWrites;
    /** 54-FASTDURABLE: see the builder field javadoc — the JOURNAL mode marker-fsync. */
    private final boolean durableJournal;
    private final boolean acceptMissingEofSentinel;

    /** MULTIREAD: the no-seat, no-write mount (docs/tasks/2.3.0/28). */
    private final boolean readOnlyMount;
    private final boolean daemonWorkerThreads;

    private final boolean allowForeignClasses;
    private final boolean registerShutdownHook;
    private final int workerPoolSize;
    private final long defaultTransactionTimeoutMillis;
    private final XdStorageIsolationLevel isolationLevel;
    private final boolean journalWrites;
    private final boolean indexJournalWrites;
    /** COMMITMARK (docs/tasks/2.2.0/50): the cross-resource commit marker is written per commit. */
    private final boolean atomicCommits;
    /** W-4d MEMORY (docs/tasks/2.2.0/05): the per-data-resource record-cache eviction cap (0 = off). */
    private final int cacheRecordsCap;
    private final boolean searchIndexJournalWrites;
    private final long journalCheckpointBytes;
    private final long txMaterializedObjectsCap;
    private final boolean enableForeignKeys;
    /** THE FTS SWITCH (the collab task fts-disable-switch, the owner's decision
     *  2026-12-30: «нам незачем платить если пользоваться не будем»): false =
     *  the full-text machinery is OFF for this open — the FTS-annotated classes
     *  skip the embed + the term catalogues entirely (the annotations inert,
     *  the search-index journal writes disappear with them), the search/status
     *  APIs refuse honestly naming the disable. The default = ON (the existing
     *  bases unchanged). The per-open choice: the runtime deployments that do
     *  not use the text search pay nothing. */
    private final boolean ftsEnabled;
    /** TRUSTBDY2 (docs/tasks/2.2.0/61): the types the application vouches for explicitly —
     * the runtime subtypes behind an Object/interface/abstract-declared field live in no
     * closure, so the registration surface is the designed trust path for them. Fed into
     * the trust set at every storage open (the exact-FQCN STRONG tier). */
    private final java.util.List<String> explicitTrustedClassNames;
    /** VISBUDGET (docs/tasks/2.2.0/31): the infra-record visibility wait budget in ms —
     * 0 (default) = the caller's transaction timeout (the current behavior). The wait
     * itself = the commit-notification (the owner's commit wakes the waiter); the
     * budget bounds the owner-crash fallback. */
    private final long visibilityWaitBudgetMs;
    /** THE DECLARED MODEL (the collab task api-interop-write-relay, 2026-12-30): the
     * application's model classes the data tree has not seen yet — they join the
     * MODEL.yaml generation at the open and at every save-time refresh, so the seat
     * deployments stay writable for the classes the bridge mounts never save (their
     * first-save declaration never fires). The declarative path: no canary records,
     * no refresh races. Empty by default — the pure dir-scan behavior. */
    private final java.util.List<Class<?>> declaredModelClasses;

    private XdStorageConfig(final Builder builder) {
        this.durableWrites = builder.durableWrites;
        this.durableJournal = builder.durableJournal;
        this.acceptMissingEofSentinel = builder.acceptMissingEofSentinel;
        this.readOnlyMount = builder.readOnlyMount;
        this.daemonWorkerThreads = builder.daemonWorkerThreads;
        this.allowForeignClasses = builder.allowForeignClasses;
        this.registerShutdownHook = builder.registerShutdownHook;
        this.workerPoolSize = builder.workerPoolSize;
        this.defaultTransactionTimeoutMillis = builder.defaultTransactionTimeoutMillis;
        this.isolationLevel = builder.isolationLevel;
        this.journalWrites = builder.journalWrites;
        this.indexJournalWrites = builder.indexJournalWrites;
        this.atomicCommits = builder.atomicCommits;
        this.cacheRecordsCap = builder.cacheRecordsCap;
        this.searchIndexJournalWrites = builder.searchIndexJournalWrites;
        this.journalCheckpointBytes = builder.journalCheckpointBytes;
        this.txMaterializedObjectsCap = builder.txMaterializedObjectsCap;
        this.enableForeignKeys = builder.enableForeignKeys;
        this.ftsEnabled = builder.ftsEnabled;
        this.explicitTrustedClassNames = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(builder.explicitTrustedClassNames));
        this.visibilityWaitBudgetMs = builder.visibilityWaitBudgetMs;
        this.declaredModelClasses = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(builder.declaredModelClasses));
    }

    /** The all-defaults configuration.
     *
     * @return the pre-config engine behavior: every knob at its documented default (see the class javadoc) */
    public static XdStorageConfig defaults() {
        return new Builder().build();
    }

    /** Starts a custom configuration.
     *
     * @return a fresh builder with every knob at its default (identical to {@link #defaults()}) */
    public static Builder builder() {
        return new Builder();
    }

    /** Answers whether commits fsync.
     *
     * @return whether commits fsync (power-loss safe, measured ~95x write cost on the
     *         canonical shape — docs/BENCHMARKS.md; the FS/shape dependent). Default {@code false} */
    public boolean isDurableWrites() {
        return durableWrites;
    }

    /** 54-FASTDURABLE: the tx-journal fsync mode — the COMMITTED marker (and the
     *  journal entries) are fsynced in the JOURNAL mode (durableJournal=true, the
     *  default) and in the FULL mode (durableWrites=true).
     * @return whether the journal fsync is on in either mode
     */
    public boolean isJournalFsync() {
        return durableJournal || durableWrites;
    }

    /** 54-FASTDURABLE: the per-RESOURCE-file fsync (the strict FULL mode) —
     *  the durableWrites flag alone: the JOURNAL mode deliberately skips it
     *  (the atomic renames stay, the crash = the REDO replay restores).
     * @return whether the per-resource fsync is on
     */
    public boolean isResourceFsync() {
        return durableWrites;
    }

    /** Answers whether sentinel-less files open.
     *
      * @return whether a resource file without the EOF sentinel opens instead of failing loudly. Default {@code
      * false} */
    public boolean isAcceptMissingEofSentinel() {
        return acceptMissingEofSentinel;
    }

    /** MULTIREAD: {@code true} when this instance mounted the folder read-only (no seat, no writes).
     * @return the read only mount
     */
    public boolean isReadOnlyMount() {
        return readOnlyMount;
    }

    /** Answers whether workers are daemon threads.
     *
      * @return whether the worker pool uses daemon threads (a forgotten {@code shutdown()} cannot block JVM exit).
      * Default {@code false} */
    public boolean isDaemonWorkerThreads() {
        return daemonWorkerThreads;
    }

    /** VISBUDGET (docs/tasks/2.2.0/31): the infra-record visibility wait budget.
     *
     * @return the budget in ms; 0 = the caller's transaction timeout */
    public long getVisibilityWaitBudgetMs() {
        return visibilityWaitBudgetMs;
    }

    /** TRUSTBDY (docs/tasks/2.2.0/37): whether the readers may instantiate classes this
     * application never registered (the deliberate foreign-folder reads; the default
     * {@code false} = the registered classes only, the loud trust-boundary refusal).
     * The flag applies at the storage open (the JVM-level registry setting; the last
     * open wins).
     *
     * @return whether foreign classes may be instantiated */
    public boolean isAllowForeignClasses() {
        return allowForeignClasses;
    }

    /** TRUSTBDY2 (docs/tasks/2.2.0/61): the explicitly registered class names (unmodifiable).
     *
     * @return the FQCNs the application vouched for via {@link Builder#trustedClasses} */
    public java.util.List<String> getExplicitTrustedClassNames() {
        return explicitTrustedClassNames;
    }

    /** Answers whether a JVM-exit hook is registered.
     *
     * @return whether a best-effort {@code shutdown()} runs on JVM exit. Default {@code false} */
    public boolean isRegisterShutdownHook() {
        return registerShutdownHook;
    }

    /** The internal worker pool size.
     *
     * @return internal worker pool size. Default 15 */
    public int getWorkerPoolSize() {
        return workerPoolSize;
    }

    /** The default transaction timeout.
     *
     * @return timeout (ms) used by the no-arg {@code beginTransaction()}. Default 15000 */
    public long getDefaultTransactionTimeoutMillis() {
        return defaultTransactionTimeoutMillis;
    }

    /** The configured MVCC isolation.
     *
     * @return MVCC isolation applied to every resource cache of the storage at open. Default SNAPSHOT */
    public XdStorageIsolationLevel getIsolationLevel() {
        return isolationLevel;
    }

    /** W-1: append-only commit journal for data/reference resources (YAML format only; default ON).
     *
     * @return whether data-class commits append to a journal instead of rewriting whole files
     */
    public boolean isJournalWrites() {
        return journalWrites;
    }

    /** W-4a (docs/tasks/2.1.0/32, W4-DESIGN.md): append-only commit journal for the HASH
     * id-index resource — the O(N)-per-commit full-file rewrite becomes O(delta). YAML
     * format only; default ON (W-4a flip done at 2.1.0).
     *
     * @return whether the hash id-index commits append to a journal
     */
    public boolean isIndexJournalWrites() {
        return indexJournalWrites;
    }

    /** COMMITMARK (docs/tasks/2.2.0/50, COMMIT_ATOMICITY_DESIGN.md option A): the
     * cross-resource commit marker — one durable point of no return per commit. With it
     * ON, phase 1 appends every resource's batch (its trailer reading as
     * <em>prepared</em>), then ONE record is appended to {@code <folder>/tx-commit.yaml} —
     * that append is the commit point — and only then phase 2 runs. Recovery applies a
     * prepared batch only when its transaction is in the commit journal, so a crash
     * between the appends leaves the transaction wholly absent, not half applied.
     * Default ON since the 2026-11-30 flip (the W-3 option-B protocol: the flipped
     * main's nightly ×3 = the soak; a marker-attributable red = the revert of the flip
     * commit).
     *
     * @return whether commits write the cross-resource commit marker
     */
    public boolean isAtomicCommits() {
        return atomicCommits;
    }
    /** W-4d MEMORY (docs/tasks/2.2.0/05): the per-data-resource record-cache eviction cap.
     *
     * @return the cap (0 = no eviction — today's behavior)
     */
    public int getCacheRecordsCap() {
        return cacheRecordsCap;
    }

    /** W-4b (docs/tasks/2.1.0/49): append-only commit journal for the search-index
     * (per-search-tree O(delta) journal, replay at open). Default OFF → soak → flip.
     *
     * @return whether the search-index commits append to a journal (replayed at open)
     */
    public boolean isSearchIndexJournalWrites() {
        return searchIndexJournalWrites;
    }

    /** Journal size above which a checkpoint (full base rewrite + journal reset) runs after a commit.
     *
     * @return the checkpoint threshold in bytes (default 16 MB)
     */
    public long getJournalCheckpointBytes() {
        return journalCheckpointBytes;
    }

    /**
     * W-2: per-transaction materialization budget (default 0 = unlimited). When a single
     * transaction materializes more distinct objects (by-id reads, scans, watch), the read
     * fails LOUDLY with an actionable message instead of letting the heap grow unbounded
     * (the OOM death the SRE plan flagged). Write-out for a commit is deliberately exempt.
     *
     * @return the per-transaction cap (0 = unlimited, the default)
     */
    public long getTxMaterializedObjectsCap() {
        return txMaterializedObjectsCap;
    }

    /**
     * Whether the declarative foreign-key subsystem is enabled (default ON): when on,
     * relations declared via parent/child annotations are enforced and validated by the
     * FK engine's commit protocol.
     *
     * @return {@code true} when foreign keys are enabled, {@code false} to bypass the FK enforcement
     */
    public boolean isEnableForeignKeys() {
        return enableForeignKeys;
    }

    /** Answers the application's declared model classes (empty by default).
     *
     * @return the immutable class list that joins the MODEL.yaml generation at the
     * open and at every save-time refresh, even before the classes' own first save */
    public java.util.List<Class<?>> getDeclaredModelClasses() {
        return declaredModelClasses;
    }

    /** Answers whether the full-text machinery is ON for this open (the default).
     *
     * @return {@code true} when the FTS embeds, the term catalogues and the
     * full-text queries are active; {@code false} when they are switched off —
     * the FTS-annotated classes pay nothing and the queries refuse honestly */
    public boolean isFtsEnabled() {
        return ftsEnabled;
    }

    /** The builder of {@link XdStorageConfig}: fluent setters, every knob at its documented
     * default, and loud validation of illegal values at set-time. */
    public static final class Builder {
        /** A builder with every knob at its documented default. */
        public Builder() {
        }

        private boolean durableWrites = false;
        /** 54-FASTDURABLE (2026-12-17): the tx-journal COMMITTED marker = fsynced
         *  even when the per-file durableWrites = off — the ONE fdatasync barrier
         *  per commit: the journal = the truth, the bases = the derived cache, the
         *  crash = the REDO-only replay (the power-loss safety at ~1 fsync/commit
         *  instead of the per-file 95×).
         *  ⚠️ DEFAULT = FALSE — the STRESS-REFETER verdict (2026-12-18): under the
         *  CONCURRENT writers the per-commit journal force = the serialized disk
         *  barrier = the throughput collapse (the 60 s window exceeded — the
         *  XdStorageStressTest red). THE JOURNAL MODE = OPT-IN for the
         *  single-writer / embedded deployments (there it is FREE: the bench
         *  OFF ≈ JOURNAL ≈ FULL on the per-record profile). The concurrent
         *  power-loss durability = the group-commit design = the follow-up. */
        private boolean durableJournal = false;
        private boolean acceptMissingEofSentinel = false;
        /** S-4 (flipped to TRUE, 2026-12-17): the forgotten shutdown() no longer
         *  hangs the plain embedded main (the live-run finding: the plain main
         *  never exited — the non-daemon idle pool blocked the JVM exit). The
         *  explicit-shutdown discipline stays the contract; the daemon = the
         *  safety net, not the replacement. */
        private boolean daemonWorkerThreads = true;
        private boolean allowForeignClasses = false;
        private boolean registerShutdownHook = false;
        private int workerPoolSize = 15;
        private long defaultTransactionTimeoutMillis = 15 * 1000L;
        private XdStorageIsolationLevel isolationLevel = XdStorageIsolationLevel.SNAPSHOT;
        private boolean journalWrites = true;   // W-3: journal is the default write path
        // W-4a: index journaling is the default write path (task 32; green soak 808/0, the W-3 flip protocol)
        private boolean indexJournalWrites = true;
        // COMMITMARK (docs/tasks/2.2.0/50): the cross-resource commit marker — one durable
        // point of no return per commit; FLIPPED ON 2026-11-30 (the option-B soak: the
        // flip IS the soak vehicle — the nightly ×3 on the flipped main validates; a
        // marker-attributable red = the revert of this one commit)
        private boolean atomicCommits = true;
        // W-4d MEMORY (docs/tasks/2.2.0/05): the record-cache eviction cap PER DATA
        // RESOURCE; 0 = OFF = today's exact behavior (the heap ≈ DB ceiling stands).
        // The eviction is LRU-sampled over committed, unlocked, non-infra records only.
        private int cacheRecordsCap = 0;
        // W-4b FLIPPED (the task 18, 2026-12-29): the search-index journal = ON.
        // THE BLOCKER = FIXED: the flip attempt (the task 17 C3) exposed the
        // reload-blind creation in the search-index prepare — the fresh JVM
        // created + saved the EMPTY trees over the persisted ones (the whole-tree
        // INSERT into the occupied id = the FCW ×19). THE FIX = the
        // reload-aware creation (the load-first, the create only if truly
        // absent; XdStorageSearchIndexResource.prepare) — verified by the
        // minimal repro (the phase 2 = the reopen + the second write = OK).
        private boolean searchIndexJournalWrites = true;
        private long journalCheckpointBytes = 16L * 1024 * 1024;
        private long txMaterializedObjectsCap = 0;
        private boolean enableForeignKeys = true;

        /** Fsync the resource file before the atomic rename and the parent directory after it (power-loss safe;
         * measured ~95x write cost on the canonical shape — docs/BENCHMARKS.md; the
         * FS/shape dependent).
         *
         * @param value {@code true} to enable
         * @return this builder, for call chaining
         */
        public Builder durableWrites(final boolean value) {
            this.durableWrites = value;
            return this;
        }

        /** 54-FASTDURABLE: the journal-fsync switch (the JOURNAL mode when the
         *  durableWrites = off). See the field javadoc.
         * @param value the journal-fsync switch value
         * @return this builder
         */
        public Builder durableJournal(final boolean value) {
            this.durableJournal = value;
            return this;
        }

        /** Open even when resource files lack the EOF sentinel (legacy/pre-sentinel folders); the first commit rewrites
         * every touched file.
         *
         * @param value {@code true} to enable
         * @return this builder, for call chaining
         */
        private boolean readOnlyMount;

        /** The acceptMissingEofSentinel.
         * @return the accept missing eof sentinel
          * @param value the value
         */
        public Builder acceptMissingEofSentinel(final boolean value) {
            this.acceptMissingEofSentinel = value;
            // (the readOnlyMount builder field sits beside the config fields below)
            return this;
        }

        /** MULTIREAD (docs/tasks/2.3.0/28): opens the folder WITHOUT acquiring the writer
         *  seat and without any open-time writes — the second process reads the committed
         *  state beside the writer; every mutation refuses. The single-writer contract
         *  stands: the writer's exclusive lock is untouched.
         *
         * @param value {@code true} to mount read-only
         * @return this builder, for call chaining
         */
        public Builder readOnlyMount(final boolean value) {
            this.readOnlyMount = value;
            return this;
        }

        /** Worker pool threads become daemon, so a forgotten {@code shutdown()} cannot block JVM exit.
         *
         * @param value {@code true} to enable
         * @return this builder, for call chaining
         */
        public Builder daemonWorkerThreads(final boolean value) {
            this.daemonWorkerThreads = value;
            return this;
        }

        private java.util.List<String> explicitTrustedClassNames = new java.util.ArrayList<>();
        /** THE FTS SWITCH: the full-text machinery on for this open (see
         *  {@link #ftsEnabled(boolean)}). */
        private boolean ftsEnabled = true;
        /** THE DECLARED MODEL: the classes that join the MODEL.yaml generation before
         * their first save (see {@link #declareModelClasses(Class<?>...)}). */
        private final java.util.List<Class<?>> declaredModelClasses = new java.util.ArrayList<>();
        private long visibilityWaitBudgetMs = 0L;

        /** VISBUDGET (docs/tasks/2.2.0/31): the infra-record visibility wait budget.
         *
         * @param value the budget in ms (0 = the transaction timeout)
         * @return this builder, for call chaining
         */
        public Builder visibilityWaitBudgetMs(final long value) {
            this.visibilityWaitBudgetMs = value;
            return this;
        }

        /**
         * TRUSTBDY2 (docs/tasks/2.2.0/61, finding 3): the EXPLICIT registration surface —
         * the types this application vouches for, whose names no closure can derive (the
         * runtime subtypes behind an {@code Object}/interface/abstract-declared field).
         * Each named class joins the trust set at the storage open as an exact FQCN (the
         * STRONG tier — no folder claim can forge it, and no folder claim is needed).
         *
         * @param types the classes to trust; null entries are ignored
         * @return this builder, for call chaining
         */
        public Builder trustedClasses(final Class<?>... types) {
            if (types != null) {
                for (final Class<?> type : types) {
                    if (type != null) {
                        this.explicitTrustedClassNames.add(type.getName());
                    }
                }
            }
            return this;
        }

        /**
         * TRUSTBDY2 (docs/tasks/2.2.0/61, finding 3): the Collection overload of
         * {@link #trustedClasses(Class<?>...)}.
         *
         * @param types the classes to trust; null entries are ignored
         * @return this builder, for call chaining
         */
        public Builder trustedClasses(final java.util.Collection<Class<?>> types) {
            if (types != null) {
                for (final Class<?> type : types) {
                    if (type != null) {
                        this.explicitTrustedClassNames.add(type.getName());
                    }
                }
            }
            return this;
        }

        /** THE DECLARED MODEL (the collab task api-interop-write-relay, 2026-12-30):
         * the classes that enter MODEL.yaml even before their own first save. The
         * seat deployments need this when the bridge mounts never write some of the
         * application's classes — their first-save declaration never fires and the
         * trust gate refuses them everywhere. The declarative call at the open
         * replaces the canary records; the generation stays deterministic (the
         * declared set joins the dir scan and the saved-classes union).
         *
         * @param types the model classes to declare; a null entry = the loud refusal
         * @return this builder, for call chaining
         * @throws IllegalArgumentException on a null entry or a duplicate class
         */
        public Builder declareModelClasses(final Class<?>... types) {
            for (final Class<?> type : types) {
                if (type == null) {
                    throw new IllegalArgumentException("declareModelClasses refuses the null"
                            + " class — declare the real model classes only");
                }
                if (this.declaredModelClasses.contains(type)) {
                    throw new IllegalArgumentException("declareModelClasses refuses the"
                            + " duplicate: " + type.getName());
                }
                this.declaredModelClasses.add(type);
            }
            return this;
        }

        /** THE FTS SWITCH (the collab task fts-disable-switch): turns the whole
         *  full-text machinery off for this open — the FTS-annotated classes skip
         *  the embed and the term catalogues (the write path pays nothing), the
         *  full-text queries and the status probe refuse honestly naming the
         *  disable. The records stay fully readable and writable; a base written
         *  while disabled carries no trie terms — re-enable + fts-rebuild heals
         *  the index (the re-enable alone answers the misses honestly: the
         *  records written in the dark were never embedded).
         *
         * @param value {@code false} switches the FTS off for this open
         * @return this builder, for call chaining
         */
        public Builder ftsEnabled(final boolean value) {
            this.ftsEnabled = value;
            return this;
        }

        /** TRUSTBDY (docs/tasks/2.2.0/37): the foreign-classes allowance — the escape
         * hatch for the deliberate foreign-folder reads (the default {@code false}).
         *
         * @param value {@code true} = the foreign classes instantiate (the opt-out of
         *              the trust gate)
         * @return this builder, for call chaining */
        public Builder allowForeignClasses(final boolean value) {
            this.allowForeignClasses = value;
            return this;
        }

        /** Register a best-effort {@code shutdown()} on JVM exit (does NOT substitute for daemonWorkerThreads).
         *
         * @param value {@code true} to enable
         * @return this builder, for call chaining
         */
        public Builder registerShutdownHook(final boolean value) {
            this.registerShutdownHook = value;
            return this;
        }

        /** Internal worker pool size (default 15); must be positive.
         *
         * @param value pool size
         * @return this builder, for call chaining
         * @throws IllegalArgumentException when {@code value <= 0}
         */
        public Builder workerPoolSize(final int value) {
            if (value <= 0)
                throw new IllegalArgumentException("workerPoolSize must be positive");
            this.workerPoolSize = value;
            return this;
        }

        /** Timeout (ms) for the no-arg {@code beginTransaction()} (default 15000); must be positive.
         *
         * @param value timeout in milliseconds
         * @return this builder, for call chaining
         * @throws IllegalArgumentException when {@code value <= 0}
         */
        public Builder defaultTransactionTimeoutMillis(final long value) {
            if (value <= 0)
                throw new IllegalArgumentException("defaultTransactionTimeoutMillis must be positive");
            this.defaultTransactionTimeoutMillis = value;
            return this;
        }

        /** MVCC isolation for the storage's resource caches (default SNAPSHOT); must be non-null.
         *
         * @param value isolation level
         * @return this builder, for call chaining
         * @throws IllegalArgumentException when {@code value} is {@code null}
         */
        public Builder isolationLevel(final XdStorageIsolationLevel value) {
            if (value == null)
                throw new IllegalArgumentException("isolationLevel cannot be null");
            this.isolationLevel = value;
            return this;
        }

        /** Append-only commit journal for data/reference resources (YAML format only; default ON — W-3: the journal is
         * the default write path).
         *
         * @param value {@code true} to enable
         * @return this builder, for call chaining
         */
        public Builder journalWrites(final boolean value) {
            this.journalWrites = value;
            return this;
        }

        /** W-4a: journal the hash id-index resource (docs/tasks/2.1.0/32).
         *
         * @param value {@code true} to enable (default)
         * @return this builder, for call chaining
         */
        public Builder indexJournalWrites(final boolean value) {
            this.indexJournalWrites = value;
            return this;
        }

        /** COMMITMARK: the cross-resource commit marker (docs/tasks/2.2.0/50).
         * Default ON since the 2026-11-30 flip.
         *
         * @param value {@code true} to enable (the default), {@code false} for the
         *              pre-marker behavior
         * @return this builder, for call chaining
         */
        public Builder atomicCommits(final boolean value) {
            this.atomicCommits = value;
            return this;
        }
        /** W-4d MEMORY: the per-data-resource record-cache eviction cap (docs/tasks/2.2.0/05).
         * 0 (the default) = no eviction — the cache keeps every record (today's behavior).
         * A positive value bounds the cache at N records per data resource; the eviction
         * samples the least-recently-accessed records that are COMMITTED and UNLOCKED
         * (in-flight transactions' records are pinned; the infrastructure caches are
         * never capped) — an evicted record re-loads from the resource's base+journal on
         * the next access. The disk-anchored reload is the eviction's step-2 half (the
         * flag stays OFF until both halves land and the N50K probe decides the default).
         *
         * @param value the cap in records per data resource (0 disables)
         * @return this builder, for call chaining
         */
        public Builder cacheRecordsCap(final int value) {
            if (value < 0) {
                throw new IllegalArgumentException("cacheRecordsCap must be >= 0 (0 = off), got " + value);
            }
            this.cacheRecordsCap = value;
            return this;
        }

        /** W-4b: journal the search-index resource (docs/tasks/2.1.0/49).
         * Default OFF → soak → flip (task 49).
         *
         * @param value {@code true} to enable (default OFF)
         * @return this builder, for call chaining
         */
        public Builder searchIndexJournalWrites(final boolean value) {
            this.searchIndexJournalWrites = value;
            return this;
        }

        /** Journal size (bytes) above which a checkpoint (full base rewrite + journal reset) runs after a commit
         * (default 16 MB); must be positive.
         *
         * @param value threshold in bytes
         * @return this builder, for call chaining
         * @throws IllegalArgumentException when {@code value <= 0}
         */
        public Builder journalCheckpointBytes(final long value) {
            if (value <= 0)
                throw new IllegalArgumentException("journalCheckpointBytes must be positive");
            this.journalCheckpointBytes = value;
            return this;
        }

        /** Per-transaction materialization budget (default 0 = unlimited); over the cap a read fails loudly instead of
         * growing the heap. Must be >= 0.
         *
         * @param value the cap (0 = unlimited)
         * @return this builder, for call chaining
         * @throws IllegalArgumentException when {@code value < 0}
         */
        public Builder txMaterializedObjectsCap(final long value) {
            if (value < 0)
                throw new IllegalArgumentException("txMaterializedObjectsCap must be >= 0");
            this.txMaterializedObjectsCap = value;
            return this;
        }

        /** Enables or disables the declarative foreign-key subsystem (default ON). When off, relations declared via
         * parent/child annotations are not enforced.
         *
         * @param enableForeignKeys {@code true} to enable foreign keys (the default)
         * @return this builder, for call chaining
         */
        public Builder setEnableForeignKeys(boolean enableForeignKeys) {
            this.enableForeignKeys = enableForeignKeys;
            return this;
        }

        /** Builds the immutable configuration.
         *
         * @return the built configuration
         */
        public XdStorageConfig build() {
            return new XdStorageConfig(this);
        }
    }
}
