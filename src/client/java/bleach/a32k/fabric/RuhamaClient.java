package bleach.a32k.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public final class RuhamaClient implements ClientModInitializer {
    static final Logger LOGGER = LoggerFactory.getLogger("Ruhama");
    private static CombatModules combat;
    private final List<Module> modules = new ArrayList<>();
    private ClientConfig config;
    private KeyMapping openGui;
    private ClientLevel lastLevel;
    private Peek peek;
    private ClientLevel pendingPeek;

    @Override
    public void onInitializeClient() {
        config = new ClientConfig(modules);
        InventoryTools inventory = new InventoryTools(config.directory);
        StashLog stash = new StashLog(config.directory);
        peek = new Peek();
        combat = new CombatModules();
        combat.register(modules);
        UtilityModules.register(modules);
        inventory.register(modules);
        modules.add(stash.module());
        modules.add(peek.module);
        VisualModules visuals = new VisualModules(modules);
        modules.sort(Comparator.comparing(module -> module.name, String.CASE_INSENSITIVE_ORDER));
        config.load();
        inventory.reload();

        KeyMapping.Category category = KeyMapping.Category.register(id("controls"));
        openGui = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.ruhama.click_gui",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));
        ScreenEvents.BEFORE_INIT.register((client, screen, width, height) -> {
            if (screen instanceof TitleScreen) {
                ScreenKeyboardEvents.allowKeyPress(screen).register((current, event) -> {
                    if (!openGui.matches(event)) return true;
                    open(client, current);
                    return false;
                });
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> config.save());
        WorldRenderEvents.END_EXTRACTION.register(visuals::extract);
        WorldRenderEvents.BEFORE_TRANSLUCENT.register(visuals::render);
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("hud"),
            (graphics, delta) -> visuals.hud(Minecraft.getInstance(), graphics, config));
        registerCommands(inventory, stash);
        peek.registerTooltip();
        Module suffix = modules.stream().filter(module -> module.name.equals("RuhamaOntop")).findFirst().orElseThrow();
        ClientSendMessageEvents.MODIFY_CHAT.register(text ->
            suffix.enabled && text.length() <= 247 && !text.endsWith(" | Ruhama") ? text + " | Ruhama" : text);
        LOGGER.info("Ruhama Fabric initialized: {} modules; port by keplerqq", modules.size());
    }

    private void tick(Minecraft client) {
        if (client.level != lastLevel) {
            lastLevel = client.level;
            modules.forEach(Module::reset);
        }
        while (openGui.consumeClick()) {
            if (client.screen == null) open(client, null);
        }
        if (pendingPeek != null) {
            if (client.level == pendingPeek && client.player != null && client.screen == null) peek.open(client);
            pendingPeek = null;
        }
        for (Module module : modules) {
            boolean playing = client.screen == null && client.level != null && client.player != null
                && client.player.isAlive() && !client.player.isSpectator() && client.gameMode != null;
            boolean pressed = client.isWindowActive() && module.key != GLFW.GLFW_KEY_UNKNOWN
                && InputConstants.isKeyDown(client.getWindow(), module.key);
            if (playing && pressed && !module.keyDown) module.setEnabled(!module.enabled);
            module.keyDown = pressed;
            if (!playing || lastLevel != client.level) continue;
            try {
                module.tick(client);
            } catch (RuntimeException error) {
                module.setEnabled(false);
                LOGGER.error("Disabled {} after an update failed", module.name, error);
                message(client, "Disabled " + module.name + " after an error; see latest.log.");
            }
        }
    }

    private void open(Minecraft client, Screen parent) {
        client.setScreen(new ClickScreen(parent, config, modules));
    }

    public static boolean continueAssistedMining(Minecraft client) {
        return combat != null && combat.continueMining(client);
    }

    private void registerCommands(InventoryTools inventory, StashLog stash) {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            dispatcher.register(literal("peek").executes(context -> {
                pendingPeek = context.getSource().getClient().level;
                return 1;
            }));
            dispatcher.register(literal("invsorter").executes(context -> {
                Minecraft client = context.getSource().getClient();
                try {
                    inventory.save(client);
                    message(client, "Saved hotbar layout. Enable InvSorter to restore it.");
                    return 1;
                } catch (IOException error) {
                    LOGGER.warn("Could not save the hotbar layout", error);
                    context.getSource().sendError(Component.literal("Ruhama: Could not save the hotbar layout."));
                    return 0;
                }
            }));
            dispatcher.register(literal("stashfinder").then(argument("x", IntegerArgumentType.integer())
                .then(argument("z", IntegerArgumentType.integer()).executes(context -> {
                    int x = IntegerArgumentType.getInteger(context, "x");
                    int z = IntegerArgumentType.getInteger(context, "z");
                    stash.reference(x, z);
                    message(context.getSource().getClient(), "StashFinder reference: " + x + ", " + z);
                    return 1;
                }))));
        });
    }

    static void message(Minecraft client, String message) {
        client.gui.getChat().addMessage(Component.literal("[Ruhama] " + message));
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("ruhama", path);
    }
}
