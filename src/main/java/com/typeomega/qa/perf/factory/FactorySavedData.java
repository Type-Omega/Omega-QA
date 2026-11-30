package com.typeomega.qa.perf.factory;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/**
 * Persists the deterministic benchmark factory layout in world SavedData so copied worlds can be
 * validated cleanly after server restarts without relying on in-memory lists.
 */
public final class FactorySavedData extends SavedData {

    private static final String DATA_NAME = "omegaqa_bench_factory";

    public record MachineEntry(BlockPos pos, String category, String typeId) {}

    private String profile = "";
    private long seed;
    private BlockPos viewAnchor = new BlockPos(0, 145, -24);
    private int totalUnits;
    private int singleBlockCount;
    private int chainedCount;
    private int multiblockCount;
    private int powerCount;
    private int logisticsCount;
    private int ae2StoredTypes;
    private final List<MachineEntry> machines = new ArrayList<>();
    private final List<FactoryRefill.Template> templates = new ArrayList<>();

    public FactorySavedData() {}

    public static FactorySavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FactorySavedData::load, FactorySavedData::new, DATA_NAME);
    }

    public void reset(String profile, long seed, BlockPos viewAnchor) {
        this.profile = profile;
        this.seed = seed;
        this.viewAnchor = viewAnchor;
        this.totalUnits = 0;
        this.singleBlockCount = 0;
        this.chainedCount = 0;
        this.multiblockCount = 0;
        this.powerCount = 0;
        this.logisticsCount = 0;
        this.ae2StoredTypes = 0;
        this.machines.clear();
        this.templates.clear();
        setDirty();
    }

    public void addMachine(BlockPos pos, String category, String typeId) {
        machines.add(new MachineEntry(pos.immutable(), category, typeId));
        setDirty();
    }

    public void addTemplate(FactoryRefill.Template template) {
        templates.add(template);
        setDirty();
    }

    public List<FactoryRefill.Template> templates() {
        return templates;
    }

    public void setCounts(int singleBlock, int chained, int multiblock, int power, int logistics, int ae2StoredTypes) {
        this.singleBlockCount = singleBlock;
        this.chainedCount = chained;
        this.multiblockCount = multiblock;
        this.powerCount = power;
        this.logisticsCount = logistics;
        this.totalUnits = singleBlock + chained + multiblock + power + logistics;
        this.ae2StoredTypes = ae2StoredTypes;
        setDirty();
    }

    public String profile() {
        return profile;
    }

    public long seed() {
        return seed;
    }

    public BlockPos viewAnchor() {
        return viewAnchor;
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

    public int ae2StoredTypes() {
        return ae2StoredTypes;
    }

    public List<MachineEntry> machines() {
        return machines;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putString("profile", profile);
        tag.putLong("seed", seed);
        tag.putLong("viewAnchor", viewAnchor.asLong());
        tag.putInt("totalUnits", totalUnits);
        tag.putInt("singleBlockCount", singleBlockCount);
        tag.putInt("chainedCount", chainedCount);
        tag.putInt("multiblockCount", multiblockCount);
        tag.putInt("powerCount", powerCount);
        tag.putInt("logisticsCount", logisticsCount);
        tag.putInt("ae2StoredTypes", ae2StoredTypes);
        ListTag list = new ListTag();
        for (MachineEntry entry : machines) {
            CompoundTag item = new CompoundTag();
            item.putLong("pos", entry.pos().asLong());
            item.putString("cat", entry.category());
            item.putString("type", entry.typeId());
            list.add(item);
        }
        tag.put("machines", list);
        ListTag refill = new ListTag();
        for (FactoryRefill.Template t : templates) refill.add(FactoryRefill.save(t));
        tag.put("refill", refill);
        return tag;
    }

    private static FactorySavedData load(CompoundTag tag) {
        FactorySavedData data = new FactorySavedData();
        data.profile = tag.getString("profile");
        data.seed = tag.getLong("seed");
        data.viewAnchor = tag.contains("viewAnchor") ? BlockPos.of(tag.getLong("viewAnchor")) :
                new BlockPos(0, 145, -24);
        data.totalUnits = tag.getInt("totalUnits");
        data.singleBlockCount = tag.getInt("singleBlockCount");
        data.chainedCount = tag.getInt("chainedCount");
        data.multiblockCount = tag.getInt("multiblockCount");
        data.powerCount = tag.getInt("powerCount");
        data.logisticsCount = tag.getInt("logisticsCount");
        data.ae2StoredTypes = tag.getInt("ae2StoredTypes");
        ListTag list = tag.getList("machines", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag item = list.getCompound(i);
            data.machines.add(new MachineEntry(BlockPos.of(item.getLong("pos")), item.getString("cat"),
                    item.getString("type")));
        }
        ListTag refill = tag.getList("refill", Tag.TAG_COMPOUND);
        for (int i = 0; i < refill.size(); i++) data.templates.add(FactoryRefill.load(refill.getCompound(i)));
        return data;
    }
}
