package io.github.xdstorage.entities;

/** The task lifecycle (the seekable enum beside the free statusNote). */
/** WIP added 2026-12-19 (the KB model round): the in-flight state between OPEN
 *  and DONE — additive, the stored records hold the old names. */
public enum TaskStatus {
    OPEN, WIP, DONE, ARCHIVED
}
