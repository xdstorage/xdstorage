package io.github.xdstorage.entities;

/**
 * The directed relation vocabulary. The importer's default = RELATES_TO (the
 * honest extraction cannot guess); BLOCKS/SUPERSEDES/IMPLES land by the
 * explicit rules (the «MOVED from» pattern) or the manual edges. Evolves only
 * by the explicit edits — the conventions note carries the list.
 */
public enum LinkKind {
    BLOCKS, RELATES_TO, SUPERSEDES, IMPLEMENTS
}
