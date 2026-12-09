package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TemplateRegistry.StructureTemplate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

public final class StructuralSanitizer {

    public record SanitizationResult(boolean valid, String reason, List<PlacedBlock> safeBlocks) {
        public static SanitizationResult reject(String reason) {
            return new SanitizationResult(false, reason, List.of());
        }

        public static SanitizationResult accept(List<PlacedBlock> safeBlocks) {
            return new SanitizationResult(true, "OK", List.copyOf(safeBlocks));
        }
    }

    private StructuralSanitizer() {}

    public static SanitizationResult sanitize(ServerLevel level, BlockPos origin, StructureTemplate template) {
        if (level == null || origin == null || template == null) {
            return SanitizationResult.reject("Missing level, origin, or template.");
        }

        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();

        if (origin.getY() <= minY || origin.getY() + template.height() >= maxY) {
            return SanitizationResult.reject("Template exceeds world vertical build limits.");
        }

        List<PlacedBlock> filtered = new ArrayList<>(template.blocks().size());
        for (PlacedBlock entry : template.blocks()) {
            BlockPos targetPos = origin.offset(entry.relativePos());
            if (!level.isInWorldBounds(targetPos)) {
                return SanitizationResult.reject("Target position out of world bounds at " + targetPos.toShortString());
            }

            BlockState state = entry.state();
            if (state.isAir() || state.is(Blocks.BEDROCK) || state.is(Blocks.BARRIER) || state.is(Blocks.STRUCTURE_VOID)) {
                continue;
            }

            filtered.add(new PlacedBlock(entry.relativePos(), state));
        }

        if (filtered.isEmpty()) {
            return SanitizationResult.reject("Template contains no placeable blocks after sanitization.");
        }

        return SanitizationResult.accept(filtered);
    }
}