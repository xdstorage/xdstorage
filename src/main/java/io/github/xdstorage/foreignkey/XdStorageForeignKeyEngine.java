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

package io.github.xdstorage.foreignkey;

import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.observing.IXdStorageIdObservableWrapper;
import io.github.xdstorage.observing.XdStorageObserverService;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.utils.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;

/**
 * The foreign-key engine implementation: routes object changes through the declared
 * income relations (the child's {@code @XdStorageParentObject}) and outcome relations
 * (the parent's {@code @XdStorageAutoSave}), registering/dissolving FK pairs and arming
 * the commit waiters, and closes the staged pair write-set at commit/rollback.
 */
public class XdStorageForeignKeyEngine implements IXdStorageForeignKeyEngine {

    private static final Logger log = LoggerFactory.getLogger(XdStorageForeignKeyEngine.class);

    private final boolean enabled;
    private final XdStorageForeignKeyResourcesManager foreignKeyResourcesManager;
    private final XdStorageForeignKeyRegistry foreignKeyRegistry;

    /**
     * Creates the engine.
     *
     * @param foreignKeyResourcesManager the FK resources manager owning the per-relation
     *        FK resources and the shared pair write-set
     * @param foreignKeyRegistry the relation registry providing each class's income and
     *        outcome relations
     * @param enabled whether foreign-key processing is enabled (when off, every engine
     *        operation is a no-op)
     */
    public XdStorageForeignKeyEngine(XdStorageForeignKeyResourcesManager foreignKeyResourcesManager,
                                     XdStorageForeignKeyRegistry foreignKeyRegistry, boolean enabled) {
        this.enabled = enabled;
        this.foreignKeyResourcesManager = foreignKeyResourcesManager;
        this.foreignKeyRegistry = foreignKeyRegistry;
    }

    /**
     * Access to the engine's resources manager — needed by shutdown cleanup.
     *
     * @return the FK resources manager owning the FK resources and the shared write-set
     */
    public XdStorageForeignKeyResourcesManager getForeignKeyResourcesManager() {
        return foreignKeyResourcesManager;
    }

    /**
     * FNKEY POINT 6 (docs/analysis/FOREIGN_KEYS.md §4): the 2PC commit
     * protocol calls this after every entity record is permanent — the staged pair
     * write-set is promoted to PERFORM and released (its tree effects were already
     * applied at operation time INSIDE the trees' own infrastructure 2PC contour, and are
     * made permanent by this same transaction's commit; see
     * XdStorageForeignKeyResource.registerForeignKey for the contour analysis).
     */
    @Override
    public void commitAllFxPairs(final XdStorageTransaction transaction) throws XdStorageException {
        if (!enabled) return;
        foreignKeyResourcesManager.getForeignKeyCache().commitAllFxPairs(transaction);
    }

    @Override
    public void releaseFxPairs(final XdStorageTransaction transaction) {
        if (!enabled) return;
        foreignKeyResourcesManager.getForeignKeyCache().release(transaction);
    }

    @Override
    public void process(Object object, XdStorageForeignKeyObjectChangeType type, XdStorageTransaction transaction)
            throws XdStorageException {

        if (!enabled) return;

        XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());

        // 53 MACHINEOBJ (docs/tasks/2.3.0/53): the machine object's lifecycle =
        // the explicit saves; the FK enforcement skips it (the relations are not
        // registered anyway — the registry skip is the primary gate, this one is
        // the defense in depth for the re-entrant/legacy shapes)
        if (clInfo.isMachineObject()) return;

        Collection<XdStorageForeignKeyRelation> incomeRelations = foreignKeyRegistry.getIncomeRelations(clInfo);
        if (!incomeRelations.isEmpty()) {
            processIncomeRelations(clInfo, object, type, incomeRelations, transaction);
        }

