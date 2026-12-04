package bleach.a32k.fabric;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShapeRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class VisualModules {
    private static final RenderStateDataKey<Frame> FRAME = RenderStateDataKey.create(() -> "ruhama:overlays");
    private final List<Module> modules;
    private final Module hud;
    private final Module welcome;
    private final Module radar;
    private final Module nbt;
    private final Module strength;
    private final Module pearl;
    private final Module holes;
    private final Module tunnels;
    private final Module hopper;
    private final Module lightning;
    private final Module.Option rainbowList;
    private final Module.Option listColor;
    private final Module.Option round;
    private final Module.Option welcomeShadow;
    private final Module.Option mobsOnly;
    private final Module.Option pearlRender;
    private final Module.Option pearlThickness;
    private final Module.Option pearlLifetime;
    private final List<PearlTrace> traces = new ArrayList<>();
    private final Set<Integer> announcedPearls = new HashSet<>();
    private final Set<Integer> seenLightning = new HashSet<>();
    private final List<BlockScanner> scans = new ArrayList<>();

    VisualModules(List<Module> modules) {
        this.modules = modules;
        hud = add("Gui", Module.Category.RENDER, "Shows the Ruhama watermark and active modules");
        rainbowList = hud.toggle("RainbowList", true, 3);
        listColor = hud.number("List brightness", 235, 0, 255, 1, -1);
        welcome = add("Welcomer", Module.Category.RENDER, "Shows a welcome message in the HUD");
        welcomeShadow = welcome.toggle("Shadow", false, 3);
        radar = add("PlayerRadar", Module.Category.RENDER, "Lists nearby loaded players and their distance");
        round = radar.toggle("Round", false, 0);
        nbt = add("NBTViewer", Module.Category.MISC, "Shows locally available data for the entity you look at");
        mobsOnly = nbt.toggle("Mobs Only", false, 0);
        String[] nbtText = {""};
        nbt.onReset(() -> nbtText[0] = "").tickEvery(5, client -> {
            nbtText[0] = "";
            if (!(client.hitResult instanceof EntityHitResult hit) || hit.getEntity() instanceof Player
                || (mobsOnly.on() && !(hit.getEntity() instanceof LivingEntity))) return;
            TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, client.level.registryAccess());
            hit.getEntity().saveWithoutId(output);
            String text = output.buildResult().toString();
            nbtText[0] = text.substring(0, Math.min(600, text.length()));
        });
        nbtOutput = nbtText;
        strength = add("StrengthESP", Module.Category.RENDER, "Highlights living entities with a known Strength effect");
        pearl = add("PearlViewer", Module.Category.RENDER, "Shows the estimated flight path of loaded ender pearls");
        Module.Option pearlChat = pearl.toggle("Chat", true, 0);
        pearlRender = pearl.toggle("Render", true, 1);
        pearlLifetime = pearl.number("Render Time", 5, 0, 20, .5, 2);
        pearlThickness = pearl.number("Thickness", 2, 1, 6, .5, 3);
        pearl.onReset(() -> {
            announcedPearls.clear();
            traces.clear();
        }).tickEvery(4, client -> {
            long now = System.nanoTime();
            traces.removeIf(trace -> now - trace.time > pearlLifetime.value() * 1_000_000_000L);
            Set<Integer> loaded = new HashSet<>();
            for (Entity entity : client.level.entitiesForRendering()) {
                if (!(entity instanceof ThrownEnderpearl projectile)) continue;
                int id = projectile.getId();
                loaded.add(id);
                if (pearlChat.on() && announcedPearls.add(id)) {
                    RuhamaClient.message(client, "Ender pearl spotted at " + projectile.blockPosition().toShortString());
                }
                if (pearlRender.on()) {
                    traces.removeIf(trace -> trace.id == id);
                    traces.add(new PearlTrace(id, now, trajectory(client, projectile)));
                }
            }
            announcedPearls.retainAll(loaded);
        });

        holes = add("HoleFinderESP", Module.Category.RENDER, "Outlines safe bedrock and obsidian holes");
        Module.Option holeRange = holes.number("Range", 10, 5, 25, 1, 0);
        Module.Option draw = holes.mode("Draw", 1, "Full", "Flat");
        Module.Option rainbow = holes.toggle("Rainbow", true, 2);
        Module.Option[] obsidian = colorOptions(holes, 100, 255, 100, 3, "Obsidian");
        Module.Option[] bedrock = colorOptions(holes, 100, 255, 100, 6, "Bedrock");
        scan(holes, holeRange, (client, pos) -> InteractionTools.hole(client, pos) ? pos : null, pos -> {
            AABB box = new AABB(pos);
            if (draw.integer() == 1) box = box.setMaxY(box.minY + .04);
            int color = rainbow.on() ? rainbow() : rgb(isBedrockHole(Minecraft.getInstance(), pos) ? bedrock : obsidian);
            return new Box(box, color);
        });

        tunnels = add("TunnelESP", Module.Category.RENDER, "Outlines 1×2 corridors in loaded blocks");
        Module.Option tunnelMode = tunnels.mode("Mode", 0, "1x2", "All");
        Module.Option tunnelRange = tunnels.number("Range", 10, 2, 20, 1, 1);
        Module.Option[] tunnelColor = colorOptions(tunnels, 100, 255, 100, 2, "Tunnel");
        scan(tunnels, tunnelRange, (client, pos) -> tunnel(client, pos, tunnelMode.integer() == 1) ? pos : null,
            pos -> new Box(new AABB(pos).expandTowards(0, 1, 0), rgb(tunnelColor)));

        hopper = add("HopperRadius", Module.Category.RENDER, "Shows a configurable radius around loaded hoppers");
        Module.Option[] hopperColor = colorOptions(hopper, 128, 128, 128, 0, "Hopper");
        Module.Option outline = hopper.toggle("Outline", true, 4);
        Module.Option radius = hopper.number("Marker radius", 2, .5, 8, .25, -1);
        Module.Option scanRange = hopper.number("Scan range", 12, 4, 20, 1, -1);
        scan(hopper, scanRange, (client, pos) -> client.level.getBlockState(pos).is(Blocks.HOPPER) ? pos : null, pos -> {
            if (!outline.on()) return null;
            return new Box(new AABB(pos).inflate(radius.value(), 0, radius.value()), rgb(hopperColor));
        });

        lightning = add("ThunderHack", Module.Category.RENDER, "Reports nearby lightning already visible to the client");
        lightning.onReset(seenLightning::clear).tickEvery(1, client -> {
            Set<Integer> loaded = new HashSet<>();
            for (Entity entity : client.level.entitiesForRendering()) {
                if (entity instanceof LightningBolt bolt && client.player.distanceToSqr(bolt) <= 64 * 64
                    && client.player.hasLineOfSight(bolt)) {
                    loaded.add(bolt.getId());
                    if (seenLightning.add(bolt.getId())) {
                        RuhamaClient.message(client, "Lightning at " + bolt.blockPosition().toShortString());
                    }
                }
            }
            seenLightning.retainAll(loaded);
        });
    }

    private final String[] nbtOutput;

    void hud(Minecraft client, GuiGraphics graphics, ClientConfig config) {
        if (client.player == null || client.level == null || client.screen instanceof ClickScreen
            || client.options.hideGui) return;
        if (hud.enabled) {
            graphics.drawString(client.font, "Ruhama", 4, 4, 0xff8eabff);
            int y = 4;
            for (Module module : modules) {
                if (!module.enabled) continue;
                int gray = listColor.integer() * 0x010101;
                int color = rainbowList.on() ? rainbow() : 0xff000000 | gray;
                graphics.drawString(client.font, module.name, graphics.guiWidth() - client.font.width(module.name) - 4, y, color);
                y += 10;
            }
        }
        if (welcome.enabled) {
            graphics.drawString(client.font, "Welcome, " + client.player.getName().getString(),
                config.welcome.x, config.welcome.y, 0xffebebeb, welcomeShadow.on());
        }
        if (radar.enabled) {
            int y = config.radar.y;
            for (Player player : client.level.players().stream().filter(other -> other != client.player)
                .sorted(Comparator.comparingDouble(client.player::distanceToSqr)).limit(12).toList()) {
                float distance = client.player.distanceTo(player);
                String label = player.getName().getString() + "  "
                    + (round.on() ? Integer.toString(Math.round(distance)) : String.format(java.util.Locale.ROOT, "%.1f", distance)) + "m";
                graphics.drawString(client.font, label, config.radar.x, y, 0xffebebeb);
                y += 10;
            }
        }
        if (!nbtOutput[0].isEmpty()) {
            int y = graphics.guiHeight() / 2 + 10;
            for (var line : client.font.split(Component.literal(nbtOutput[0]), Math.max(40, graphics.guiWidth() - 20))) {
                if (y + 10 >= graphics.guiHeight() - 22) break;
                graphics.drawString(client.font, line, 8, y, 0xffeeeeee);
                y += 9;
            }
        }
    }

    void extract(WorldExtractionContext context) {
        var worldState = context.worldState();
        if (worldState == null) return;
        FabricRenderState state = (FabricRenderState) worldState;
        Minecraft client = Minecraft.getInstance();
        var world = context.world();
        if (world == null || world != client.level || client.player == null) {
            state.setData(FRAME, null);
            return;
        }
        List<Box> boxes = new ArrayList<>();
        for (BlockScanner scanner : scans) {
            if (scanner.module.enabled) scanner.addBoxes(boxes);
        }
        if (strength.enabled) {
            for (Entity entity : world.entitiesForRendering()) {
                if (entity instanceof LivingEntity living && living != client.player && living.hasEffect(MobEffects.STRENGTH)) {
                    boxes.add(new Box(living.getBoundingBox().inflate(.05), 0xfff47b62));
                }
            }
        }
        List<List<Vec3>> paths = pearl.enabled && pearlRender.on()
            ? traces.stream().map(PearlTrace::points).toList() : List.of();
        if (boxes.isEmpty() && paths.isEmpty()) {
            state.setData(FRAME, null);
            return;
        }
        state.setData(FRAME, new Frame(context.camera().position(), List.copyOf(boxes), paths,
            (float) pearlThickness.value()));
    }

    void render(WorldRenderContext context) {
        var worldState = context.worldState();
        if (worldState == null) return;
        Frame frame = ((FabricRenderState) worldState).getData(FRAME);
        if (frame == null) return;
        PoseStack pose = context.matrices();
        var consumers = context.consumers();
        if (pose == null || consumers == null) return;
        VertexConsumer lines = consumers.getBuffer(RenderTypes.lines());
        for (Box box : frame.boxes) {
            AABB bounds = box.bounds;
            var shape = Shapes.box(0, 0, 0, bounds.getXsize(), bounds.getYsize(), bounds.getZsize());
            ShapeRenderer.renderShape(pose, lines, shape, bounds.minX - frame.camera.x,
                bounds.minY - frame.camera.y, bounds.minZ - frame.camera.z, box.color, 2f);
        }
        for (List<Vec3> path : frame.paths) {
            for (int i = 1; i < path.size(); i++) {
                Vec3 start = path.get(i - 1).subtract(frame.camera);
                Vec3 end = path.get(i).subtract(frame.camera);
                Vec3 normal = end.subtract(start).normalize();
                vertex(lines, pose.last(), start, normal, frame.thickness);
                vertex(lines, pose.last(), end, normal, frame.thickness);
            }
        }
    }

    private static void vertex(VertexConsumer lines, PoseStack.Pose pose, Vec3 point, Vec3 normal, float thickness) {
        lines.addVertex(pose, (float) point.x, (float) point.y, (float) point.z).setColor(0xffc690ff)
            .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z).setLineWidth(thickness);
    }

    private Module add(String name, Module.Category category, String description) {
        Module module = new Module(name, category, description);
        modules.add(module);
        return module;
    }

    private void scan(Module module, Module.Option range, Marker marker, java.util.function.Function<BlockPos, Box> toBox) {
        BlockScanner scanner = new BlockScanner(module, range, marker, toBox);
        scans.add(scanner);
        module.onReset(scanner::reset).tickEvery(1, scanner::advance);
    }

    private static List<Vec3> trajectory(Minecraft client, ThrownEnderpearl pearl) {
        List<Vec3> path = new ArrayList<>();
        Vec3 current = pearl.position();
        Vec3 velocity = pearl.getDeltaMovement();
        path.add(current);
        for (int i = 0; i < 80; i++) {
            Vec3 next = current.add(velocity);
            if (!client.level.hasChunkAt(BlockPos.containing(next))) break;
            var hit = client.level.clip(new ClipContext(current, next, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, pearl));
            if (hit.getType() != HitResult.Type.MISS) {
                path.add(hit.getLocation());
                break;
            }
            path.add(next);
            current = next;
            velocity = velocity.scale(.99).add(0, -.03, 0);
        }
        return List.copyOf(path);
    }

    private static boolean tunnel(Minecraft client, BlockPos pos, boolean wide) {
        if (!client.level.getBlockState(pos).isAir() || !client.level.getBlockState(pos.above()).isAir()
            || client.level.getBlockState(pos.above(2)).isAir() || client.level.getBlockState(pos.below()).isAir()) return false;
        for (Direction side : List.of(Direction.NORTH, Direction.EAST)) {
            BlockPos wall = pos.relative(side);
            BlockPos opposite = pos.relative(side.getOpposite());
            Direction axis = side.getClockWise();
            BlockPos forward = pos.relative(axis);
            BlockPos back = pos.relative(axis.getOpposite());
            if (wide && client.level.getBlockState(wall).isAir()) wall = wall.relative(side);
            if (!client.level.getBlockState(wall).isAir() && !client.level.getBlockState(opposite).isAir()
                && client.level.getBlockState(forward).isAir() && client.level.getBlockState(back).isAir()
                && client.level.getBlockState(forward.above()).isAir() && client.level.getBlockState(back.above()).isAir()) return true;
        }
        return false;
    }

    private static boolean isBedrockHole(Minecraft client, BlockPos pos) {
        if (!client.level.getBlockState(pos.below()).is(Blocks.BEDROCK)) return false;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (!client.level.getBlockState(pos.relative(direction)).is(Blocks.BEDROCK)) return false;
        }
        return true;
    }

    private static Module.Option[] colorOptions(Module module, int r, int g, int b, int index, String prefix) {
        return new Module.Option[] {
            module.number(prefix + " R", r, 0, 255, 1, index),
            module.number(prefix + " G", g, 0, 255, 1, index + 1),
            module.number(prefix + " B", b, 0, 255, 1, index + 2)
        };
    }

    private static int rgb(Module.Option[] options) {
        return 0xff000000 | options[0].integer() << 16 | options[1].integer() << 8 | options[2].integer();
    }

    private static int rainbow() {
        return Color.HSBtoRGB((System.currentTimeMillis() % 4500) / 4500f, .52f, 1);
    }

    private record Box(AABB bounds, int color) {}
    private record PearlTrace(int id, long time, List<Vec3> points) {}
    private record Frame(Vec3 camera, List<Box> boxes, List<List<Vec3>> paths, float thickness) {}
    private interface Marker { BlockPos find(Minecraft client, BlockPos pos); }

    private static final class BlockScanner {
        private final Module module;
        private final Module.Option range;
        private final Marker marker;
        private final java.util.function.Function<BlockPos, Box> toBox;
        private final List<BlockPos> pending = new ArrayList<>();
        private List<BlockPos> positions = List.of();
        private java.util.Iterator<BlockPos> scan;
        private BlockPos origin;

        BlockScanner(Module module, Module.Option range, Marker marker, java.util.function.Function<BlockPos, Box> toBox) {
            this.module = module;
            this.range = range;
            this.marker = marker;
            this.toBox = toBox;
        }

        void advance(Minecraft client) {
            BlockPos center = client.player.blockPosition();
            int radius = range.integer();
            if (scan == null || center.distSqr(origin) > 36) {
                origin = center;
                scan = BlockPos.betweenClosed(center.offset(-radius, -4, -radius),
                    center.offset(radius, 4, radius)).iterator();
                pending.clear();
            }
            for (int i = 0; i < 1024 && scan.hasNext(); i++) {
                BlockPos pos = scan.next();
                if (!client.level.hasChunkAt(pos)) continue;
                BlockPos found = marker.find(client, pos);
                if (found != null) pending.add(found.immutable());
            }
            if (!scan.hasNext()) {
                positions = List.copyOf(pending);
                scan = null;
            }
        }

        void addBoxes(List<Box> boxes) {
            for (BlockPos pos : positions) {
                Box box = toBox.apply(pos);
                if (box != null) boxes.add(box);
            }
        }

        void reset() {
            positions = List.of();
            pending.clear();
            scan = null;
            origin = null;
        }
    }
}
