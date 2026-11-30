package com.typeomega.qa.perf.factory;

import com.gregtechceu.gtceu.api.GTValues;
import com.gregtechceu.gtceu.api.machine.MachineDefinition;
import com.gregtechceu.gtceu.api.machine.MultiblockMachineDefinition;
import com.gregtechceu.gtceu.api.registry.GTRegistries;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Picks the multiblocks the benchmark factory may place: GTCEu, GTNA and TypeOmegaCore controllers with a real
 * recipe, a buildable shape no wider than {@link #MAX_SIDE} and no special setup (fuel, research, cleanroom...).
 */
final class MultiblockCandidates {

    static final int MAX_SIDE = 17;

    private static final List<String> PRIORITY_IDS = List.of(
            "gtceu:electric_blast_furnace", "gtceu:distillation_tower", "gtceu:large_chemical_reactor",
            "gtceu:pyrolyse_oven", "gtceu:cracker", "gtceu:vacuum_freezer", "gtceu:multi_smelter",
            "gtceu:large_maceration_tower", "gtceu:large_assembler", "gtceu:large_mixer", "gtceu:large_centrifuge",
            "gtceu:large_electrolyzer", "gtceu:large_wiremill", "gtceu:large_material_press",
            "gtceu:large_chemical_bath", "gtceu:large_autoclave", "gtceu:large_extruder", "gtceu:large_cutter",
            "gtceu:large_solidifier", "gtceu:large_arc_smelter", "gtceu:large_brewer", "gtceu:large_extractor",
            "gtceu:large_distillery", "gtna:large_pyrolyse_oven", "gtna:cracker_hub", "gtna:mega_brewer",
            "gtna:reaction_furnace", "gtna:desulfurizer", "gtna:mega_wiremill", "gtna:extreme_compressor",
            "gtna:giant_electrochemical_workstation", "gtna:high_energy_laser_lathe", "gtna:crystal_builder",
            "gtna:giant_sintering_array", "typeomega:large_furnace", "typeomega:ore_processing_plant",
            "typeomega:processing_plus", "typeomega:assembling_plus", "typeomega:separating_plus",
            "typeomega:mixing_plus");

    static List<MultiblockMachineDefinition> collect(RecipeCatalog catalog) {
        Set<MultiblockMachineDefinition> ordered = new LinkedHashSet<>();
        for (String id : PRIORITY_IDS) {
            if (GTRegistries.MACHINES.get(new ResourceLocation(id)) instanceof MultiblockMachineDefinition def &&
                    isEligible(def, catalog)) {
                ordered.add(def);
            }
        }
        List<MultiblockMachineDefinition> rest = new ArrayList<>();
        for (MachineDefinition def : GTRegistries.MACHINES) {
            if (def instanceof MultiblockMachineDefinition multi && isEligible(multi, catalog)) {
                rest.add(multi);
            }
        }
        rest.sort(Comparator.comparing(d -> d.getId().toString()));
        ordered.addAll(rest);
        return new ArrayList<>(ordered);
    }

    private static boolean isEligible(MultiblockMachineDefinition def, RecipeCatalog catalog) {
        String ns = def.getId().getNamespace();
        String path = def.getId().getPath();
        if (!"gtceu".equals(ns) && !"gtna".equals(ns) && !"typeomega".equals(ns)) return false;
        for (String bad : List.of("boiler", "turbine", "combustion", "cleanroom", "transformer", "substation", "miner",
                "drill", "pump", "tank", "monitor", "coke_oven", "primitive", "charcoal", "rocket", "dyson", "elevator",
                "harmony", "godforge", "matrix", "fusion", "assembly_line", "multi_smelter", "generator_array",
                "bec_diode", "blaze_blast_furnace", "brick_kiln", "cold_ice_freezer", "evaporation", "fishing_ground",
                "incubator", "flotation", "slaughterhouse", "isa_mill", "universal_factory", "vacuum_drying",
                "duration_tester", "data_bank", "data_center", "network_switch", "research_station", "pcb_factory",
                "transcendent_plasma")) {
            if (path.contains(bad)) return false;
        }
        var shapes = def.getMatchingShapes();
        if (shapes.isEmpty()) return false;
        var blocks = shapes.get(0).getBlocks();
        if (blocks.length > MAX_SIDE || blocks[0].length > MAX_SIDE || blocks[0][0].length > MAX_SIDE) return false;
        return !catalog.specsForMultiblock(def, GTValues.ZPM, 5400).isEmpty();
    }

    private MultiblockCandidates() {}
}
