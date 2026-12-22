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

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.index.XdStorageIndexType;
import io.github.xdstorage.code.IXdStorageUnmodifiableWrapper;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The JVM-wide registry of per-entity metadata ({@link XdStorageClassInfo}) and the class
 * resolver used by the serialization layer. Metadata is built lazily per class: lookups are
 * lock-free against a {@link ConcurrentHashMap}, the first build of a class runs under a
 * global {@link java.util.concurrent.locks.ReentrantLock} (double-checked). Engine-internal —
 * not part of the public API.
 */
public final class XdStorageClassMetadataRegistry {
    private static final Map<Class<?>, XdStorageClassInfo> classesInfo = new ConcurrentHashMap<>();
    /**
     * BUG-B (docs/tasks/2.1.0/16): the LAST registered Class per FQCN — the application's
     * current live generation. {@link #findLoadedClassByName} consults this before the
     * (hash-order, nondeterministic) classesInfo scan.
     */
    private static final Map<String, Class<?>> latestByName = new ConcurrentHashMap<>();
    private static final ReentrantLock REGISTRY_LOCK = new ReentrantLock();

    private XdStorageClassMetadataRegistry() {}

    /**
     * BUG-A (docs/tasks/2.1.0/15): Class.forName-compatible resolver for the serialization
     * layer — the registry first (an already-registered class is returned as the EXACT
     * instance the engine uses, whatever classloader loaded it — re-deriving the identity
     * through a different loader degraded journal/data replay into null-keyed poison),
     * then TCCL, then the caller's loader. Throws ClassNotFoundException with the original
     * semantics so the readers' error paths stay intact.
     *
     * @param name the fully-qualified binary class name to resolve
     * @return the resolved {@link Class}
     * @throws ClassNotFoundException when no registered class matches and every loader path fails
     */
    public static Class<?> resolveOrThrow(final String name) throws ClassNotFoundException {
        // REGISTRY FIRST: the exact Class instance this storage already uses. Trying loaders
        // first can hit a partial view (a factory loader finding the .class bytes but not the
        // annotations they reference → NoClassDefFoundError at defineClass) — the identity of
        // an already-registered class must never be re-derived through a different loader.
        final Class<?> loaded = findLoadedClassByName(name);
        if (loaded != null) {
            return loaded;
        }
        try {
            return Class.forName(name, false, Thread.currentThread().getContextClassLoader());
        } catch (final ClassNotFoundException ignored) {
        }
        return Class.forName(name);
    }

    // ============ TRUSTBDY (docs/tasks/2.2.0/37): the entity-resolution gate ============
    // Class names are read FROM the data files and instantiated reflectively — opening a
    // folder created by another application instantiates attacker-named classes (the
    // external evaluation 2026-11-23 §3.3.9; the README's git-friendly positioning made
    // the boundary load-bearing). The gate: the ENTITY-class resolution resolves the
    // REGISTERED classes only; an unregistered name refuses LOUDLY, naming the class
    // (the task-02 posture). The escape hatch: setForeignClassesAllowed / the
    // allowForeignClasses config (applied at open) for the deliberate foreign-folder
    // reads. The JVM-level flag semantics: the last storage open wins (documented).

    private static volatile boolean foreignClassesAllowed = false;

    /** TRUSTBDY: the trusted class names — the opened folder's declared names (the
     * simple directory/stem spellings) in UNION with the exact FQCNs of the types those
     * classes embed (see {@link #trustEmbeddedTypesOf}). Fed at every storage open and at
     * the first resolution of every application class; read lock-free by {@link #isTrusted}.
     * A concurrent set: the additions are atomic, so two first-reads in different threads
     * cannot lose each other's names (the copy-on-write union they replaced could). */
    private static final java.util.Set<String> trustedClasses = ConcurrentHashMap.newKeySet();

    /** TRUSTBDY: adds the folder-scoped trusted class names (the data/indexes directory
     * names + the structure stems) to the UNION of every opened folder's set. Called at
     * the storage open. The union semantics: a JVM hosting several storages trusts what
     * ANY of them declared — the boundary still holds where it matters (a fresh JVM
     * opening the attacker folder first has an empty union: the refusal). The
     * last-open-wins design was tried and failed the multi-storage concurrency estate.
     *
     * @param names the folder-scoped trusted class names to add to the union
     */
    public static void addTrustedClasses(final java.util.Set<String> names) {
        if (names == null || names.isEmpty()) {
            return;
        }
        trustedClasses.addAll(names);
    }

