package bleach.a32k.fabric;

import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.maps.MapId;

final class Peek {
    final Module module = new Module("Peek", Module.Category.MISC, "Read-only preview for inventory items via /peek");
    private final Module.Option map = module.toggle("Map", true, 0);
    private final Module.Option book = module.toggle("Book", true, 1);
    private final Module.Option shulker = module.toggle("Shulker Cmd", true, 2);

    void registerTooltip() {
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
            if (module.enabled && previewable(stack)) lines.add(Component.literal("Hold and use /peek to preview"));
        });
    }

    int open(Minecraft client) {
        if (!module.enabled) {
            RuhamaClient.message(client, "Enable Peek in ClickGUI first.");
            return 0;
        }
        ItemStack main = client.player.getMainHandItem();
        ItemStack stack = previewable(main) ? main : client.player.getOffhandItem();
        if (book.on()) {
            BookViewScreen.BookAccess access = BookViewScreen.BookAccess.fromItem(stack);
            if (access != null) {
                client.setScreen(new BookViewScreen(access));
                return 1;
            }
        }
        MapId id = map.on() ? stack.get(DataComponents.MAP_ID) : null;
        if (id != null && client.level != null) {
            var data = client.level.getMapData(id);
            if (data == null) {
                RuhamaClient.message(client, "Map data is not loaded. View the map in your hand first.");
                return 0;
            }
            MapRenderState state = new MapRenderState();
            client.getMapRenderer().extractRenderState(id, data, state);
            client.setScreen(new MapPreview(stack.getHoverName(), state));
            return 1;
        }
        if (shulker.on() && isContainer(stack)) {
            NonNullList<ItemStack> contents = NonNullList.withSize(27, ItemStack.EMPTY);
            var data = stack.get(DataComponents.CONTAINER);
            if (data != null) data.copyInto(contents);
            client.setScreen(new ContainerPreview(stack.getHoverName(), contents));
            return 1;
        }
        RuhamaClient.message(client, "Hold a map, book or shulker box to preview it.");
        return 0;
    }

    private boolean previewable(ItemStack stack) {
        return (map.on() && stack.has(DataComponents.MAP_ID))
            || (book.on() && (stack.has(DataComponents.WRITTEN_BOOK_CONTENT) || stack.has(DataComponents.WRITABLE_BOOK_CONTENT)))
            || (shulker.on() && isContainer(stack));
    }

    private static boolean isContainer(ItemStack stack) {
        return stack.getItem() instanceof net.minecraft.world.item.BlockItem item
            && item.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock;
    }

    private static final class MapPreview extends Screen {
        private final MapRenderState map;

        MapPreview(Component title, MapRenderState map) {
            super(title);
            this.map = map;
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            int x = (width - 128) / 2;
            int y = (height - 128) / 2;
            graphics.fill(x - 5, y - 18, x + 133, y + 133, 0xff25222b);
            graphics.drawCenteredString(font, title, width / 2, y - 13, 0xffffffff);
            graphics.pose().pushMatrix();
            graphics.pose().translate(x, y);
            graphics.submitMapRenderState(map);
            graphics.pose().popMatrix();
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    private static final class ContainerPreview extends Screen {
        private final NonNullList<ItemStack> items;

        ContainerPreview(Component title, NonNullList<ItemStack> items) {
            super(title);
            this.items = items;
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            int left = (width - 162) / 2;
            int top = (height - 54) / 2;
            graphics.fill(left - 5, top - 18, left + 167, top + 59, 0xff25222b);
            graphics.drawCenteredString(font, title, width / 2, top - 13, 0xffffffff);
            for (int i = 0; i < items.size(); i++) {
                int x = left + i % 9 * 18;
                int y = top + i / 9 * 18;
                ItemStack stack = items.get(i);
                graphics.fill(x, y, x + 17, y + 17, 0xff393a4c);
                graphics.renderItem(stack, x, y);
                graphics.renderItemDecorations(font, stack, x, y);
                if (!stack.isEmpty() && mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18) {
                    graphics.setTooltipForNextFrame(font, stack, mouseX, mouseY);
                }
            }
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
