package bleach.a32k.fabric;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.StreamSupport;

final class InteractionTools {
    private InteractionTools() {}

    static <T extends Entity> T nearest(Minecraft client, Class<T> type, double range, Predicate<T> filter) {
        AABB volume = client.player.getBoundingBox().inflate(range);
        return client.level.getEntitiesOfClass(type, volume, entity -> entity != client.player && entity.isAlive()
            && client.player.distanceToSqr(entity) <= range * range && filter.test(entity)).stream()
            .min(Comparator.comparingDouble(client.player::distanceToSqr)).orElse(null);
    }

    static List<BlockPos> blocksNear(Minecraft client, BlockPos center, int horizontal, int vertical,
                                     Predicate<BlockState> filter) {
        return StreamSupport.stream(BlockPos.betweenClosed(center.offset(-horizontal, -vertical, -horizontal),
            center.offset(horizontal, vertical, horizontal)).spliterator(), false)
            .filter(client.level::hasChunkAt).filter(pos -> filter.test(client.level.getBlockState(pos)))
            .map(BlockPos::immutable).sorted(Comparator.comparingDouble(pos -> pos.distSqr(center))).toList();
    }

    static boolean targetType(LivingEntity entity, boolean players, boolean mobs, boolean animals) {
        return !entity.isSpectator() && ((players && entity instanceof Player)
            || (mobs && entity instanceof Monster) || (animals && entity instanceof Animal));
    }

    static boolean attackable(Minecraft client, Entity entity) {
        return entity.isPickable() && client.player.isWithinEntityInteractionRange(entity, 0)
            && client.player.hasLineOfSight(entity);
    }

    static void attack(Minecraft client, Entity entity) {
        client.gameMode.attack(client.player, entity);
        client.player.swing(InteractionHand.MAIN_HAND);
    }

    static boolean place(Minecraft client, BlockPos place, Item item, boolean select, boolean restore) {
        return place(client, place, stack -> stack.is(item), select, restore);
    }

    static boolean place(Minecraft client, BlockPos place, Predicate<ItemStack> item, boolean select, boolean restore) {
        if (!client.level.hasChunkAt(place) || !client.level.getBlockState(place).canBeReplaced()
            || !client.level.getWorldBorder().isWithinBounds(place)
            || !client.level.getEntities(client.player, new AABB(place), Entity::isPickable).isEmpty()
            || client.player.getBoundingBox().intersects(new AABB(place))) return false;
        for (Direction side : Direction.values()) {
            BlockPos neighbor = place.relative(side);
            if (!client.level.hasChunkAt(neighbor)) continue;
            BlockState state = client.level.getBlockState(neighbor);
            if (!state.isFaceSturdy(client.level, neighbor, side.getOpposite())
                || client.level.getBlockEntity(neighbor) != null) continue;
            BlockHitResult hit = visibleFace(client, neighbor, side.getOpposite());
            if (hit != null && useOn(client, hit, item, select, restore)) return true;
        }
        return false;
    }

    static BlockHitResult visibleFace(Minecraft client, BlockPos pos, Direction face) {
        if (!client.player.isWithinBlockInteractionRange(pos, 0)) return null;
        var shape = client.level.getBlockState(pos).getShape(client.level, pos, CollisionContext.of(client.player));
        if (shape.isEmpty()) return null;
        AABB bounds = shape.bounds().move(pos);
        Vec3 end = bounds.getCenter();
        double depth = switch (face.getAxis()) {
            case X -> bounds.getXsize();
            case Y -> bounds.getYsize();
            case Z -> bounds.getZsize();
        };
        end = end.relative(face, depth * .49);
        BlockHitResult hit = client.level.clip(new ClipContext(client.player.getEyePosition(), end,
            ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, client.player));
        if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) && hit.getDirection() == face) {
            return hit;
        }
        return null;
    }

    static BlockHitResult visibleFace(Minecraft client, BlockPos pos) {
        for (Direction face : Direction.values()) {
            BlockHitResult hit = visibleFace(client, pos, face);
            if (hit != null) return hit;
        }
        return null;
    }

    static boolean useOn(Minecraft client, BlockHitResult hit, Predicate<ItemStack> item, boolean select,
                         boolean restore) {
        int originalSlot = client.player.getInventory().getSelectedSlot();
        InteractionHand hand = select(client, item, select);
        if (hand == null) return false;
        try {
            if (client.gameMode.useItemOn(client.player, hand, hit).consumesAction()) {
                client.player.swing(hand);
                return true;
            }
            return false;
        } finally {
            if (restore) client.player.getInventory().setSelectedSlot(originalSlot);
        }
    }

    static boolean interact(Minecraft client, BlockHitResult hit) {
        if (hit == null || !client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit).consumesAction()) {
            return false;
        }
        client.player.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    static InteractionHand select(Minecraft client, Predicate<ItemStack> item, boolean select) {
        if (item.test(client.player.getMainHandItem())) return InteractionHand.MAIN_HAND;
        if (item.test(client.player.getOffhandItem())) return InteractionHand.OFF_HAND;
        if (!select) return null;
        int slot = InventoryTools.find(client, 0, 9, item);
        if (slot < 0) return null;
        client.player.getInventory().setSelectedSlot(slot);
        return InteractionHand.MAIN_HAND;
    }

    static boolean bed(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof BedBlock;
    }

    static boolean shulker(BlockState state) {
        return state.getBlock() instanceof ShulkerBoxBlock;
    }

    static boolean hole(Minecraft client, BlockPos pos) {
        if (!client.level.hasChunkAt(pos) || !client.level.getBlockState(pos).isAir()
            || !client.level.getBlockState(pos.above()).isAir() || !hardBlock(client.level.getBlockState(pos.below()))) {
            return false;
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos offset = pos.relative(side);
            if (!client.level.hasChunkAt(offset) || !hardBlock(client.level.getBlockState(offset))) return false;
        }
        return true;
    }

    private static boolean hardBlock(BlockState state) {
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK) || state.is(Blocks.CRYING_OBSIDIAN);
    }
}