    /** TRUSTBDY: allows the reader to instantiate classes this application never
     * registered (the deliberate foreign-folder reads; default {@code false}).
     *
     * @param allowed whether the foreign classes are allowed
     */
    public static void setForeignClassesAllowed(final boolean allowed) {
        foreignClassesAllowed = allowed;
    }

    /** TRUSTBDY: the current foreign-classes allowance.
     *
     * @return whether the foreign classes are allowed
     */
    public static boolean isForeignClassesAllowed() {
        return foreignClassesAllowed;
    }

    /** The JDK value-type spellings the field frames carry — resolvable without the
     * registration (they are values, not entity code): the primitives, their boxes,
     * String, Object (the tree key form), UUID, java.time. */
    private static boolean isPrimitiveOrSimpleSpelling(final String name) {
        return SIMPLE_SPELLINGS.contains(name) || name.startsWith("java.time.");
    }

    private static final java.util.Set<String> SIMPLE_SPELLINGS = new java.util.HashSet<>(java.util.Arrays.asList(
            "String", "java.lang.String",
            "int", "long", "double", "float", "boolean", "short", "byte", "char",
            "Integer", "java.lang.Integer",
            "Long", "java.lang.Long",
            "Double", "java.lang.Double",
            "Float", "java.lang.Float",
            "Boolean", "java.lang.Boolean",
            "Short", "java.lang.Short",
            "Byte", "java.lang.Byte",
            "Character", "java.lang.Character",
            "Object", "java.lang.Object",
            "Class", "java.lang.Class",
            "UUID", "java.util.UUID",
            "java.util.Date", "java.math.BigDecimal", "java.math.BigInteger",
            "ArrayList", "java.util.ArrayList", "LinkedList", "java.util.LinkedList",
            "HashMap", "java.util.HashMap", "LinkedHashMap", "java.util.LinkedHashMap",
            "HashSet", "java.util.HashSet", "LinkedHashSet", "java.util.LinkedHashSet",
            "TreeSet", "java.util.TreeSet", "TreeMap", "java.util.TreeMap",
            "Vector", "java.util.Vector", "Stack", "java.util.Stack",
            "ArrayDeque", "java.util.ArrayDeque", "PriorityQueue", "java.util.PriorityQueue"));

    /** TRUSTBDY: the engine-owned classes (the library's own — loadable by definition,
     * the attacker gains nothing naming them). */
    private static boolean isEngineOwned(final String name) {
        return name.startsWith("io.github.xdstorage.");
    }

    private static boolean isTrusted(final String name, final Class<?> resolved) {
        // the EXACT tier = the application's own voice (the closures, the explicit
        // registration — the exact FQCNs): trust, no corroboration needed
        if (trustedClasses.contains(name)) {
            return true;
        }
        // the structure stems are the SIMPLE names — the FQCN suffix match (the
        // same-package-collision over-allowance = the documented v1 limitation)
        final int lastDot = name.lastIndexOf('.');
        final String simple = lastDot < 0 ? name : name.substring(lastDot + 1);
        if (!trustedClasses.contains(simple)) {
            return false;
        }
        // TRUSTBDY2 (docs/tasks/2.2.0/61, finding 2): the folder-supplied names (the
        // data/indexes directory names, the structure stems) are CLAIMS, not an anchor —
        // the folder can forge any directory (the empty data/StringBuilder/ used to
        // whitelist java.lang.StringBuilder). A claim activates only when the JVM side
        // corroborates the class: the engine INTROSPECTED it (the metadata registry —
        // the class the application actually stores/loads) or a closure walk covered
        // it. A class the application never used stays refused no matter what the
        // folder's directories claim.
        // TRUSTBDY2 (the hardening round): the CLOSURE MARKER only — the metadata
        // introspection (classesInfo) is TOO WEAK an evidence: a read that passed via the
        // foreign-classes allowance introspects the foreign class into the registry, and
        // a later folder claim would then corroborate against it. The closure walks (the
        // application NAMED the class — its graph walked) are the app-side voice.
        return resolved != null && EMBEDDED_TYPES_WALKED.contains(resolved);
    }

    /** TRUSTBDY: the application classes whose embedded-type closure is complete. The
     * marker is set AFTER the walk, so a reader that passed the double-checked gate below
     * never sees a half-built closure. */
    private static final java.util.Set<Class<?>> EMBEDDED_TYPES_WALKED = ConcurrentHashMap.newKeySet();

