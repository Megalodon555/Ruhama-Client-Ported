package bleach.a32k.fabric;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.List;

import static bleach.a32k.fabric.InteractionTools.place;
import static bleach.a32k.fabric.InteractionTools.select;
import static bleach.a32k.fabric.InteractionTools.useOn;
import static bleach.a32k.fabric.InteractionTools.visibleFace;

final class UtilityModules {
    private UtilityModules() {}

    static void register(List<Module> modules) {
        Module flight = new Module("ElytraFly", Module.Category.MISC, "Boosts elytra flight with vanilla fireworks");
        Module.Option interval = flight.number("Boost interval (s)", 2, .5, 6, .25, -1);
        Module.Option automatic = flight.toggle("Auto boost", false, -1);
        long[] nextBoost = {0};
        modules.add(flight.onReset(() -> nextBoost[0] = 0).tickEvery(2, client -> {
            long now = System.nanoTime();
            if (!client.player.isFallFlying() || (!automatic.on() && !client.options.keyJump.isDown())
                || now < nextBoost[0]) return;
            int slot = client.player.getInventory().getSelectedSlot();
            InteractionHand hand = select(client, item -> item.is(Items.FIREWORK_ROCKET), true);
            if (hand == null) return;
            try {
                if (client.gameMode.useItem(client.player, hand).consumesAction()) {
                    nextBoost[0] = now + (long) (interval.value() * 1_000_000_000L);
                    client.player.swing(hand);
                }
            } finally {
                client.player.getInventory().setSelectedSlot(slot);
            }
        }));
        modules.add(tree());
        modules.add(wither());
        modules.add(new Module("RuhamaOntop", Module.Category.MISC, "Adds a Ruhama suffix to your own chat messages"));
    }

    private static Module tree() {
        Module module = new Module("TreeAura", Module.Category.MISC, "Plants saplings on targeted soil; optional bone meal");
        Module.Option mode = module.mode("Mode", 0, "Once", "Repeat");
        Module.Option boneMeal = module.toggle("Bonemeal", true, 1);
        Module.Option square = module.toggle("2x2", false, 4);
        Module.Option delay = module.number("Delay", 10, 0, 40, 1, 5);
        BlockPos[] anchor = {null};
        int[] time = {0};
        boolean[] planted = {false};
        return module.onReset(() -> {
            anchor[0] = null;
            time[0] = 0;
            planted[0] = false;
        }).tickEvery(1, client -> {
            if (time[0]-- > 0) return;
            if (anchor[0] == null) {
                BlockPos lookedAt = targetedTop(client);
                if (lookedAt == null || !client.level.getBlockState(lookedAt.below()).is(BlockTags.DIRT)) return;
                anchor[0] = lookedAt;
            }
            BlockPos base = anchor[0];
            List<BlockPos> targets = square.on()
                ? List.of(base, base.east(), base.south(), base.east().south()) : List.of(base);
            if (planted[0] && targets.stream().noneMatch(pos -> client.level.getBlockState(pos).getBlock() instanceof SaplingBlock)) {
                if (mode.integer() == 0) module.setEnabled(false);
                else {
                    anchor[0] = null;
                    planted[0] = false;
                }
                return;
            }
            for (BlockPos pos : targets) {
                if (place(client, pos, item -> item.is(ItemTags.SAPLINGS), true, true)) {
                    planted[0] = true;
                    time[0] = Math.max(2, delay.integer());
                    return;
                }
            }
            if (!planted[0]) return;
            if (!boneMeal.on()) {
                if (mode.integer() == 0) module.setEnabled(false);
                return;
            }
            for (BlockPos pos : targets) {
                if (!(client.level.getBlockState(pos).getBlock() instanceof SaplingBlock)) continue;
                BlockHitResult hit = visibleFace(client, pos);
                if (hit != null && useOn(client, hit, item -> item.is(Items.BONE_MEAL), true, true)) {
                    time[0] = Math.max(2, delay.integer());
                    return;
                }
            }
        });
    }

    private static Module wither() {
        Module module = new Module("AutoWither", Module.Category.MISC, "Assembles a vanilla wither above the targeted block");
        BlockPos[] anchor = {null};
        Direction[] axis = {null};
        int[] stage = {0};
        return module.onReset(() -> {
            anchor[0] = null;
            axis[0] = null;
            stage[0] = 0;
        }).tickEvery(4, client -> {
            if (anchor[0] == null) {
                if (!client.options.keyShift.isDown()) return;
                BlockPos start = targetedTop(client);
                if (start == null) return;
                Direction side = client.player.getDirection().getClockWise();
                if (!client.level.getBlockState(start.relative(side)).isAir()
                    || !client.level.getBlockState(start.relative(side.getOpposite())).isAir()) return;
                anchor[0] = start;
                axis[0] = side;
            }
            BlockPos start = anchor[0];
            Direction side = axis[0];
            List<BlockPos> structure = List.of(start, start.above(), start.above().relative(side),
                start.above().relative(side.getOpposite()), start.above(2).relative(side),
                start.above(2).relative(side.getOpposite()), start.above(2));
            int step = stage[0];
            BlockPos pos = structure.get(step);
            var state = client.level.getBlockState(pos);
            if (step < 4) {
                if (state.is(Blocks.SOUL_SAND) || state.is(Blocks.SOUL_SOIL)) stage[0]++;
                else place(client, pos, stack -> stack.is(Items.SOUL_SAND) || stack.is(Items.SOUL_SOIL), true, true);
            } else if (state.is(Blocks.WITHER_SKELETON_SKULL)) {
                stage[0]++;
            } else {
                BlockHitResult hit = visibleFace(client, pos.below(), Direction.UP);
                if (hit != null && state.canBeReplaced()
                    && useOn(client, hit, stack -> stack.is(Items.WITHER_SKELETON_SKULL), true, true) && step == 6) {
                    stage[0]++;
                }
            }
            if (stage[0] >= structure.size()) {
                module.setEnabled(false);
                client.player.displayClientMessage(Component.literal("Ruhama: Wither structure finished."), false);
            }
        });
    }

    private static BlockPos targetedTop(Minecraft client) {
        if (client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
            && hit.getDirection() == Direction.UP) return hit.getBlockPos().above();
        return null;
    }
}
