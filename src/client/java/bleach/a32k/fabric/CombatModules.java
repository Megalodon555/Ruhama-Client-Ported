package bleach.a32k.fabric;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

import static bleach.a32k.fabric.InteractionTools.*;

final class CombatModules {
    private final Module dispenser = combat("DispenserAura", "Blocks or mines nearby visible dispensers");
    private final Module.Option dispenserMode = dispenser.mode("Mode", 0, "Block", "Mine");
    private final Module hopper = combat("HopperNuker", "Mines visible hoppers within normal reach");
    private final Module.Option hopperRange = hopper.number("Range", 4, 1, 5, .25, -1);

    void register(List<Module> modules) {
        Module aura = combat("Aura", "Attacks visible, reachable players with vanilla attacks");
        Module.Option weapon = aura.toggle("WeaponFilter", true, 0);
        Module.Option cooldown = aura.toggle("Attack cooldown", true, 1);
        Module.Option range = aura.number("Range", 4.5, 1, 6, .25, 4);
        Module.Option cps = aura.number("CPS", 8, 1, 20, 1, 5);
        long[] lastHit = {0};
        modules.add(aura.onReset(() -> lastHit[0] = 0).tickEvery(1, client -> {
            var held = client.player.getMainHandItem();
            if ((weapon.on() && !held.is(ItemTags.SWORDS) && !held.is(ItemTags.AXES))
                || (cooldown.on() && client.player.getAttackStrengthScale(.5f) < 1)
                || System.nanoTime() - lastHit[0] < 1_000_000_000L / cps.integer()) return;
            Player target = nearest(client, Player.class, range.value(),
                player -> !player.isSpectator() && attackable(client, player));
            if (target != null) {
                attack(client, target);
                lastHit[0] = System.nanoTime();
            }
        }));

        modules.add(crystal(false));
        modules.add(crystal(true));
        modules.add(bedAura());
        modules.add(autoLog());
        modules.add(surround());
        modules.add(obsidianTrap());
        modules.add(holeFiller());
        modules.add(dispenser.tickEvery(4, client -> {
            if (dispenserMode.integer() != 0) return;
            for (BlockPos pos : blocksNear(client, client.player.blockPosition(), 4, 3, state -> state.is(Blocks.DISPENSER))) {
                if (visibleFace(client, pos) != null
                    && place(client, pos.relative(client.level.getBlockState(pos).getValue(DispenserBlock.FACING)),
                        Items.OBSIDIAN, true, true)) return;
            }
        }));
        modules.add(hopper);

        Module shulker = combat("ShulkerAura", "Opens a visible shulker when you press Use");
        modules.add(shulker.tickEvery(4, client -> {
            if (!client.options.keyUse.isDown()) return;
            for (BlockPos pos : blocksNear(client, client.player.blockPosition(), 4, 3, InteractionTools::shulker)) {
                if (interact(client, visibleFace(client, pos))) return;
            }
        }));
    }