    /**
     * TRUSTBDY: resolves an ENTITY class named by a DATA FILE — the opened folder's
     * declared classes (the structure records) + the engine-owned + the simple
     * spellings, unless the foreign-classes allowance is on. NOTE:
     * {@code findLoadedClassByName} is deliberately NOT a trust test — it is a resolver
     * (the registry of every introspected class falls through to the loaders) and
     * passes ANY classpath-present name.
     *
     * <p>The types the resolved APPLICATION class embeds join the trust set with it
     * ({@link #trustEmbeddedTypesOf}): a value object and an enum never own a
     * {@code data/} directory, so the directory walk alone made the folder an application
     * just wrote refuse to reopen.</p>
     *
     * @param name the fully-qualified class name from the data file
     * @return the resolved {@link Class}
     * @throws ClassNotFoundException when nothing under the name is loadable
     * @throws io.github.xdstorage.exceptions.XdStorageTrustBoundaryException when the name
     *         is not trusted and the allowance is off — the loud trust-boundary refusal
     */
    public static Class<?> resolveTrusted(final String name) throws ClassNotFoundException,
            io.github.xdstorage.exceptions.XdStorageTrustBoundaryException {
        // TRUSTBDY2 (docs/tasks/2.2.0/61): RESOLVE FIRST, GATE SECOND. The resolve is a
        // name→Class LOAD only (forName with initialize=false — no static initializers,
        // no instantiation; the registry-first identity order preserved); everything
        // that CONSTRUCTS happens in the readers AFTER this method returns. The resolve
        // precedes the gate because two allowances are TYPE-based (finding 4: the JDK
        // containers) or need the resolved class for the corroboration (finding 2: the
        // folder claims activate against the app-side evidence).
        final Class<?> cl;
        try {
            cl = resolveOrThrow(name);
        } catch (final ClassNotFoundException unknown) {
            // TRUSTBDY2: the name resolves to nothing on this JVM — the gate still
            // decides (the claims/the registration are name-based). An unclaimed
            // unknown = the trust refusal (an attacker-named class that does not even
            // exist must not surface as damage); a claimed/allowed unknown = the honest
            // unknown-class error.
            if (!(foreignClassesAllowed || isTrusted(name, null) || isEngineOwned(name)
                    || isPrimitiveOrSimpleSpelling(name))) {
                throw new io.github.xdstorage.exceptions.XdStorageTrustBoundaryException("TRUST BOUNDARY: the data"
                        + " file references the class '" + name + "' which is NOT declared in this storage —"
                        + " opening a folder created by another application would instantiate attacker-named"
                        + " classes. Register/open the owning application's storage first, or explicitly allow"
                        + " foreign classes (XdStorageClassMetadataRegistry.setForeignClassesAllowed(true) / the"
                        + " allowForeignClasses config) if you own this folder.");
            }
            // 33 READERR (docs/tasks/2.3.0/33): the folder DECLARES this name (the trust
            // set / the engine-owned spelling) but this JVM cannot load it — the base is
            // fine, the caller's classpath is incomplete. Name the class and the remedy:
            // the corruption-looking «invalid state of database» burned three debugging
            // rounds before the classpath was checked.
            throw new io.github.xdstorage.exceptions.XdStorageClasspathException("the class '" + name
                    + "' is not on the caller's classpath"
                    + " — the base declares it (MODEL.yaml); open with the application's entity classes "
                    + "on the classpath", unknown);
        }
        if (!(foreignClassesAllowed || isTrusted(name, cl) || isEngineOwned(name)
                || isPrimitiveOrSimpleSpelling(name) || isJdkContainer(cl))) {
            throw new io.github.xdstorage.exceptions.XdStorageTrustBoundaryException("TRUST BOUNDARY: the data file"
                    + " references the class '" + name + "' which is NOT declared in this storage —"
                    + " opening a folder created by another application would instantiate attacker-named"
                    + " classes. Register/open the owning application's storage first, or explicitly allow"
                    + " foreign classes (XdStorageClassMetadataRegistry.setForeignClassesAllowed(true) / the"
                    + " allowForeignClasses config) if you own this folder.");
        }
        trustEmbeddedTypesOf(cl);
        return cl;
    }

