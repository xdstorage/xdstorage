package io.github.xdstorage.model;

/** What an edge points at (the References bullets reach past the task set). */
/** SKILL added 2026-12-19: the skills carry slugs now (the SkillEntry handles),
 *  the edges reference them like any other target. */
public enum TargetKind {
    TASK, DOC, TEST, COMMIT, SKILL
}
