package bleach.a32k.fabric;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

final class InventoryTools {
    private static final int HOTBAR_SIZE = 9;
    private final Path profile;
    private List<Identifier> layout = List.of();

    InventoryTools(Path directory) {
        profile = directory.resolve("hotbar.txt");
    }

    void register(List<Module> modules) {
        Module totem = new Module("AutoTotem", Module.Category.COMBAT, "Moves a totem from your inventory");
        Module.Option offhand = totem.toggle("Offhand", false, 0);
        Module.Option hotbar = totem.toggle("Hotbar", true, 1);
        Module.Option delay = totem.toggle("Delay", true, 2);
        Module.Option seconds = totem.number("Delay seconds", .25, 0, 2, .05, 3);
        final long[] nextSwap = {0};
        modules.add(totem.onReset(() -> nextSwap[0] = 0).tickEvery(1, client -> {
            long now = System.nanoTime();
            if (now < nextSwap[0]) return;
            boolean swapOffhand = offhand.on() && !client.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
            boolean swapHotbar = hotbar.on() && !client.player.getInventory().getItem(0).is(Items.TOTEM_OF_UNDYING);
            if (!swapOffhand && !swapHotbar) return;
            int index = find(client, 0, 36, item -> item.is(Items.TOTEM_OF_UNDYING));
            if (swapOffhand && swapHotbar && index == 0) {
                int spare = find(client, 1, 36, item -> item.is(Items.TOTEM_OF_UNDYING));
                if (spare >= 0) index = spare;
            }
            if (swapInventorySlot(client, index, swapOffhand ? 40 : 0)) {
                nextSwap[0] = now + (delay.on() ? (long) (seconds.value() * 1_000_000_000L) : 0);
            }
        }));

        Module elytra = new Module("ElytraReplace", Module.Category.MISC, "Replaces a nearly broken equipped elytra");
        Module.Option durability = elytra.number("Durability left", 5, 1, 64, 1, -1);
        modules.add(elytra.tickEvery(5, client -> {
            ItemStack equipped = client.player.getItemBySlot(EquipmentSlot.CHEST);
            if (!equipped.is(Items.ELYTRA) || remaining(equipped) > durability.integer() || !canEdit(client)) return;
            int replacement = find(client, 0, 36, item -> item.is(Items.ELYTRA)
                && remaining(item) > durability.integer());
            if (replacement < 0) return;
            if (replacement < HOTBAR_SIZE) {
                click(client, 6, replacement, ClickType.SWAP);
                return;
            }
            int menuSlot = inventoryMenuSlot(client, replacement);
            if (menuSlot < 0) return;
            click(client, menuSlot, 0, ClickType.SWAP);
            click(client, 6, 0, ClickType.SWAP);
            click(client, menuSlot, 0, ClickType.SWAP);
        }));

        Module sorter = new Module("InvSorter", Module.Category.MISC, "Restores the layout saved by /invsorter");
        modules.add(sorter.tickEvery(5, this::sort));
    }

    void save(Minecraft client) throws IOException {
        List<Identifier> items = new ArrayList<>();
        for (int i = 0; i < HOTBAR_SIZE; i++) items.add(id(client.player.getInventory().getItem(i)));
        Files.createDirectories(profile.getParent());
        Files.write(profile, items.stream().map(Identifier::toString).toList());
        layout = List.copyOf(items);
    }

    void reload() {
        if (!Files.isRegularFile(profile)) return;
        try {
            List<Identifier> values = Files.readAllLines(profile).stream()
                .filter(line -> !line.isBlank()).map(Identifier::tryParse).toList();
            if (values.size() == HOTBAR_SIZE && values.stream().noneMatch(value -> value == null)) layout = values;
        } catch (IOException error) {
            RuhamaClient.LOGGER.warn("Could not read the hotbar profile", error);
        }
    }

    private void sort(Minecraft client) {
        if (layout.size() != HOTBAR_SIZE || !canEdit(client)) return;
        for (int target = 0; target < HOTBAR_SIZE; target++) {
            Identifier wanted = layout.get(target);
            ItemStack current = client.player.getInventory().getItem(target);
            if (wanted.equals(id(current))) continue;
            for (int source = 0; source < 36; source++) {
                ItemStack item = client.player.getInventory().getItem(source);
                if (!wanted.equals(id(item))) continue;
                if (source < HOTBAR_SIZE && layout.get(source).equals(id(item))) continue;
                if (swapInventorySlot(client, source, target)) return;
            }
        }
    }

    static int find(Minecraft client, int start, int end, Predicate<ItemStack> filter) {
        for (int i = start; i < end; i++) {
            if (filter.test(client.player.getInventory().getItem(i))) return i;
        }
        return -1;
    }

    private static Identifier id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem());
    }

    private static int remaining(ItemStack item) {
        return item.getMaxDamage() - item.getDamageValue();
    }

    private static boolean canEdit(Minecraft client) {
        return client.screen == null && client.gameMode != null
            && client.player.containerMenu == client.player.inventoryMenu
            && client.player.inventoryMenu.getCarried().isEmpty();
    }

    private static boolean swapInventorySlot(Minecraft client, int source, int target) {
        if (source < 0 || source == target || !canEdit(client)) return false;
        int menuSlot = inventoryMenuSlot(client, source);
        if (menuSlot < 0) return false;
        click(client, menuSlot, target, ClickType.SWAP);
        return true;
    }

    private static int inventoryMenuSlot(Minecraft client, int inventorySlot) {
        for (Slot slot : client.player.inventoryMenu.slots) {
            if (slot.container == client.player.getInventory() && slot.getContainerSlot() == inventorySlot) {
                return slot.index;
            }
        }
        return -1;
    }

    private static void click(Minecraft client, int slot, int button, ClickType type) {
        client.gameMode.handleInventoryMouseClick(client.player.inventoryMenu.containerId, slot, button, type, client.player);
    }
}