    /**
     * TRUSTBDY2 (docs/tasks/2.2.0/61, finding 4): the JDK CONTAINER allowance — by TYPE,
     * not by a name list. A token resolving to a JDK {@code Collection}/{@code Map} is
     * the storage's own container vocabulary: every format reads it (the XML's 12-name
     * list refused {@code Collections$SingletonList} while YAML read it). The JDK
     * non-containers (java.lang.StringBuilder and friends) stay gated.
     *
     * @param cl the resolved class, may be {@code null}
     * @return {@code true} when the class is a JDK Collection/Map
     */
    private static boolean isJdkContainer(final Class<?> cl) {
        if (cl == null) {
            return false;
        }
        final String n = cl.getName();
        if (!(n.startsWith("java.") || n.startsWith("javax."))) {
            return false;
        }
        return java.util.Collection.class.isAssignableFrom(cl) || java.util.Map.class.isAssignableFrom(cl);
    }

    /**
     * TRUSTBDY: the types an application class EMBEDS are trusted with it — the closure
     * of its instance fields' declared types, generics included: the field class itself
     * (a value object, an enum), the element/value/key classes of a collection or a map
     * field at any nesting depth, the array component. THE SOURCE is the class's OWN
     * metadata, i.e. the application's code resolved through its class loader — never a
     * name read from the data file. The attacker gains nothing: every type here is a
     * type the application's own entity declares, reachable only through a class that
     * already passed the gate.
     *
     * <p>The names join as EXACT FQCNs (no simple-name suffix match). Not covered: a
     * runtime SUBTYPE of the declared field type (a field declared as {@code Object}, an
     * interface or an abstract class) — its name is not in the closure and still needs
     * the foreign-classes allowance.</p>
     *
     * <p>The walk is plain reflection over the class hierarchy: no registration, no
     * introspection of the embedded classes by the registry — only their names are
     * needed. Under {@link #REGISTRY_LOCK} so that the closure of one class is complete
     * before another thread passes the marker.</p>
     *
     * @param cl the class the gate just resolved
     */
    private static void trustEmbeddedTypesOf(final Class<?> cl) {
        if (!isApplicationClass(cl) || EMBEDDED_TYPES_WALKED.contains(cl)) {
            return;   // the JDK value types, the engine's own classes, the completed walks: lock-free
        }
        REGISTRY_LOCK.lock();
        try {
            if (EMBEDDED_TYPES_WALKED.contains(cl)) {
                return;   // completed by another thread while this one waited for the lock
            }
            // the class's own exact name joins first: a self-referencing or a parent/child
            // field then stops on the repeated name, and every class is walked once
            trustedClasses.add(cl.getName());
            for (Class<?> c = cl; c != null && c != Object.class; c = c.getSuperclass()) {
                for (final Field field : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers())) {
                        trustGenericType(field.getGenericType());
                    }
                }
            }
            EMBEDDED_TYPES_WALKED.add(cl);   // AFTER the closure: see the field comment
        } finally {
            REGISTRY_LOCK.unlock();
        }
    }

    /** TRUSTBDY: every class a field's declared generic type names — {@code Class},
     * {@code ParameterizedType} arguments at any depth, generic array components,
     * wildcard bounds. */
    private static void trustGenericType(final Type type) {
        if (type instanceof Class) {
            trustEmbeddedType((Class<?>) type);
        } else if (type instanceof ParameterizedType) {
            final ParameterizedType parameterized = (ParameterizedType) type;
            trustGenericType(parameterized.getRawType());
            for (final Type argument : parameterized.getActualTypeArguments()) {
                trustGenericType(argument);
            }
        } else if (type instanceof GenericArrayType) {
            trustGenericType(((GenericArrayType) type).getGenericComponentType());
        } else if (type instanceof WildcardType) {
            final WildcardType wildcard = (WildcardType) type;
            for (final Type bound : wildcard.getUpperBounds()) {
                trustGenericType(bound);
            }
            for (final Type bound : wildcard.getLowerBounds()) {
                trustGenericType(bound);
            }
        }
    }

    private static void trustEmbeddedType(final Class<?> type) {
        if (!isApplicationClass(type)) {
            return;
        }
        // the name is added BEFORE the recursion: a concurrent reader of the same record
        // finds it the moment this thread has reached it. The first insertion alone
        // recurses — a diamond or a parent/child cycle stops on the repeated name.
        if (trustedClasses.add(type.getName())) {
            trustEmbeddedTypesOf(type);
        }
    }

    /** TRUSTBDY: an APPLICATION class — neither the engine's own nor a JDK value or
     * container type; the only kind whose embedded types are walked. */
    private static boolean isApplicationClass(final Class<?> cl) {
        final String name = cl.getName();
        return !cl.isPrimitive() && !cl.isArray() && !isEngineOwned(name) && !isPrimitiveOrSimpleSpelling(name)
                && !name.startsWith("java.") && !name.startsWith("javax.") && !name.startsWith("jdk.");
    }

    /**
     * TRUSTBDY: the trust refusal inside a failure's cause chain — the signal for the
     * layer that hands the security decision to the caller without the damage wording.
     *
     * @param failure the failure (its causes are walked to a bounded depth)
     * @return the refusal, or {@code null} when the chain carries none
     */
    public static io.github.xdstorage.exceptions.XdStorageTrustBoundaryException trustRefusalIn(
            final Throwable failure) {
        int depth = 0;
        for (Throwable cause = failure; cause != null && depth < 32; cause = cause.getCause()) {
            if (cause instanceof io.github.xdstorage.exceptions.XdStorageTrustBoundaryException) {
                return (io.github.xdstorage.exceptions.XdStorageTrustBoundaryException) cause;
            }
            depth++;
        }
        return null;
    }
    // ========================= end of TRUSTBDY gate =========================

    /**
     * Best-effort resolver: the registry first, then TCCL, then the caller's loader.
     *
     * @param name the fully-qualified binary class name to resolve
     * @return the resolved {@link Class}, or {@code null} when no registered or loadable class matches
     */
    /**
     * DATACLI 83 (docs/tasks/2.2.0/83): the snapshot of the classes the registry
     * carries — the MODEL.yaml generation's input. A defensive copy: the caller sees a
     * stable set while the registry keeps accepting registrations.
     *
     * @return the unmodifiable set of the registered classes
     */
    public static java.util.Set<Class<?>> registeredClasses() {
        return java.util.Collections.unmodifiableSet(new java.util.HashSet<>(classesInfo.keySet()));
    }

    /**
     * The best-effort resolver: the registry first (the LAST-REGISTERED-WINS per name),
     * then the thread-context loader, then the caller's loader. {@code null} when no
     * registered or loadable class matches — the callers decide the refusal.
     *
     * @param name the fully-qualified binary class name to look up
     * @return the resolved {@link Class}, or {@code null} when nothing matches
     */
    public static Class<?> findLoadedClassByName(final String name) {
        if (name == null) {
            return null;
        }
        // BUG-B (docs/tasks/2.1.0/16): LAST-REGISTERED-WINS per name. Two live generations
        // of one FQCN (an application upgrade) both land in classesInfo, and the old
        // keySet scan answered whichever instance the hash iteration hit first — the
        // reopened storage then materialized records of a FOREIGN generation
        // ("object is not an instance of declaring class"). The newest registration is
        // the application's current live generation and must always win.
        final Class<?> latest = latestByName.get(name);
        if (latest != null) {
            return latest;
        }
        for (final Class<?> cl : classesInfo.keySet()) {
            if (cl.getName().equals(name)) {
                return cl;
            }
        }
        try {
            return Class.forName(name, false, Thread.currentThread().getContextClassLoader());
        } catch (final Throwable ignored) {
        }
        try {
            return Class.forName(name);
        } catch (final Throwable ignored) {
        }
        return null;
    }

    /**
     * Returns the cached metadata for the class, building it on first use: policy, id-index
     * information, id field, scanned fields, search indexes and the autosave cascade fields.
     *
     * @param cl the entity class (a generated wrapper class is resolved to its entity)
     * @return the metadata, shared JVM-wide for the class
     */
    public static XdStorageClassInfo getClassInfo(Class<?> cl) {
        cl = XdStorageObjectUtils.getEntityClass(cl);
        XdStorageClassInfo info = classesInfo.get(cl);
        if (info != null) return info;

        REGISTRY_LOCK.lock();
        try {
            info = classesInfo.get(cl);
            if (info != null) return info;

            final XdStorageClassInfo newInfo = new XdStorageClassInfo();
            newInfo.setClazz(cl);
            newInfo.setPolicy(getClassPolicy(cl));
            setIndexInformation(newInfo, cl);
            newInfo.setIdField(getClassIdField(cl));

            final Map<String, XdStorageObjectField> fields = XdStorageReflectionFieldScanner.scanFields(cl);
            newInfo.setFields(fields);
            newInfo.setIndexes(XdStorageClassIndexBuilder.buildIndexes(cl, fields));
            // AUTOSAVE (docs/tasks/2.1.0/22): collect the @XdStorageAutoSave annotated fields
            // (inherited included — the scanner walks superclasses) into the class info
            for (final XdStorageObjectField field : fields.values()) {
                if (XdStorageAutoSaveFieldInfo.isAutoSaveField(field.field)) {
                    newInfo.addAutoSaveField(XdStorageAutoSaveFieldInfo.of(field));
                }
            }
            // collection full test search fields (47 FTS: the flag = set for the
            // annotated String fields AND the String collections — the flag alone decides)
            Map<String, XdStorageObjectField> ftsFields = new LinkedHashMap<>();
            fields.forEach((key, value) -> {
                if (value.getFieldInfo().isFullTestSearch()) {
                    ftsFields.put(key, value);
                }
            });
            newInfo.setFtsFields(ftsFields);

            // 53 MACHINEOBJ (docs/tasks/2.3.0/53): the machine-object flag — the
            // engine-internal machinery classes (the FTS catalogue, ...) opt out of
            // the cascade and the FK enforcement; the wrapper is resolved to the
            // entity above, so the annotation is read from the ENTITY class
            newInfo.setMachineObject(cl.isAnnotationPresent(XdStorageMachineObject.class));

            // 47 FTS: the LOUD registration refusal for the annotated-but-unsupported
            // shapes — the raw-field scan, independent of the reflection scanner's
            // silent per-field catches (a swallowed refusal = the silent exclusion =
            // the field believed indexed, the searches answered from the others)
            validateFullTextShapes(cl);

            classesInfo.put(cl, newInfo);
            // TRUSTBDY/AGELIFE-57 (docs/tasks/2.2.0/57): the application NAMED this class
            // through the public API — it vouches for its own object graph. The entity
            // types REACHABLE through the persisted fields become trusted (the
            // named-closure trust): a folder's own nested entities used to refuse the
            // strict posture because their spellings entered neither the data-directory
            // names (the top-level classes only) nor the structure stems. The hook sits
            // INSIDE the metadata build, which the resource construction fetches BEFORE
            // any base parse — the closure is trusted by the time a record's nested
            // spelling resolves.
            registerNamedClosure(cl);
            latestByName.put(cl.getName(), cl);
            return newInfo;
        } finally {
            REGISTRY_LOCK.unlock();
        }
    }

    /**
     * TRUSTBDY/AGELIFE-57: the NAMED-CLOSURE trust. Collects every entity type reachable
     * from the named class through its persisted fields (the collection and map element
     * types included; the {@code @XdStorageParentObject} back-links make the graph mutual
     * and terminate on the visited set) and adds the names to the trust union. The walk
     * scans the FIELD DECLARATIONS only — nothing is instantiated, and a shape the
     * scanner cannot read contributes nothing.
     *
     * @param root the class the application named through the public API
     */
    private static void registerNamedClosure(final Class<?> root) {
        final java.util.Set<String> names = new java.util.HashSet<>();
        collectNamedClosure(root, new java.util.HashSet<Class<?>>(), names);
        addTrustedClasses(names);
        // TRUSTBDY2: deliberately NOT marking EMBEDDED_TYPES_WALKED here — that marker
        // means "the COMPLETE embedded closure (the value objects and the enums
        // included) is trusted", and only the post-gate embedded-types walk owns it.
        // This walk skips the enums by design and its names join the EXACT tier, which
        // needs no marker. Marking here would short-circuit the complete walk (the
        // pr-135 probe scenario: the enum behind the generics refused).
    }

    /**
     * The closure walk: the class itself plus everything its persisted fields reference.
     * Skips the non-entity shapes (the primitives, the arrays, the enums, the JDK and
     * engine-owned packages, the simple spellings) — trusting them changes nothing (they
     * resolve anyway) and only pollutes the union.
     *
     * @param cl      the class being visited
     * @param visited the cycle guard (the classes already walked)
     * @param out     the collected trust names
     */
    private static void collectNamedClosure(final Class<?> cl, final java.util.Set<Class<?>> visited,
                                            final java.util.Set<String> out) {
        if (cl == null || cl.isPrimitive() || cl.isArray() || cl.isEnum() || !visited.add(cl)) {
            return;
        }
        final String name = cl.getName();
        if (name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.")
                || name.startsWith("sun.") || name.startsWith("io.github.xdstorage.")
                || SIMPLE_SPELLINGS.contains(name)
                || SIMPLE_SPELLINGS.contains(name.substring(name.lastIndexOf('.') + 1))) {
            return;
        }
        out.add(name);
        final Map<String, XdStorageObjectField> fields;
        try {
            fields = XdStorageReflectionFieldScanner.scanFields(cl);
        } catch (final Throwable scanFailure) {
            // a non-entity shape in the graph — nothing to collect from it
            return;
        }
        for (final XdStorageObjectField field : fields.values()) {
            final XdStorageObjectFieldInfo info = field.getFieldInfo();
            if (info == null) {
                continue;
            }
            collectNamedClosure(info.getClazz(), visited, out);
            collectNamedClosure(info.getValueClass(), visited, out);
            collectNamedClosure(info.getMapKeyClass(), visited, out);
        }
    }

    /**
     * Resolves the storage policy of a class: the {@code @XdStorageObjectPolicy} annotation on
     * the class itself or the nearest superclass carrying one, defaulting to the embedded
     * {@code StoreWithParentObject}; primitives are always embedded.
     *
     * @param cl the class to resolve (may be an {@code @XdStorageObjectId}-less type)
     * @return the policy in effect, never {@code null}
     */
    public static XdStoragePolicy getClassPolicy(final Class<?> cl) {
        if (cl.isPrimitive()) return XdStoragePolicy.StoreWithParentObject;
        XdStoragePolicy policy = null;
        for (Class<?> clazz = cl; !clazz.equals(Object.class); clazz = clazz.getSuperclass()) {
            if (clazz.isAnnotationPresent(XdStorageObjectPolicy.class)) {
                policy = clazz.getAnnotation(XdStorageObjectPolicy.class).policy();
                break;
            }
        }
        return policy != null ? policy : XdStoragePolicy.StoreWithParentObject;
    }

    /**
     * Locates the {@code @XdStorageObjectId}-annotated field of the class (superclass hierarchy
     * included, wrappers unwrapped) and binds it with its getter and setter. Wrapper classes are
     * resolved to their entity class first; any reflective failure yields {@code null}.
     *
     * @param cl the class to inspect
     * @return the id field accessor, or {@code null} when the class has no id field
     */
    public static XdStorageObjectIdField getClassIdField(final Class<?> cl) {
        if (IXdStorageUnmodifiableWrapper.class.isAssignableFrom(cl)) {
            return getClassIdField(XdStorageObjectUtils.getWrappedClass(cl));
        }
        try {
            for (Class<?> clazz = cl; !clazz.equals(Object.class); clazz = clazz.getSuperclass()) {
                for (final Field field : clazz.getDeclaredFields()) {
                    if (field.isAnnotationPresent(XdStorageObjectId.class)) {
                        final String name = field.getName();
                        final String suffix = name.substring(0, 1).toUpperCase() + name.substring(1);
                        final Method getter = cl.getMethod("get" + suffix);
                        final Method setter = cl.getMethod("set" + suffix, getter.getReturnType());
                        return new XdStorageObjectIdField(field, setter, getter, buildFieldInfo(field, getter));
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Scans the class's persistence fields fresh from reflection (superclass hierarchy
     * included); no registry caching on this path.
     *
     * @param cl the class to scan
     * @return the fields by field name, possibly empty
     */
    public static Map<String, XdStorageObjectField> getClassFields(final Class<?> cl) {
        return XdStorageReflectionFieldScanner.scanFields(cl);
    }

    /**
     * Derives the shape information of one field from the declared types: array, collection or
     * map flag, and — for parameterized declarations read through the getter's generic return
     * type — the map key class and the element/value class.
     *
     * @param field the reflection field
     * @param getter the field's getter, the source of the generic parameter types
     * @return the immutable shape descriptor
     */
    public static XdStorageObjectFieldInfo buildFieldInfo(final Field field, final Method getter) {
        Class<?> fieldClass = field.getType(), mapKeyClass = null, valueClass;
        boolean isArray = false, isCollection = false, isMap = false;

        if (fieldClass.isArray()) {
            isArray = true;
            valueClass = fieldClass.getComponentType();
        } else if (Collection.class.isAssignableFrom(fieldClass)) {
            isCollection = true;
            // PROPTEST (docs/tasks/2.2.0/03): a nested generic element (List<List<String>>,
            // List<Map<String,String>>) carries a ParameterizedType, not a Class — the raw
            // (Class) cast threw and the scanner's silent catch DROPPED the whole field from
            // persistence (a silent data loss; the mirror Map branch below already handled
            // it correctly).
            final Object elementArg = ((ParameterizedType) getter.getGenericReturnType()).getActualTypeArguments()[0];
            valueClass = elementArg instanceof ParameterizedType
                    ? (Class<?>) ((ParameterizedType) elementArg).getRawType()
                    : (Class<?>) elementArg;
        } else if (Map.class.isAssignableFrom(fieldClass)) {
            isMap = true;
            Object p = ((ParameterizedType) getter.getGenericReturnType()).getActualTypeArguments()[0];
            mapKeyClass = p instanceof ParameterizedType ? ((Class<?>)((ParameterizedType)p).getRawType()) : (Class<?
                    >)p;
            p = ((ParameterizedType) getter.getGenericReturnType()).getActualTypeArguments()[1];
            valueClass = p instanceof ParameterizedType ? ((Class<?>)((ParameterizedType)p).getRawType()) : (Class<?>)p;
        } else {
            valueClass = fieldClass;
        }

        // 47 FTS (2026-12-17): the annotation marks the String fields AND the String
        // collections — the maintainer's spec «строка или коллекция строк» (the tags
        // field = the prime case); the element must be String. The previous check ran
        // BEFORE the shape resolution and silently excluded every collection.
        final boolean isFullTextSearch = field.isAnnotationPresent(XdStorageFullTextSearchField.class)
                && (fieldClass == String.class
                || (isCollection && valueClass == String.class));
        final XdStorageFullTextSearchField ftsAnnotation =
                field.getAnnotation(XdStorageFullTextSearchField.class);
        final String ftsIndexName = isFullTextSearch ? ftsAnnotation.index() : null;

        final XdStorageObjectFieldInfo info = new XdStorageObjectFieldInfo(
                fieldClass, isArray, isCollection, isMap, mapKeyClass, valueClass, isFullTextSearch, ftsIndexName
        );
        // 74 FTSCALE L1: the indexed-prefix limit rides to the manager with the
        // field metadata
        if (isFullTextSearch) {
            info.setFtsMaxChars(ftsAnnotation.maxChars());
        }
        // 82 BLOB: the blob routing flag + the lazy mode
        if (field.isAnnotationPresent(io.github.xdstorage.annotations.XdStorageBlob.class)) {
            info.setBlob(true);
            info.setBlobLazy(field.getAnnotation(io.github.xdstorage.annotations.XdStorageBlob.class).lazy());
        }
        // 86 VECTOR: the semantic-search dimensions — the vector bytes ride the
        // blob routing (the same side files, the hash in the YAML)
        if (field.isAnnotationPresent(io.github.xdstorage.annotations.XdStorageVector.class)) {
            final int dims = field.getAnnotation(io.github.xdstorage.annotations.XdStorageVector.class)
                    .dimensions();
            if (dims <= 0) {
                throw new IllegalStateException("86 VECTOR: the @XdStorageVector dimensions must be positive on "
                        + field.getDeclaringClass().getName() + "." + field.getName());
            }
            info.setVectorDimensions(dims);
            info.setBlob(true);   // the vectors ride the blob store
        }
        return info;
    }

    /** 47 FTS: the annotated field shapes must be the String or the String-element
     *  collection — anything else refuses the class registration loudly. */
    private static void validateFullTextShapes(final Class<?> cl) {
        for (Class<?> c = cl; !c.equals(Object.class); c = c.getSuperclass()) {
            for (final java.lang.reflect.Field raw : c.getDeclaredFields()) {
                if (!raw.isAnnotationPresent(XdStorageFullTextSearchField.class)) {
                    continue;
                }
                final Class<?> t = raw.getType();
                boolean supported = t == String.class;
                if (!supported && java.util.Collection.class.isAssignableFrom(t)
                        && raw.getGenericType() instanceof java.lang.reflect.ParameterizedType) {
                    final java.lang.reflect.Type element =
                            ((java.lang.reflect.ParameterizedType) raw.getGenericType()).getActualTypeArguments()[0];
                    supported = element == String.class;
                }
                if (!supported) {
                    throw new IllegalArgumentException(
                            "47 FTS: @XdStorageFullTextSearchField supports the String fields and the"
                                    + " String-element collections only — the field '" + raw.getName()
                                    + "' of " + cl.getName() + " is " + raw.getGenericType());
                }
            }
        }
    }

    private static void setIndexInformation(final XdStorageClassInfo info, final Class<?> cl) {
        if (cl.isPrimitive()) { info.setIndexType(XdStorageIndexType.Hash); info.setIndexFillingValue(500); return; }
        for (Class<?> sc = cl; !sc.equals(Object.class); sc = sc.getSuperclass()) {
            if (sc.isAnnotationPresent(XdStorageObjectIdIndexType.class)) {
                final XdStorageObjectIdIndexType a = sc.getAnnotation(XdStorageObjectIdIndexType.class);
                info.setIndexType(a.indexType());
                info.setIndexFillingValue(a.t());
                return;
            }
        }
        info.setIndexType(XdStorageIndexType.Hash); info.setIndexFillingValue(500);
    }
}
