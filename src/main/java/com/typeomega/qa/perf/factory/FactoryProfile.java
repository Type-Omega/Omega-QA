package com.typeomega.qa.perf.factory;

import java.util.Locale;

/**
 * Factory benchmark scale profiles and target proportions:
 * reference/stress: 40% standalone single-blocks, 15% chained single-blocks, 12% multiblocks (with parallel/thread
 * hatches), 16% power generation/storage/transformers, and 17% logistics (AE2, pipes, covers).
 */
// EN: reference and stress went from 3% to 12% multiblocks: a late-game base runs most of its output in multiblocks.
//     small keeps 3%: it is the GameTest smoke run, and with 120 multiblocks 1 run in 5 dipped under the 95% gate.
// PT: reference e stress passaram de 3% para 12% de multiblocos: uma base de late game produz a maior parte neles.
//     small fica com 3%: é a GameTest rápida, e com 120 multiblocos 1 rodada em 5 caiu abaixo do limite de 95%.
// ZH: reference 和 stress 的多方块从 3% 提高到 12%：后期基地的大部分产出来自多方块。
//     small 保持 3%：它是 GameTest 冒烟测试，120 个多方块时每 5 次中有 1 次低于 95% 门槛。
public enum FactoryProfile {

    SMALL("small", 1000, 550, 150, 30, 100, 170),
    REFERENCE("reference", 5000, 2000, 750, 600, 800, 850),
    STRESS("stress", 15000, 6000, 2250, 1800, 2400, 2550);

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
