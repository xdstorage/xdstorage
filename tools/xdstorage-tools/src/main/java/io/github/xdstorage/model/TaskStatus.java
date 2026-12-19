package io.github.xdstorage.model;

/** The task lifecycle (the seekable enum beside the free statusNote).
 *
 *  <p>THE MODEL'S OWN ENUM (2026-12-19, the entities-package retirement): the
 *  KB model no longer borrows the legacy entities.TaskStatus — the model owns
 *  its vocabulary. WIP = the in-flight state between OPEN and DONE (additive;
 *  the stored records hold the name strings — the old records deserialize
 *  fine). */
public enum TaskStatus {
    OPEN, WIP, DONE, ARCHIVED
}
