package bleach.a32k.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Point;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

final class ClientConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("Ruhama");
    private static final String[] LWJGL2_KEYS = (
        "_ ESCAPE 1 2 3 4 5 6 7 8 9 0 MINUS EQUAL BACKSPACE TAB Q W E R T Y U I O P LEFT_BRACKET RIGHT_BRACKET " +
        "ENTER LEFT_CONTROL A S D F G H J K L SEMICOLON APOSTROPHE GRAVE_ACCENT LEFT_SHIFT BACKSLASH Z X C V B N M " +
        "COMMA PERIOD SLASH RIGHT_SHIFT KP_MULTIPLY LEFT_ALT SPACE CAPS_LOCK F1 F2 F3 F4 F5 F6 F7 F8 F9 F10 " +
        "NUM_LOCK SCROLL_LOCK KP_7 KP_8 KP_9 KP_SUBTRACT KP_4 KP_5 KP_6 KP_ADD KP_1 KP_2 KP_3 KP_0 KP_DECIMAL _ _ _ F11 F12"
    ).split(" ");
    private static final Map<Integer, Integer> EXTENDED_KEYS = Map.ofEntries(
        Map.entry(156, GLFW.GLFW_KEY_KP_ENTER), Map.entry(157, GLFW.GLFW_KEY_RIGHT_CONTROL),
        Map.entry(181, GLFW.GLFW_KEY_KP_DIVIDE), Map.entry(183, GLFW.GLFW_KEY_PRINT_SCREEN),
        Map.entry(184, GLFW.GLFW_KEY_RIGHT_ALT), Map.entry(197, GLFW.GLFW_KEY_PAUSE),
        Map.entry(199, GLFW.GLFW_KEY_HOME), Map.entry(200, GLFW.GLFW_KEY_UP),
        Map.entry(201, GLFW.GLFW_KEY_PAGE_UP), Map.entry(203, GLFW.GLFW_KEY_LEFT),
        Map.entry(205, GLFW.GLFW_KEY_RIGHT), Map.entry(207, GLFW.GLFW_KEY_END),
        Map.entry(208, GLFW.GLFW_KEY_DOWN), Map.entry(209, GLFW.GLFW_KEY_PAGE_DOWN),
        Map.entry(210, GLFW.GLFW_KEY_INSERT), Map.entry(211, GLFW.GLFW_KEY_DELETE),
        Map.entry(219, GLFW.GLFW_KEY_LEFT_SUPER), Map.entry(220, GLFW.GLFW_KEY_RIGHT_SUPER),
        Map.entry(221, GLFW.GLFW_KEY_MENU)
    );

    final Path directory = FabricLoader.getInstance().getConfigDir().resolve("ruhama");
    private final Path legacy = FabricLoader.getInstance().getGameDir().resolve("bleach/ruhama");
    private final Path file = directory.resolve("client.properties");
    private final List<Module> modules;
    final Map<Module.Category, Point> panels = new EnumMap<>(Module.Category.class);
    final Point radar = new Point(4, 25);
    final Point welcome = new Point(4, 65);

    ClientConfig(List<Module> modules) {
        this.modules = modules;
        for (Module.Category category : Module.Category.values()) {
            panels.put(category, new Point(8 + category.ordinal() * 105, 29));
        }
    }

    void load() {
        if (!Files.isRegularFile(file)) {
            if (Files.isDirectory(legacy)) {
                importLegacy();
                save();
            }
            return;
        }
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException error) {
            LOGGER.warn("Could not read {}", file, error);
            return;
        }
        panels.forEach((category, point) -> readPoint(point, properties.getProperty("panel." + category)));
        readPoint(radar, properties.getProperty("hud.radar"));
        readPoint(welcome, properties.getProperty("hud.welcome"));
        for (Module module : modules) {
            module.setEnabled(Boolean.parseBoolean(properties.getProperty(module.id + ".enabled")));
            module.key = readKey(properties.getProperty(module.id + ".key"));
            for (Module.Option option : module.options) {
                setOption(option, properties.getProperty(optionKey(module, option)));
            }
        }
    }

    void save() {
        Properties properties = new Properties();
        panels.forEach((category, point) -> properties.setProperty("panel." + category, writePoint(point)));
        properties.setProperty("hud.radar", writePoint(radar));
        properties.setProperty("hud.welcome", writePoint(welcome));
        for (Module module : modules) {
            properties.setProperty(module.id + ".enabled", Boolean.toString(module.enabled));
            if (module.key != GLFW.GLFW_KEY_UNKNOWN) {
                properties.setProperty(module.id + ".key", InputConstants.Type.KEYSYM.getOrCreate(module.key).getName());
            }
            for (Module.Option option : module.options) {
                properties.setProperty(optionKey(module, option), Double.toString(option.value()));
            }
        }
        try {
            Files.createDirectories(directory);
            Path temporary = Files.createTempFile(directory, "client-", ".tmp");
            try {
                try (var writer = Files.newBufferedWriter(temporary)) {
                    properties.store(writer, "Ruhama Fabric");
                }
                try {
                    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException error) {
            LOGGER.warn("Could not save {}", file, error);
        }
    }

    private void importLegacy() {
        Map<String, String> settings = legacyEntries("settings.txt");
        Map<String, String> binds = legacyEntries("binds.txt");
        for (Module module : modules) {
            String name = module.name.equals("RuhamaOntop") ? "RuhamaBad" : module.name;
            module.key = legacyKey(integer(binds.get(name), 0));
            String[] values = settings.getOrDefault(name, "").split(":");
            for (Module.Option option : module.options) {
                if (option.legacyIndex >= 0 && option.legacyIndex < values.length) {
                    setOption(option, values[option.legacyIndex]);
                }
            }
        }
        List<String> windows = legacyLines("clickgui.txt");
        panels.forEach((category, point) -> {
            if (category.ordinal() < windows.size()) {
                readPoint(point, windows.get(category.ordinal()).replace(':', ','));
            }
        });
        for (String line : legacyLines("clickguitext.txt")) {
            String[] parts = line.split(":");
            if (parts.length == 4 && parts[1].equals("0")) {
                if (parts[0].equals("PlayerRadar")) readPoint(radar, parts[2] + "," + parts[3]);
                if (parts[0].equals("Welcomer")) readPoint(welcome, parts[2] + "," + parts[3]);
            }
        }
        Path legacyProfile = legacy.resolve("invsorter.txt");
        Path profile = directory.resolve("hotbar.txt");
        try {
            if (Files.isRegularFile(legacyProfile) && !Files.exists(profile)) {
                Files.createDirectories(directory);
                Files.copy(legacyProfile, profile);
            }
        } catch (IOException error) {
            LOGGER.warn("Could not import legacy hotbar profile", error);
        }
    }

    private Map<String, String> legacyEntries(String name) {
        return legacyLines(name).stream().map(line -> line.split(":", 2)).filter(entry -> entry.length == 2)
            .collect(Collectors.toMap(entry -> entry[0], entry -> entry[1], (first, last) -> last));
    }

    private List<String> legacyLines(String name) {
        Path path = legacy.resolve(name);
        try {
            return Files.isRegularFile(path) ? Files.readAllLines(path) : List.of();
        } catch (IOException error) {
            LOGGER.warn("Could not import {}", path, error);
            return List.of();
        }
    }

    private static int legacyKey(int code) {
        if (code > 0 && code < LWJGL2_KEYS.length) {
            try {
                return GLFW.class.getField("GLFW_KEY_" + LWJGL2_KEYS[code]).getInt(null);
            } catch (ReflectiveOperationException ignored) {
                return GLFW.GLFW_KEY_UNKNOWN;
            }
        }
        return EXTENDED_KEYS.getOrDefault(code, GLFW.GLFW_KEY_UNKNOWN);
    }

    private static int readKey(String key) {
        if (key == null || !key.startsWith("key.keyboard.")) return GLFW.GLFW_KEY_UNKNOWN;
        try {
            return InputConstants.getKey(key).getValue();
        } catch (IllegalArgumentException ignored) {
            return GLFW.GLFW_KEY_UNKNOWN;
        }
    }

    private static String optionKey(Module module, Module.Option option) {
        return module.id + "." + option.name.toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    private static void setOption(Module.Option option, String value) {
        if (value == null) return;
        try {
            option.set(switch (value) {
                case "true" -> 1;
                case "false" -> 0;
                default -> Double.parseDouble(value);
            });
        } catch (NumberFormatException ignored) {
            // A malformed legacy or current setting leaves the default intact.
        }
    }

    private static int integer(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static void readPoint(Point point, String value) {
        if (value == null) return;
        String[] parts = value.split(",");
        if (parts.length == 2) point.setLocation(integer(parts[0], point.x), integer(parts[1], point.y));
    }

    private static String writePoint(Point point) {
        return point.x + "," + point.y;
    }
}