    private static Module crystal(boolean alternate) {
        Module module = combat(alternate ? "CrystalAura2" : "CrystalAura", alternate
            ? "Places crystals near targets and breaks reachable ones while respecting attack cooldown"
            : "Places and breaks visible, reachable end crystals near targets");
        Module.Option autoSwitch = module.toggle("AutoSwitch", true, 0);
        Module.Option players = module.toggle("Players", true, 1);
        Module.Option mobs = module.toggle("Mobs", false, 2);
        Module.Option animals = module.toggle("Animals", false, 3);
        Module.Option placing = module.toggle("Place", true, 4);
        Module.Option breaking = module.toggle("Explode", true, alternate ? 5 : -1);
        Module.Option always = alternate ? null : module.toggle("AlwaysPlace", false, 5);
        Module.Option placeRange = module.number("Place range", 4.5, 1, 6, .25, alternate ? 11 : 6);
        Module.Option hitRange = module.number("Hit range", 4.5, 1, 6, .25, alternate ? 11 : 7);
        Module.Option delay = module.number("Place delay (ms)", alternate ? 125 : 50, 50, 1000, 25, alternate ? -1 : 8);
        long[] nextPlace = {0};
        return module.onReset(() -> nextPlace[0] = 0).tickEvery(2, client -> {
            LivingEntity target = nearest(client, LivingEntity.class, placeRange.value() + 2,
                entity -> targetType(entity, players.on(), mobs.on(), animals.on()) && client.player.hasLineOfSight(entity));
            boolean noTargetNeeded = always != null && always.on();
            if (target == null && !noTargetNeeded) return;
            if (breaking.on() && (!alternate || client.player.getAttackStrengthScale(.5f) >= 1)) {
                EndCrystal crystal = nearest(client, EndCrystal.class, hitRange.value(), entity -> attackable(client, entity)
                    && (target == null || entity.distanceToSqr(target) <= 16));
                if (crystal != null) {
                    attack(client, crystal);
                    return;
                }
            }
            if (!placing.on() || System.nanoTime() < nextPlace[0]) return;
            BlockPos center = target == null ? client.player.blockPosition() : target.blockPosition();
            for (BlockPos base : blocksNear(client, center, 2, 2,
                state -> state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK))) {
                if (base.distToCenterSqr(client.player.position()) > placeRange.value() * placeRange.value()) continue;
                BlockPos above = base.above();
                if (!client.level.getBlockState(above).isAir() || !client.level.getBlockState(above.above()).isAir()
                    || !client.level.getEntities(null, new AABB(above).expandTowards(0, 1, 0)).isEmpty()) continue;
                BlockHitResult hit = visibleFace(client, base, Direction.UP);
                if (hit != null && useOn(client, hit, stack -> stack.is(Items.END_CRYSTAL), autoSwitch.on(), true)) {
                    nextPlace[0] = System.nanoTime() + delay.integer() * 1_000_000L;
                    return;
                }
            }
        });
    }

    private static Module bedAura() {
        Module module = combat("BedAura", "Uses beds near targets where beds explode");
        Module.Option autoSwitch = module.toggle("AutoSwitch", true, 0);
        Module.Option players = module.toggle("Players", true, 1);
        Module.Option mobs = module.toggle("Mobs", false, 2);
        Module.Option animals = module.toggle("Animals", false, 3);
        Module.Option placing = module.toggle("Place", true, 4);
        Module.Option exploding = module.toggle("Explode", true, 5);
        Module.Option range = module.number("Range", 4.25, 1, 6, .25, 11);
        return module.tickEvery(4, client -> {
            LivingEntity target = nearest(client, LivingEntity.class, range.value(),
                entity -> targetType(entity, players.on(), mobs.on(), animals.on()) && client.player.hasLineOfSight(entity));
            if (target == null) return;
            BlockPos center = target.blockPosition();
            if (exploding.on()) {
                for (BlockPos bed : blocksNear(client, center, 2, 1, state -> state.getBlock() instanceof BedBlock)) {
                    if (client.level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, bed).explodes()
                        && interact(client, visibleFace(client, bed))) return;
                }
            }
            if (!placing.on()) return;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos foot = center.relative(side);
                BlockPos head = foot.relative(client.player.getDirection());
                if (client.level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, head).explodes()
                    && client.level.getBlockState(head).canBeReplaced()
                    && client.level.getEntities((Entity) null, new AABB(head), Entity::isPickable).isEmpty()
                    && place(client, foot, InteractionTools::bed, autoSwitch.on(), true)) return;
            }
        });
    }

    private static Module autoLog() {
        Module module = combat("AutoLog", "Disconnects once a selected health or nearby-threat rule triggers");
        Module.Option health = module.toggle("Health", true, 0);
        Module.Option threshold = module.number("Health threshold", 5, 1, 20, 1, 1);
        Module.Option totems = module.toggle("Totems", false, 2);
        Module.Option totemCount = module.number("Totem threshold", 0, 0, 6, 1, 3);
        Module.Option crystal = module.mode("Crystal", 4, "None", "Near", "Near+No Totem", "Near+Health");
        Module.Option crystalRange = module.number("Crystal range", 4, 1, 8, .25, 5);
        Module.Option nearby = module.toggle("Nearby player", false, 6);
        Module.Option playerRange = module.number("Player range", 20, 1, 100, 1, 7);
        return module.tickEvery(4, client -> {
            int count = client.player.getInventory().countItem(Items.TOTEM_OF_UNDYING);
            boolean low = client.player.getHealth() <= threshold.value();
            boolean crystalThreat = switch (crystal.integer()) {
                case 1 -> true;
                case 2 -> count == 0;
                case 3 -> low;
                default -> false;
            };
            if ((health.on() && low) || (totems.on() && count <= totemCount.integer())
                || (crystalThreat && nearest(client, EndCrystal.class, crystalRange.value(), entity -> true) != null)
                || (nearby.on() && nearest(client, Player.class, playerRange.value(), player -> !player.isSpectator()) != null)) {
                module.setEnabled(false);
                client.disconnectFromWorld(Component.literal("Ruhama AutoLog"));
            }
        });
    }

    private static Module surround() {
        Module module = combat("Surround", "Builds an obsidian ring around your current block");
        Module.Option mode = module.mode("Footprint", 0, "1x1", "2x2", "Smart");
        Module.Option switchBack = module.toggle("Switch Back", true, 1);
        Module.Option high = module.toggle("2 High", false, 2);
        return module.tickEvery(2, client -> {
            BlockPos origin = client.player.blockPosition();
            List<BlockPos> footprint = new ArrayList<>();
            footprint.add(origin);
            if (mode.integer() == 1) {
                int x = client.player.getX() - origin.getX() < .5 ? -1 : 1;
                int z = client.player.getZ() - origin.getZ() < .5 ? -1 : 1;
                footprint.add(origin.offset(x, 0, 0));
                footprint.add(origin.offset(0, 0, z));
                footprint.add(origin.offset(x, 0, z));
            } else if (mode.integer() == 2) {
                for (BlockPos pos : BlockPos.betweenClosed(
                    BlockPos.containing(client.player.getBoundingBox().minX, origin.getY(), client.player.getBoundingBox().minZ),
                    BlockPos.containing(client.player.getBoundingBox().maxX - .001, origin.getY(), client.player.getBoundingBox().maxZ - .001))) {
                    if (!footprint.contains(pos)) footprint.add(pos.immutable());
                }
            }
            for (BlockPos block : footprint) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos pos = block.relative(side);
                    if (footprint.contains(pos)) continue;
                    if (place(client, pos, Items.OBSIDIAN, true, switchBack.on())
                        || (high.on() && place(client, pos.above(), Items.OBSIDIAN, true, switchBack.on()))) return;
                }
            }
        });
    }

    private static Module obsidianTrap() {
        Module module = combat("ObsidianTrap", "Places obsidian around a visible nearby player");
        Module.Option range = module.number("Range", 4, 1, 5, .25, -1);
        return module.tickEvery(3, client -> {
            Player target = nearest(client, Player.class, range.value(),
                player -> !player.isSpectator() && client.player.hasLineOfSight(player));
            if (target == null) return;
            BlockPos base = target.blockPosition();
            for (int height = 0; height <= 1; height++) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if (place(client, base.above(height).relative(side), Items.OBSIDIAN, true, true)) return;
                }
            }
        });
    }

    private static Module holeFiller() {
        Module module = combat("HoleFiller", "Fills nearby obsidian and bedrock holes with obsidian");
        Module.Option radius = module.number("Radius", 3, 1, 5, 1, 0);
        Module.Option range = module.number("Range", 5, 1, 10, .25, 1);
        return module.tickEvery(4, client -> {
            BlockPos center = client.player.blockPosition();
            for (BlockPos pos : blocksNear(client, center, radius.integer(), 2, state -> state.isAir())) {
                if (pos.distToCenterSqr(client.player.position()) <= range.value() * range.value() && hole(client, pos)
                    && place(client, pos, Items.OBSIDIAN, true, true)) return;
            }
        });
    }

    boolean continueMining(Minecraft client) {
        if (client.screen != null || client.level == null || client.player == null || client.gameMode == null
            || !client.player.isAlive() || client.player.isSpectator() || client.player.isUsingItem()
            || client.options.keyAttack.isDown()) return false;
        if (hopper.enabled && mineNearest(client, hopperRange.value(), Blocks.HOPPER)) return true;
        return dispenser.enabled && dispenserMode.integer() == 1 && mineNearest(client, 4, Blocks.DISPENSER);
    }

    private static boolean mineNearest(Minecraft client, double range, Block block) {
        for (BlockPos pos : blocksNear(client, client.player.blockPosition(), (int) Math.ceil(range), 3,
            state -> state.is(block))) {
            if (pos.distToCenterSqr(client.player.position()) > range * range) continue;
            BlockHitResult hit = visibleFace(client, pos);
            if (hit != null) {
                if (client.gameMode.continueDestroyBlock(pos, hit.getDirection())) client.player.swing(InteractionHand.MAIN_HAND);
                return true;
            }
        }
        return false;
    }

    private static Module combat(String name, String description) {
        return new Module(name, Module.Category.COMBAT, description);
    }
}
