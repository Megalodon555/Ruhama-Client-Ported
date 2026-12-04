package bleach.a32k.fabric;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class StashLog {
    private final Path log;
    private final Set<Long> visited = new HashSet<>();
    private final ArrayDeque<ChunkPos> pending = new ArrayDeque<>();
    private ChunkPos reference;
    private ChunkPos lastCenter;

    StashLog(Path directory) {
        log = directory.resolve("stashfinder.log");
    }

    void reference(int x, int z) {
        reference = new ChunkPos(x >> 4, z >> 4);
    }

    Module module() {
        Module module = new Module("StashFinder", Module.Category.MISC, "Logs loaded storage clusters while you explore");
        Module.Option chests = module.toggle("Chest Log", true, 6);
        Module.Option shulkers = module.toggle("Shulker Log", true, 4);
        Module.Option signs = module.toggle("Sign Log", false, 7);
        Module.Option minimum = module.number("Min Chest", 20, 1, 50, 1, 9);
        return module.onReset(() -> {
            visited.clear();
            pending.clear();
            lastCenter = null;
        }).tickEvery(5, client -> {
            ChunkPos center = client.player.chunkPosition();
            if (!center.equals(lastCenter) || pending.isEmpty()) {
                lastCenter = center;
                pending.clear();
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        ChunkPos pos = new ChunkPos(center.x + x, center.z + z);
                        if (!visited.contains(pos.toLong())) pending.add(pos);
                    }
                }
            }
            List<String> findings = new ArrayList<>();
            for (int i = 0; i < 3 && !pending.isEmpty(); i++) {
                ChunkPos pos = pending.remove();
                LevelChunk chunk = client.level.getChunkSource().getChunk(pos.x, pos.z, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                String found = describe(client.level, chunk, chests.on() ? minimum.integer() : Integer.MAX_VALUE,
                    shulkers.on(), signs.on());
                if (found != null && visited.add(pos.toLong())) findings.add(found);
            }
            if (!findings.isEmpty()) append(client, findings);
        });
    }

    private String describe(ClientLevel world, LevelChunk chunk, int minChests, boolean reportShulkers, boolean reportSigns) {
        int chests = 0;
        int shulkers = 0;
        int signs = 0;
        for (var entity : chunk.getBlockEntities().values()) {
            BlockEntityType<?> type = entity.getType();
            if (type == BlockEntityType.CHEST || type == BlockEntityType.TRAPPED_CHEST) chests++;
            if (type == BlockEntityType.SHULKER_BOX) shulkers++;
            if (type == BlockEntityType.SIGN || type == BlockEntityType.HANGING_SIGN) signs++;
        }
        if (chests < minChests && (!reportShulkers || shulkers == 0) && (!reportSigns || signs == 0)) return null;
        ChunkPos pos = chunk.getPos();
        return world.dimension().identifier() + " chunk [" + pos.x + ", " + pos.z + "]"
            + (reference == null ? "" : " offset [" + (pos.x - reference.x) + ", " + (pos.z - reference.z) + "]")
            + " — chests: " + chests + ", shulkers: " + shulkers + ", signs: " + signs;
    }

    private void append(Minecraft client, List<String> findings) {
        try {
            Files.createDirectories(log.getParent());
            Files.write(log, findings, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            for (String finding : findings) RuhamaClient.message(client, "Logged " + finding);
        } catch (IOException error) {
            RuhamaClient.LOGGER.warn("Could not save stash findings", error);
            RuhamaClient.message(client, "Could not write stashfinder.log.");
        }
    }
}
