package io.github.xdstorage.model;

/**
 * You need to choose document type for document in knowledge base
 */
public enum DocumentType {
    /**
     * Analysis document
     */
    ANALYSIS,
    /**
     * Book
     */
    BOOK,
    /**
     * Proposal
     */
    PROPOSAL,
    /**
     * Solution design
     */
    DESIGN,
    /**
     * Guide: how to use it
     */
    GUIDE,
    /**
     * Statistic data: benchmarks, latency and so on
     */
    STATISTICS,
    /**
     * Some reccommendations
     */
    RECOMMENDATIONS,
    /**
     * Prompt fpr LLMs
     */
    PROMPT,
    /**
     * Different notes about anything
     */
    NOTE,
    /**
     * All other kinds of documents
     */
    OTHER
}
