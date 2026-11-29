package com.typeomega.qa.perf.factory;

import java.util.Locale;

/**
 * Factory benchmark scale profiles and target proportions:
 * 55% standalone single-blocks, 15% chained single-blocks, 3% multiblocks,
 * 10% power generation/storage/transformers, and 17% logistics (AE2, pipes, covers).
 */
public enum FactoryProfile {

    SMALL("small", 1000, 550, 150, 30, 100, 170),
    REFERENCE("reference", 5000, 2750, 750, 150, 500, 850),
    STRESS("stress", 15000, 8250, 2250, 450, 1500, 2550);

    private final String id;
    private final int totalUnits;
    private final int singleBlockCount;
    private final int chainedCount;
    private final int multiblockCount;
    private final int powerCount;
    private final int logisticsCount;

    FactoryProfile(String id, int totalUnits, int singleBlockCount, int chainedCount, int multiblockCount,
                   int powerCount, int logisticsCount) {
        this.id = id;
        this.totalUnits = totalUnits;
        this.singleBlockCount = singleBlockCount;
        this.chainedCount = chainedCount;
        this.multiblockCount = multiblockCount;
        this.powerCount = powerCount;
        this.logisticsCount = logisticsCount;
    }

    public String id() {
        return id;
    }

    public int totalUnits() {
        return totalUnits;
    }

    public int singleBlockCount() {
        return singleBlockCount;
    }

    public int chainedCount() {
        return chainedCount;
    }

    public int multiblockCount() {
        return multiblockCount;
    }

    public int powerCount() {
        return powerCount;
    }

    public int logisticsCount() {
        return logisticsCount;
    }

    public static FactoryProfile parse(String name) {
        String norm = name.toLowerCase(Locale.ROOT);
        for (FactoryProfile profile : values()) {
            if (profile.id.equals(norm)) return profile;
        }
        return null;
    }
}
