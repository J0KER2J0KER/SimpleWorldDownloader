package com.j0ker2j0ker.swd.client.download;

import com.mojang.serialization.DynamicOps;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.TagValueOutput;

final class ChunkNbtWriter {
    private ChunkNbtWriter() {}

    static CompoundTag createBaseChunkNbt(LevelChunk wc, DynamicOps<Tag> ops, int dataVersion) {
        ChunkPos pos = wc.getPos();
        CompoundTag chunk = new CompoundTag();
        chunk.putInt("DataVersion", dataVersion);
        chunk.putInt("xPos", pos.x());
        chunk.putInt("zPos", pos.z());
        chunk.putInt("yPos", wc.getMinSectionY());
        chunk.putString("status", "full");

        var registries = wc.getLevel().registryAccess();

        ListTag sections = new ListTag();
        LevelChunkSection[] sectionArray = wc.getSections();
        for (int secIndex = 0; secIndex < sectionArray.length; secIndex++) {
            LevelChunkSection section = sectionArray[secIndex];
            if (section == null) continue;

            CompoundTag sec = new CompoundTag();
            sec.putByte("Y", (byte) (secIndex + wc.getMinSectionY()));

            Strategy<BlockState> blockStrategy = Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY);

            var blockCodec = PalettedContainer.codecRW(
                    BlockState.CODEC,
                    blockStrategy,
                    Blocks.AIR.defaultBlockState()
            );

            blockCodec.encodeStart(ops, section.getStates())
                    .result().ifPresent(tag -> sec.put("block_states", tag));

            var biomeRegistry = registries.lookupOrThrow(Registries.BIOME);
            Strategy<Holder<Biome>> biomeStrategy = Strategy.createForBiomes(biomeRegistry.asHolderIdMap());

            var biomeCodec = PalettedContainer.codecRW(
                    Biome.CODEC,
                    biomeStrategy,
                    biomeRegistry.getOrThrow(Biomes.PLAINS)
            );

            biomeCodec.encodeStart(ops, (PalettedContainer<Holder<Biome>>) section.getBiomes())
                    .result().ifPresent(tag -> sec.put("biomes", tag));

            sections.add(sec);
        }
        chunk.put("sections", sections);

        return chunk;
    }

    static CompoundTag saveEntityToNbt(net.minecraft.world.entity.Entity entity) {
        try (var reporter = new net.minecraft.util.ProblemReporter.ScopedCollector(
                entity.problemPath(),
                com.mojang.logging.LogUtils.getLogger())) {

            TagValueOutput output = TagValueOutput.createWithContext(
                    reporter,
                    entity.level().registryAccess()
            );

            entity.save(output);

            return output.buildResult();
        }
    }
}
