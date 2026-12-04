package bleach.a32k.fabric;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class Module {
    enum Category { COMBAT, RENDER, MISC }

    final String name;
    final String id;
    final Category category;
    final String description;
    final List<Option> options = new ArrayList<>();
    boolean enabled;
    int key = GLFW.GLFW_KEY_UNKNOWN;
    boolean keyDown;
    private Consumer<Minecraft> action = client -> {};
    private Runnable reset = () -> {};
    private int interval = 1;
    private int remaining;

    Module(String name, Category category, String description) {
        this.name = name;
        this.id = name.toLowerCase(Locale.ROOT);
        this.category = category;
        this.description = description;
    }

    Option toggle(String name, boolean value, int legacy) {
        return add(new Option(name, value ? 1 : 0, 0, 1, 1, List.of("Off", "On"), legacy));
    }

    Option number(String name, double value, double min, double max, double step, int legacy) {
        return add(new Option(name, value, min, max, step, List.of(), legacy));
    }

    Option mode(String name, int legacy, String... modes) {
        return add(new Option(name, 0, 0, modes.length - 1, 1, List.of(modes), legacy));
    }

    private Option add(Option option) {
        options.add(option);
        return option;
    }

    Module tickEvery(int ticks, Consumer<Minecraft> action) {
        this.interval = ticks;
        this.action = action;
        return this;
    }

    Module onReset(Runnable reset) {
        this.reset = reset;
        return this;
    }

    void setEnabled(boolean enabled) {
        if (this.enabled != enabled) {
            this.enabled = enabled;
            reset();
        }
    }

    void reset() {
        remaining = 0;
        reset.run();
    }

    void tick(Minecraft client) {
        if (enabled && remaining-- <= 0) {
            remaining = interval - 1;
            action.accept(client);
        }
    }

    static final class Option {
        final String name;
        final List<String> choices;
        final int legacyIndex;
        private final double minimum;
        private final double maximum;
        private final double step;
        private double value;

        Option(String name, double value, double minimum, double maximum, double step, List<String> choices,
               int legacyIndex) {
            this.name = name;
            this.value = value;
            this.minimum = minimum;
            this.maximum = maximum;
            this.step = step;
            this.choices = choices;
            this.legacyIndex = legacyIndex;
        }

        double value() { return value; }
        int integer() { return (int) Math.round(value); }
        boolean on() { return value != 0; }
        boolean slider() { return choices.isEmpty(); }
        double fraction() { return (value - minimum) / (maximum - minimum); }

        void set(double value) {
            if (Double.isFinite(value)) {
                double steps = Math.round((value - minimum) / step);
                this.value = Math.clamp(minimum + steps * step, minimum, maximum);
            }
        }

        void setFraction(double fraction) {
            set(minimum + Math.clamp(fraction, 0, 1) * (maximum - minimum));
        }

        void next(int direction) {
            set(Math.floorMod(integer() + direction, choices.size()));
        }

        String display() {
            if (!slider()) {
                return choices.get(integer());
            }
            return java.math.BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
        }
    }
}