        Collection<XdStorageForeignKeyRelation> outcomeRelations = foreignKeyRegistry.getOutcomeRelations(clInfo);
        if (!outcomeRelations.isEmpty()) {
            processOutcomeRelations(clInfo, object, type, outcomeRelations, transaction);
        }
    }

    private void processIncomeRelations(XdStorageClassInfo clInfo, Object object, XdStorageForeignKeyObjectChangeType
            type,
                                        Collection<XdStorageForeignKeyRelation> incomeRelations, XdStorageTransaction
                                                transaction)
            throws XdStorageException {

        Comparable<?> childObjectId = clInfo.getIdField().get(object);
        if (type == XdStorageForeignKeyObjectChangeType.INSERT) {
            if (childObjectId == null) {
                for (XdStorageForeignKeyRelation relation : incomeRelations) {
                    if (relation.isReverseRelation()) {
                        IXdStorageForeignKeyResource resource = foreignKeyResourcesManager.lockForeignKeyResource(
                                relation.getClassFrom(), relation.getClassTo(), relation.getField(), transaction
                        );

                        IXdStorageIdObservableWrapper observableObject = XdStorageObserverService
                                .getObservableWrapper(object);
                        resource.insert((Comparable<?>) null, observableObject, transaction);
                    }
                }
            } else {
                // FNKEY: a child INSERTED with an id under a parent-anchored relation
                // DECLARES the (parent, child) pair. The parent's save in this transaction
                // must make the pair registerable: when the child's parent reference
                // carries an id the pair registers immediately; when the parent is not
                // saved yet the deferred parent-id waiter registers it when the id lands —
                // and if it never lands, the phase-1 insert-waiter check vetoes (the
                // "save a child without saving its parent" pin).
                for (XdStorageForeignKeyRelation relation : incomeRelations) {
                    if (!relation.isReverseRelation() && relation.isParentAnchored()) {
                        IXdStorageForeignKeyResource resource = foreignKeyResourcesManager.lockForeignKeyResource(
                                relation.getClassFrom(), relation.getClassTo(), relation.getField(), transaction
                        );
                        final Object parentReference = findParentReference(clInfo, object, relation.getClassFrom());
                        if (parentReference != null) {
                            final Comparable<?> parentObjectId = relation.getClassFrom().getIdField()
                                    .get(parentReference);
                            if (parentObjectId != null && !resource.readByChildObjectId(childObjectId, transaction)
                                    .contains(parentObjectId)) {
                                resource.insert(parentObjectId, childObjectId, transaction);
                            } else if (parentObjectId != null) {
                                // the pair is already registered (a re-save of an existing child)
                            } else {
                                IXdStorageIdObservableWrapper observableParent =
                                        XdStorageObserverService.getObservableWrapper(parentReference);
                                resource.insert(observableParent, childObjectId, transaction);
                            }
                        }
                    }
                }
            }
        } else if (type == XdStorageForeignKeyObjectChangeType.UPDATE) {
            // do nothing — a child update dissolves no pairs on its own. The pair
            // bookkeeping for child updates is owned by the PARENT-update diff (it
            // registers the waitForChildDelete expectation resolved by THIS child's own
            // commit event) and by the parent's commit-time reference check. Registering
            // a parent-update waiter here cannot work: the cascade rewrite hands this
            // engine a stored-state clone whose parent reference is null, so "the child
            // still references the parent" is undecidable here, and a waiter registered
            // for a still-referenced child never resolves (the parent's update event
            // never reports the reference removed) — the commit dead-locks on the veto.
        } else if (type == XdStorageForeignKeyObjectChangeType.DELETE) {
            if (childObjectId != null) {
                for (XdStorageForeignKeyRelation relation : incomeRelations) {
                    if (!relation.isReverseRelation()) {
                        IXdStorageForeignKeyResource resource = foreignKeyResourcesManager.lockForeignKeyResource(
                                relation.getClassFrom(), relation.getClassTo(), relation.getField(), transaction
                        );

                        final Collection<Object> parentIdsRaw =
                                resource.readByChildObjectId(childObjectId, transaction);
                        final java.util.Collection<Comparable<?>> parentIds = new java.util.ArrayList<>();
                        for (final Object pidRaw : parentIdsRaw) {
                            parentIds.add((Comparable<?>) pidRaw);
                        }
                        // 70 FKDEL: THE ORPHAN VETO FOR THE ALREADY-REGISTERED PAIR —
                        // the child-alone delete with the pair registered at the save
                        // arms the parent-delete waiter: the commit REFUSES unless the
                        // parent deletes too (the legal both-delete), the orphan
                        // creation is impossible. The early return left the delete
                        // unguarded (the silent orphan — the live finding).
                        for (final Comparable<?> liveParentId : parentIds) {
                            // 70 FKDEL: THE PARENT-DELETE WAITER per live pair — the
                            // commit REFUSES unless the parent deletes too (the legal
                            // both-delete resolves the waiter; the orphan creation is
                            // impossible). DETERMINISTIC (the pair liveness decides).
                            ((XdStorageForeignKeyResource) resource).armParentDeleteWaiter(
                                    liveParentId, childObjectId, transaction);
                        }
                        for (Object parentObjectId : parentIds) {
                            // TMEFIX 82 E7 (the follow-up the soak caught): a CHILD-ANCHORED
                            // declaration whose child has MOVED ON is stale — the child's current
                            // reference names another parent (or none: the move-to-none edit, which
                            // the UPDATE walk must skip because a null reference is ambiguous with
                            // the cascade rewrite's stored-state clone). Arming the parent-delete
                            // waiter for a stale declaration arms an unresolvable one (nothing will
                            // touch that child in this transaction) and vetoes the commit — proven
                            // by the task-manager soak («Not all foreign keys are deleted», the
                            // Task#parent registry, the project deleted after its tasks edited
                            // away). The declaration's truth is the child's CURRENT reference:
                            // stale → dissolve here (the self-heal); live → the waiter (the
                            // delete-referenced-project canon).
                            if (!relation.isParentAnchored()) {
                                final Object declaringChild = foreignKeyResourcesManager.getServices()
                                        .getStorage()
                                        .load(relation.getClassFrom().getClazz(), parentObjectId, transaction);
                                final Object currentRef = declaringChild != null
                                        ? relation.getField().get(declaringChild)
                                        : null;
                                final Comparable<?> currentRefId = currentRef != null
                                        ? relation.getClassTo().getIdField().get(currentRef)
                                        : null;
                                if (!childObjectId.equals(currentRefId)) {
                                    resource.unregisterForeignKey((Comparable<?>) parentObjectId, childObjectId,
                                            transaction);
                                    continue;
                                }
                            }
                            resource.delete(null, (Comparable<?>) parentObjectId, object, childObjectId, transaction);
                        }
                    }
                }
            } else {
                // do nothing - object was not inserted
            }
        } else {
            throw new XdStorageException("undefined change type " + type);
        }
    }

    /**
     * FNKEY: the child's parent-reference object (the {@code @XdStorageParentObject}
     * field typed as the relation's parent class). {@code null} when the child declares
     * no parent at all — no pair expectation.
     */
    private Object findParentReference(final XdStorageClassInfo childClInfo, final Object childObject,
                                       final XdStorageClassInfo parentClInfo) {
        final Object entity = XdStorageObjectUtils.getWrappedObjectOrSameObject(childObject);
        // AGELIFE-57 finding #3 (docs/tasks/2.2.0/57): a parent reference is a DIRECT
        // object reference. For a container field the info's valueClass is the ELEMENT
        // type — a self-typed (or any parent-element) collection matched the filters and
        // the COLLECTION went down the parent-reference path: the id-field read answered
        // «object is not an instance of declaring class», or — on the null-parent-id
        // branch — the raw ArrayList went into the observable-wrapper generation (the
        // uncompilable generic source). The containers are skipped in both filters.
        io.github.xdstorage.utils.XdStorageObjectField parentReferenceField =
                childClInfo.getFields().values().stream()
                        .filter(f -> isDirectReference(f) && f.isParent()
                                && f.getFieldInfo().getValueClass() == parentClInfo.getClazz())
                        .findFirst().orElse(null);
        if (parentReferenceField == null) {
            parentReferenceField = childClInfo.getFields().values().stream()
                    .filter(f -> isDirectReference(f)
                            && f.getFieldInfo().getValueClass() == parentClInfo.getClazz())
                    .findFirst().orElse(null);
        }
        if (parentReferenceField == null) {
            return null;
        }
        try {
            return parentReferenceField.get(entity);
        } catch (final Exception e) {
            return null;
        }
    }

    /**
     * AGELIFE-57 finding #3: {@code true} when the field carries a DIRECT object
     * reference (not a collection, a map or an array — for the containers the info's
     * {@code valueClass} names the ELEMENT type, which must never masquerade as a parent
     * reference).
     *
     * @param f the field to test
     * @return {@code true} when the field is a direct-reference shape
     */
    private static boolean isDirectReference(final io.github.xdstorage.utils.XdStorageObjectField f) {
        final io.github.xdstorage.utils.XdStorageObjectFieldInfo info = f.getFieldInfo();
        return info != null && !info.isCollection() && !info.isMap() && !info.isArray();
    }

    private void processOutcomeRelations(XdStorageClassInfo clInfo, Object object, XdStorageForeignKeyObjectChangeType
            type,
                                         Collection<XdStorageForeignKeyRelation> outcomeRelations, XdStorageTransaction
                                                 transaction)
            throws XdStorageException {

        if (type == XdStorageForeignKeyObjectChangeType.INSERT) {
            for (XdStorageForeignKeyRelation relation : outcomeRelations) {
                if (!relation.isReverseRelation()) {
                    XdStorageClassInfo clInfoTo = relation.getClassTo();
                    XdStorageObjectField clField = relation.getField();

                    Object objectByField = clField.get(object);
                    processInsertParentObjectWithChildren(clInfo, object, clInfoTo, clField, objectByField,
                            transaction);
                }
            }
        } else if (type == XdStorageForeignKeyObjectChangeType.UPDATE) {
            for (XdStorageForeignKeyRelation relation : outcomeRelations) {
                if (!relation.isReverseRelation() && relation.isParentAnchored()) {
                    XdStorageClassInfo clInfoTo = relation.getClassTo();
                    XdStorageObjectField clField = relation.getField();

                    processUpdateParentObjectWithChildren(clInfo, object, clInfoTo, clField, transaction);
                } else if (!relation.isReverseRelation()) {
                    // TMEFIX 82 E7: the child-anchored declaration (@XdStorageParentObject)
                    // follows the move. The stored declaration (childId → oldParentId) must
                    // rebuild when the child's direct update names a different parent — the
                    // diff walk below inserts the new declaration and the leftover loop
                    // dissolves the old one. The GUARDS (the same rules the income UPDATE
                    // documents): the cascade rewrite hands this engine a stored-state clone
                    // whose parent reference is NULL — undecidable, skipped; and a reference
                    // whose parent id has not landed yet (the child-first/unsaved-parent
                    // shape) has nothing to declare toward — the deferred machinery owns
                    // that pair until the parent's id lands, the diff walk must not touch it
                    // (it would stage an immediately-unresolvable pair and veto the commit).
                    final Object parentRef = relation.getField().get(object);
                    if (parentRef != null && relation.getClassTo().getIdField().get(parentRef) != null) {
                        processUpdateParentObjectWithChildren(clInfo, object, relation.getClassTo(),
                                relation.getField(), transaction);
                    }
                }
            }
        } else if (type == XdStorageForeignKeyObjectChangeType.DELETE) {
            Comparable<?> parentObjectId = clInfo.getIdField().get(object);
            for (XdStorageForeignKeyRelation relation : outcomeRelations) {
                if (!relation.isReverseRelation()) {
                    IXdStorageForeignKeyResource resource = foreignKeyResourcesManager.lockForeignKeyResource(
                            relation.getClassFrom(), relation.getClassTo(), relation.getField(), transaction
                    );

                    // FNKEY: snapshot child IDs BEFORE processing to avoid FK-tree-modification
                    // during iteration (which triggers B+Tree lock contention / retry budget exhaustion).
                    Collection<Object> childIds = new java.util.ArrayList<>(resource
                            .readByParentObjectId(parentObjectId, transaction));
                    // TMEFIX 82 E7: the two orientations delete differently.
                    // A PARENT-ANCHORED relation (the AutoSave ownership) deletes the owner:
                    // every live owned child must die with it — the DeleteParentAlone waiter
                    // arms and resolves on each child's delete event (or vetoes at phase 1).
                    // A CHILD-ANCHORED relation (the @XdStorageParentObject reference) deletes
                    // the REFERENCING object: its declarations die WITH it — the blind
                    // dissolve (the isParentAnchored canon: "child-anchored relations dissolve
                    // blindly"). Arming the ownership waiter here instead produced an
                    // unresolvable phantom (the waiter sits on the REFERENCED object's record,
                    // which the delete never touches): every child delete vetoed with «Not all
                    // foreign keys are deleted» — proven by the move-pin probe.
                    final boolean ownership = relation.isParentAnchored();
                    for (Object childObjectId : childIds) {
                        // FNKEY: skip children already deleted in this transaction.
                        // The FK-tree snapshot may include ids whose id-index entries were
                        // removed by a prior delete in the same tx. The seenKeysByTransaction
                        // cache is NEVER cleaned up on delete, so we check via the resource's
                        // childExists method which verifies against the actual id-index tree.
                        if (resource.childExists(parentObjectId, (Comparable<?>) childObjectId, transaction)) {
                            if (ownership) {
                                // MASSFILL: the parent-REMOVAL flow arms via the dedicated entry
                                // (DeleteParentAlone for a live referenced child; the purge's gone
                                // children dissolve) — the UPDATE-diff provenance pre-checks of
                                // delete() do not apply here.
                                resource.armChildDeleteWaiterForParentRemoval(object, parentObjectId,
                                        (Comparable<?>) childObjectId, transaction);
                            } else {
                                resource.unregisterForeignKey(parentObjectId, (Comparable<?>) childObjectId,
                                        transaction);
                            }
                        }
                    }
                }
            }
        } else {
            throw new XdStorageException("undefined change type " + type);
        }
    }

    private void processInsertParentObjectWithChildren(XdStorageClassInfo clInfo, Object childObject,
                                                       XdStorageClassInfo clInfoTo, XdStorageObjectField clField,
                                                       Object objectByField, XdStorageTransaction transaction)
            throws XdStorageException {

        XdStorageObjectFieldInfo fieldInfo = clField.getFieldInfo();
        if (fieldInfo.isArray()) {
            Object[] arrObjects = (Object[]) objectByField;
            if (arrObjects == null) return;
            for (Object parentObject : arrObjects) {
                processInsertParentObjectWithChildObject(clInfo, childObject, clInfoTo, clField, parentObject,
                        transaction);
            }
        } else if (fieldInfo.isCollection()) {
            Collection<?> collectionObjects = (Collection<?>) objectByField;
            if (collectionObjects == null) return;
            for (Object parentObject : collectionObjects) {
                processInsertParentObjectWithChildObject(clInfo, childObject, clInfoTo, clField, parentObject,
                        transaction);
            }
        } else if (fieldInfo.isMap()) {
            Map<?, Object> mapObjects = (Map<?, Object>) objectByField;
            if (mapObjects == null) return;
            for (Object parentObject : mapObjects.values()) {
                processInsertParentObjectWithChildObject(clInfo, childObject, clInfoTo, clField, parentObject,
                        transaction);
            }
        } else {
            processInsertParentObjectWithChildObject(clInfo, childObject, clInfoTo, clField, objectByField,
                    transaction);
        }
    }

    private void processInsertParentObjectWithChildObject(XdStorageClassInfo clInfo, Object childObject,
                                                          XdStorageClassInfo clInfoTo, XdStorageObjectField clField,
                                                          Object parentObject, XdStorageTransaction transaction)
            throws XdStorageException {

        if (parentObject == null) return;

        IXdStorageForeignKeyResource resource = foreignKeyResourcesManager.lockForeignKeyResource(
                clInfo, clInfoTo, clField, transaction
        );

        Comparable<?> childObjectId = clInfo.getIdField().get(childObject);
        XdStorageObjectIdField idField = clInfoTo.getIdField();
        if (idField == null) {
            throw new XdStorageException("the class of auto-save fields must have id-field, but " + clInfoTo.getClazz()
                    + " does not");
        }
        Comparable<?> parentObjectId = idField.get(parentObject);
        if (childObjectId != null) {
            if (parentObjectId != null) {
                resource.insert(childObjectId, parentObjectId, transaction);
            } else {
                // FNKEY deferred-parent (the outcome/declaration path): the parent is unsaved —
                // arm the pending-by-object mechanism DIRECTLY with the parent's OWN class info
                // (clInfoTo), NOT this resource's front class (clInfo = the child side): the
                // phase-1 state resolver reads the id with parentClassInfo's getter applied to
                // the held POJO — a cross-class getter throws IllegalArgumentException and the
                // pending never resolves. For a null-id parent the insert() overload's
                // isParentPersistedByObject discriminator is a no-op (null id → false), so the
                // direct registration is semantically identical. A never-saved parent still
                // honestly vetoes: the pending's id stays null → validatePendingFksViaCache.
                IXdStorageIdObservableWrapper observableParentObject = XdStorageObserverService
                        .getObservableWrapper(parentObject);
                resource.registerPendingFkByObjectToCache((XdStorageTransaction) transaction, clInfoTo,
                        observableParentObject, childObjectId);
            }
        } else {
            IXdStorageIdObservableWrapper observableParentObject = XdStorageObserverService
                    .getObservableWrapper(childObject);
            if (parentObjectId != null) {
                resource.insert(observableParentObject, parentObjectId, transaction);
            } else {
                IXdStorageIdObservableWrapper observableChildObject = XdStorageObserverService
                        .getObservableWrapper(parentObject);
                resource.insert(observableParentObject, observableChildObject, transaction);
            }
        }
    }

    /** Reads FK children from the parent's FK tree using the raw MVCC snapshot (no overlay).
     * Used for orphan detection: the parent was loaded from the FK tree's snapshot,
     * so comparing with the snapshot (not committed+overlay) avoids false positives
     * from children committed by other transactions between this parent's load and the read.
     * The difference between snapshot children and in-memory children = real orphans
     * (children removed from the parent's collection). */
    private Collection<?> readForeignKeyChildrenRaw(IXdStorageForeignKeyResource resource,
                                                    Comparable<?> parentObjectId, XdStorageTransaction transaction)
            throws XdStorageException {
        return resource.readByParentObjectIdRaw(parentObjectId, transaction);
    }

    private void processUpdateParentObjectWithChildren(XdStorageClassInfo clInfo, Object parentObject,
                                                       XdStorageClassInfo clInfoTo, XdStorageObjectField clField,
                                                       XdStorageTransaction transaction)
            throws XdStorageException {

        IXdStorageForeignKeyResource resource = foreignKeyResourcesManager.lockForeignKeyResource(
                clInfo, clInfoTo, clField, transaction
        );
        Comparable<?> parentObjectId = clInfo.getIdField().get(parentObject);
        Collection<?> childIds = new ArrayList<>(resource.readByParentObjectId(parentObjectId, transaction));

        XdStorageObjectIdField childIdField = clInfoTo.getIdField();

        XdStorageObjectFieldInfo fieldInfo = clField.getFieldInfo();
        if (fieldInfo.isArray()) {
            Object[] arrObjects = clField.get(parentObject);
            if (arrObjects != null) {
                for (Object childObject : arrObjects) {
                    processUpdateParentObjectWithChildObject(clInfo, parentObject, clInfoTo, clField, childObject,
                            childIds, resource, transaction);

                    Comparable<?> childId = childIdField.get(childObject);
                    if (childId != null) {
                        childIds.remove(childId);
                    }
                }
            }
        } else if (fieldInfo.isCollection()) {
            Collection<?> collectionObjects = clField.get(parentObject);
            if (collectionObjects != null) {
                for (Object childObject : collectionObjects) {
                    processUpdateParentObjectWithChildObject(clInfo, parentObject, clInfoTo, clField, childObject,
                            childIds, resource, transaction);

                    Comparable<?> childId = childIdField.get(childObject);
                    if (childId != null) {
                        childIds.remove(childId);
                    }
                }
            }
        } else if (fieldInfo.isMap()) {
            Map<?, Object> mapObjects = clField.get(parentObject);
            if (mapObjects != null) {
                for (Object childObject : mapObjects.values()) {
                    processUpdateParentObjectWithChildObject(clInfo, parentObject, clInfoTo, clField, childObject,
                            childIds, resource, transaction);

                    Comparable<?> childId = childIdField.get(childObject);
                    if (childId != null) {
                        childIds.remove(childId);
                    }
                }
            }
        } else {
            Object childObject = clField.get(parentObject);
            processUpdateParentObjectWithChildObject(clInfo, parentObject, clInfoTo, clField, childObject, childIds,
                    resource, transaction);

            if (childObject != null) {
                Comparable<?> childId = childIdField.get(childObject);
                if (childId != null) {
                    childIds.remove(childId);
                }
            }
        }

        for (Object childObjectId : childIds) {
            // FNKEY: only process orphaned children that actually exist.
            // The FK-tree snapshot may include ids whose id-index entries were
            // removed by a prior delete in the same tx (seenKeys cache stale).
            if (resource.childExists(parentObjectId, (Comparable<?>) childObjectId, transaction)) {
                // FK-4: removal from collection ≠ object delete. Dissolve the FK pair
                // (clean from B+tree) without arming a child-delete waiter. The child
                // is now an independent object — its FK pair with this parent is gone.
                // Idempotent: safe if the child is also deleted in this TX (the child
                // DELETE path will dissolve the pair too; unregisterForeignKey absorbs it).
                resource.unregisterForeignKey(parentObjectId, (Comparable<?>) childObjectId, transaction);
            }
        }
    }

    private void processUpdateParentObjectWithChildObject(XdStorageClassInfo clInfo, Object parentObject,
                                                          XdStorageClassInfo clInfoTo, XdStorageObjectField clField,
                                                          Object childObject, Collection<?> childIds,
                                                          IXdStorageForeignKeyResource resource, XdStorageTransaction
                                                                transaction)
            throws XdStorageException {

        if (childObject == null) return;

        Comparable<?> parentObjectId = clInfo.getIdField().get(parentObject);
        Comparable<?> childObjectId = clInfoTo.getIdField().get(childObject);
        if (childObjectId == null) {
            IXdStorageIdObservableWrapper observableChildObject = XdStorageObserverService
                    .getObservableWrapper(childObject);
            if (parentObjectId == null) {
                IXdStorageIdObservableWrapper observableParentObject = XdStorageObserverService
                        .getObservableWrapper(parentObject);
                resource.insert(observableParentObject, observableChildObject, transaction);
            } else {
                resource.insert(parentObjectId, observableChildObject, transaction);
            }
        } else if (parentObjectId != null) {
            if (!childIds.contains(childObjectId)) {
                resource.insert(parentObjectId, childObjectId, transaction);
            }
            childIds.remove(childObjectId);
        } else {
            IXdStorageIdObservableWrapper observableParentObject = XdStorageObserverService
                    .getObservableWrapper(parentObject);
            resource.insert(observableParentObject, childObjectId, transaction);
            childIds.remove(childObjectId);
        }
    }

}
