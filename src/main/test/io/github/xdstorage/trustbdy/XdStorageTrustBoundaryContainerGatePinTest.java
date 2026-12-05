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

package io.github.xdstorage.trustbdy;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tbfixtures.TbCanaryHolder;
import tbfixtures.TbSubtypeHolder;
import tbfixtures.TbSubtypeImpl;
import tbfixtures.TbSubtypeOther;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TRUSTBDY2 (docs/tasks/2.2.0/61): THE CONTAINER-GATE pins — the four PR-135 follow-up
 * findings, each proven red on the pre-fix main and pinned green by this class.
 *
 * <p>FINDING 1 (SECURITY): the YAML containers reader resolved the collection class,
 * the map class, the array component and the typed item tokens through
 * {@code resolveOrThrow} OUTSIDE the gate — the friend's canary instantiated an
 * undeclared class 52 times while the read answered OK. THE PIN: the canary class as a
 * container token refuses the load AND its constructor never runs (the static counter).</p>
 *
 * <p>FINDING 2 (SECURITY): the declared-set anchor was forgeable — an EMPTY
 * {@code data/StringBuilder/} directory whitelisted {@code java.lang.StringBuilder}
 * through the simple-name suffix match. THE PIN: the forged dir does not whitelist.</p>
 *
 * <p>FINDING 3: a runtime subtype behind an Object-declared field lives in no closure —
 * the explicit registration surface ({@code XdStorageConfig.Builder#trustedClasses}).
 * THE PIN: the registered subtype reads, the never-registered twin refuses.</p>
 *
 * <p>FINDING 4: the XML container vocabulary was incomplete —
 * {@code Collections$SingletonList} refused in XML while reading in YAML. THE PIN: both
 * formats read it (the type-based JDK-container allowance).</p>
 *
 * <p>The fixtures live in {@code tbfixtures}/{@code app.trustcanary} — OUTSIDE the
 * engine-owned {@code io.github.xdstorage.*} prefix (inside it the gate never fires —
 * the AGELIFE-57 trap).</p>
 */
@DisplayName("TRUSTBDY2: контейнеры под гейтом, якорь не подделывается, сабтип регистрируется, форматы консистентны")
public class XdStorageTrustBoundaryContainerGatePinTest {

    @TempDir
    Path folder;

    /** Writes the single-collection holder; returns the folder. */
    private Path writeCanaryHolder(final String tag) throws Exception {
        final Path db = folder.resolve(tag);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("t2-w-" + tag + "-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbCanaryHolder holder = new TbCanaryHolder();
            holder.setId("ch-1");
            holder.getTags().add("alpha");
            holder.getTags().add("beta");
            storage.save(holder, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    /** The cause-chain text of a load failure (the base-read wrappers bury the refusal). */
    private static String failureChain(final Throwable t) {
        final StringBuilder out = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            out.append(c.getMessage()).append(" | ");
        }
        return out.toString();
    }

    @Test
    @DisplayName("FINDING 1 canary: undeclared-класс в токене коллекции — отказ, конструктор ни разу не бежал")
    public void containerToken_UndeclaredClass_RefusedAndNeverInstantiated() throws Exception {
        final Path db = writeCanaryHolder("canary");
        // rewrite the collection block's class token to the undeclared canary
        final Path fragment = db.resolve("data").resolve("TbCanaryHolder").resolve("TbCanaryHolder-ch-1.yaml");
        assertTrue(Files.exists(fragment), "the holder fragment exists");
        final String original = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
        assertTrue(original.contains("java.util.ArrayList"),
                "the fragment carries the collection block's class token");
        Files.write(fragment, original.replace("java.util.ArrayList",
                "app.trustcanary.XdTrustCanary").getBytes(StandardCharsets.UTF_8));

        final int before = app.trustcanary.XdTrustCanary.CONSTRUCTIONS.get();
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("t2-r-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.load(TbCanaryHolder.class, "ch-1", tx);
                throw new AssertionError("the undeclared container token must refuse the load");
            } catch (final AssertionError rethrow) {
                throw rethrow;
            } catch (final Exception refusal) {
                final String chain = failureChain(refusal);
                assertTrue(chain.contains("TRUST BOUNDARY"),
                        "the refusal names the trust boundary: " + chain);
                assertTrue(chain.contains("app.trustcanary.XdTrustCanary"),
                        "the refusal names the canary class: " + chain);
            }
            storage.rollbackTransaction(tx);
        } finally {
            storage.shutdown();
        }
        assertEquals(before, app.trustcanary.XdTrustCanary.CONSTRUCTIONS.get(),
                "THE CANARY MUST NOT INSTANTIATE — the gate refuses before any construction"
                        + " (red-before: the constructor ran 50+ times and the read answered OK)");
    }

    @Test
    @DisplayName("FINDING 2 forged dir: пустая data/StringBuilder/ не белистит StringBuilder")
    public void forgedEmptyDir_DoesNotWhitelist() throws Exception {
        final Path db = writeCanaryHolder("forge");
        // THE FORGE: an empty directory whose name claims the class
        Files.createDirectories(db.resolve("data").resolve("StringBuilder"));
        // the record token names the whitelisted-by-suffix class
        final Path fragment = db.resolve("data").resolve("TbCanaryHolder").resolve("TbCanaryHolder-ch-1.yaml");
        final String original = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
        Files.write(fragment, original.replace("tbfixtures.TbCanaryHolder",
                "java.lang.StringBuilder").getBytes(StandardCharsets.UTF_8));

        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("t2-f-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.load(TbCanaryHolder.class, "ch-1", tx);
                throw new AssertionError("the forged dir must not whitelist java.lang.StringBuilder");
            } catch (final AssertionError rethrow) {
                throw rethrow;
            } catch (final Exception refusal) {
                final String chain = failureChain(refusal);
                assertTrue(chain.contains("TRUST BOUNDARY"),
                        "the refusal names the trust boundary: " + chain);
            }
            storage.rollbackTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("FINDING 3 subtype: зарегистрированный сабтип читается, незарегистрированный двойник отказывает")
    public void registeredSubtype_Reads_UnregisteredTwinRefuses() throws Exception {
        // the folder A: the payload = the REGISTERED subtype; reopened with the config
        final Path dbA = folder.resolve("subtype-reg");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("t2-s-a-" + System.nanoTime(),
                dbA.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbSubtypeHolder holder = new TbSubtypeHolder();
            holder.setId("sh-a");
            holder.setPayload(new TbSubtypeImpl("sh-a-p", "registered"));
            storage.save(holder, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // the folder B: the payload = the NEVER-REGISTERED twin
        final Path dbB = folder.resolve("subtype-unreg");
        storage = XdStorageProvider.newOrGetFileStorage("t2-s-b-" + System.nanoTime(),
                dbB.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbSubtypeHolder holder = new TbSubtypeHolder();
            holder.setId("sh-b");
            holder.setPayload(new TbSubtypeOther("sh-b-p", "unregistered"));
            storage.save(holder, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        // the POSITIVE: the registration surface trusts the named subtype
        storage = XdStorageProvider.newOrGetFileStorage("t2-s-ra-" + System.nanoTime(),
                dbA.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().trustedClasses(TbSubtypeImpl.class).build());
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbSubtypeHolder loaded = (TbSubtypeHolder) storage.load(TbSubtypeHolder.class, "sh-a", tx);
            assertNotNull(loaded, "the holder loads");
            assertTrue(loaded.getPayload() instanceof TbSubtypeImpl,
                    "the registered runtime subtype serves: " + loaded.getPayload());
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        // the NEGATIVE: an UNREGISTERED, never-introspected subtype name refuses. The
        // never-registered TWIN cannot prove this in-JVM (the write session introspected
        // it — the resolver path knows the class; the gate fires for the names no
        // JVM-side evidence knows, exactly the friend's fresh-JVM shape) — so the
        // negative injects the canary FQCN (never an entity, never introspected) as the
        // payload token.
        final Path payloadFragment = dbB.resolve("data").resolve("TbSubtypeHolder")
                .resolve("TbSubtypeHolder-sh-b.yaml");
        assertTrue(Files.exists(payloadFragment), "the holder-B fragment exists");
        final String holderOriginal = new String(Files.readAllBytes(payloadFragment), StandardCharsets.UTF_8);
        assertTrue(holderOriginal.contains("tbfixtures.TbSubtypeOther"),
                "the fragment carries the subtype token");
        Files.write(payloadFragment, holderOriginal.replace("tbfixtures.TbSubtypeOther",
                "app.trustcanary.XdTrustCanary").getBytes(StandardCharsets.UTF_8));
        storage = XdStorageProvider.newOrGetFileStorage("t2-s-ub-" + System.nanoTime(),
                dbB.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.load(TbSubtypeHolder.class, "sh-b", tx);
                throw new AssertionError("the never-registered subtype must refuse");
            } catch (final AssertionError rethrow) {
                throw rethrow;
            } catch (final Exception refusal) {
                final String chain = failureChain(refusal);
                assertTrue(chain.contains("TRUST BOUNDARY"), "names the boundary: " + chain);
                assertTrue(chain.contains("app.trustcanary.XdTrustCanary"), "names the subtype: " + chain);
            }
            storage.rollbackTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("FINDING 4 consistency: SingletonList читается в YAML и в XML")
    public void singletonList_ReadsInBothFormats() throws Exception {
        for (final FilesFormat format : new FilesFormat[] {FilesFormat.YAML, FilesFormat.XML}) {
            // XML does not journal (the engine's format constraint) — the config is the
            // DEFAULT posture otherwise (no allowance, no registration)
            final XdStorageConfig formatConfig = format == FilesFormat.XML
                    ? XdStorageConfig.builder().journalWrites(false).build()
                    : XdStorageConfig.defaults();
            final Path db = folder.resolve("singleton-" + format.name().toLowerCase());
            IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("t2-sg-w-" + System.nanoTime(),
                    db.toString(), 128, format, formatConfig);
            try {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                final TbCanaryHolder holder = new TbCanaryHolder();
                holder.setId("sg-1");
                holder.setTags(Collections.singletonList("only"));
                storage.save(holder, tx);
                storage.commitTransaction(tx);
            } finally {
                storage.shutdown();
            }
            storage = XdStorageProvider.newOrGetFileStorage("t2-sg-r-" + System.nanoTime(),
                    db.toString(), 128, format, formatConfig);
            try {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                final TbCanaryHolder loaded = (TbCanaryHolder) storage.load(TbCanaryHolder.class, "sg-1", tx);
                assertNotNull(loaded, format + ": the holder loads");
                assertEquals(1, loaded.getTags().size(),
                        format + ": the SingletonList token reads (the type-based JDK-container"
                                + " allowance — red-before: the XML half refused)");
                assertEquals("only", loaded.getTags().get(0), format + ": the item serves");
                storage.commitTransaction(tx);
            } finally {
                storage.shutdown();
            }
        }
    }
}
