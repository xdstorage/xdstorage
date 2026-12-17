package io.github.xdstorage.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 53 MACHINEOBJ (docs/tasks/2.3.0/53): marks a class as the engine-internal
 * MACHINERY, not the user object graph. A machine class opts out of the
 * user-graph enforcement machinery:
 * <ul>
 *   <li>the AutoSave cascade does not descend from it (its own {@code
 *       @XdStorageAutoSave} fields are never walked) nor into it (a cascade
 *       never upserts a machine child);</li>
 *   <li>the FK registry does not register its relations (no FK pairs, no FK
 *       B-trees) and the FK engine skips its objects;</li>
 *   <li>the trust/named-closure behaviour stays as-is — the machinery is
 *       always trusted.</li>
 * </ul>
 * Motivation (the measured 52-minutes-of-CPU in overlayForeignKeyReads on
 * the FTS v2 probe): every update() of an engine-objects graph node dragged
 * the cascade into the FK overlay diff per node. The FTS case itself is
 * dissolved by the v2.1 one-document catalogue; this flag is the general
 * structural remedy for the CLASS of problems. Machine objects are persisted
 * by explicit saves (the engine machinery owns their lifecycle) — the
 * cascade skipping them is the contract, not a loss.
 */
@Target(value = ElementType.TYPE)
@Retention(value = RetentionPolicy.RUNTIME)
public @interface XdStorageMachineObject {
}