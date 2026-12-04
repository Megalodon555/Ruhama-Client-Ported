package bleach.a32k.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class ClickScreen extends Screen {
    private static final int PANEL_WIDTH = 100;
    private static final int HEADER_HEIGHT = 18;
    private static final int ROW_HEIGHT = 15;
    private static final int ACCENT = 0xff8eabff;
    private static final int TEXT = 0xffeeeeee;
    private final Screen parent;
    private final ClientConfig config;
    private final List<Panel> panels = new ArrayList<>();
    private Module waitingForKey;
    private Panel dragging;
    private Point movingHud;
    private int grabX;
    private int grabY;
    private Module.Option sliding;
    private Panel sliderPanel;

    ClickScreen(Screen parent, ClientConfig config, List<Module> modules) {
        super(Component.literal("Ruhama Client"));
        this.parent = parent;
        this.config = config;
        config.panels.forEach((category, point) -> panels.add(new Panel(category, point,
            modules.stream().filter(module -> module.category == category).toList())));
    }

    @Override
    protected void init() {
        for (Panel panel : panels) clampPanel(panel);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xe5161620);
        graphics.drawString(font, title, 8, 8, ACCENT);
        String credit = "Fabric port by keplerqq";
        graphics.drawString(font, credit, Math.max(8, width - font.width(credit) - 8), 8, TEXT);
        if (hudEnabled("PlayerRadar")) drawHudHandle(graphics, config.radar, "PlayerRadar HUD");
        if (hudEnabled("Welcomer")) drawHudHandle(graphics, config.welcome, "Welcomer HUD");
        String hint = waitingForKey == null ? "Left: toggle  •  Right: settings  •  Middle: bind  •  Scroll: list"
            : "Press a key for " + waitingForKey.name + " (Backspace: clear, Esc: cancel)";
        for (Panel panel : panels) {
            int x = panel.position.x;
            int y = panel.position.y;
            int bottom = bottom(panel);
            List<Row> rows = panel.rows();
            panel.scroll = Math.clamp(panel.scroll, 0, maxScroll(panel, rows.size()));
            graphics.fill(x, y, x + PANEL_WIDTH, y + HEADER_HEIGHT, 0xff344476);
            graphics.drawString(font, panel.title, x + 5, y + 5, TEXT);
            graphics.fill(x, y + HEADER_HEIGHT, x + PANEL_WIDTH, bottom, 0xff222333);
            graphics.enableScissor(x, y + HEADER_HEIGHT, x + PANEL_WIDTH, bottom);
            int rowY = y + HEADER_HEIGHT - panel.scroll;
            for (Row row : rows) {
                if (rowY + ROW_HEIGHT > y + HEADER_HEIGHT && rowY < bottom) {
                    if (inside(mouseX, mouseY, x, Math.max(rowY, y + HEADER_HEIGHT), PANEL_WIDTH,
                        Math.min(rowY + ROW_HEIGHT, bottom) - Math.max(rowY, y + HEADER_HEIGHT))) {
                        graphics.fill(x, rowY, x + PANEL_WIDTH, rowY + ROW_HEIGHT, 0xff3a3b50);
                        if (row.option == null && waitingForKey == null) hint = row.module.description;
                    }
                    drawRow(graphics, row, x, rowY);
                }
                rowY += ROW_HEIGHT;
            }
            graphics.disableScissor();
        }
        graphics.drawString(font, font.plainSubstrByWidth(hint, Math.max(0, width - 16)),
            8, height - 12, TEXT);
    }

    private void drawRow(GuiGraphics graphics, Row row, int x, int y) {
        Module.Option option = row.option;
        if (option == null) {
            String key = row.module.key == GLFW.GLFW_KEY_UNKNOWN ? ""
                : InputConstants.Type.KEYSYM.getOrCreate(row.module.key).getDisplayName().getString();
            int keyWidth = key.isEmpty() ? 0 : Math.min(font.width(key) + 4, PANEL_WIDTH / 3);
            graphics.drawString(font, font.plainSubstrByWidth(row.module.name, PANEL_WIDTH - keyWidth - 10),
                x + 5, y + 3, row.module.enabled ? ACCENT : TEXT);
            if (keyWidth > 0) graphics.drawString(font, font.plainSubstrByWidth(key, keyWidth - 4),
                x + PANEL_WIDTH - keyWidth, y + 3, 0xffb3b8c5);
            return;
        }
        if (option.slider()) {
            int filled = (int) Math.round((PANEL_WIDTH - 10) * option.fraction());
            graphics.fill(x + 5, y + 12, x + PANEL_WIDTH - 5, y + 14, 0xff444663);
            graphics.fill(x + 5, y + 12, x + 5 + filled, y + 14, ACCENT);
        }
        String value = option.display();
        int valueWidth = Math.min(PANEL_WIDTH / 2, font.width(value));
        graphics.drawString(font, font.plainSubstrByWidth(option.name, PANEL_WIDTH - valueWidth - 15),
            x + 7, y + 2, TEXT);
        graphics.drawString(font, font.plainSubstrByWidth(value, valueWidth),
            x + PANEL_WIDTH - valueWidth - 5, y + 2, ACCENT);
    }

    private void drawHudHandle(GuiGraphics graphics, Point point, String name) {
        clampHud(point);
        graphics.fill(point.x, point.y, point.x + PANEL_WIDTH, point.y + HEADER_HEIGHT, 0xff465058);
        graphics.drawString(font, name, point.x + 5, point.y + 5, TEXT);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int x = (int) event.x();
        int y = (int) event.y();
        for (Panel panel : panels.reversed()) {
            int px = panel.position.x;
            int py = panel.position.y;
            if (!inside(x, y, px, py, PANEL_WIDTH, bottom(panel) - py)) continue;
            if (y < py + HEADER_HEIGHT) {
                if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    dragging = panel;
                    grabX = x - px;
                    grabY = y - py;
                    Collections.swap(panels, panels.indexOf(panel), panels.size() - 1);
                } else if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    panel.collapsed = !panel.collapsed;
                }
                return true;
            }
            List<Row> rows = panel.rows();
            int index = (y - py - HEADER_HEIGHT + panel.scroll) / ROW_HEIGHT;
            if (index >= rows.size()) return true;
            Row row = rows.get(index);
            if (row.option == null) {
                switch (event.button()) {
                    case GLFW.GLFW_MOUSE_BUTTON_LEFT -> row.module.setEnabled(!row.module.enabled);
                    case GLFW.GLFW_MOUSE_BUTTON_RIGHT -> panel.expanded = panel.expanded == row.module ? null : row.module;
                    case GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> waitingForKey = row.module;
                    default -> { }
                }
            } else if (row.option.slider()) {
                if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    sliding = row.option;
                    sliderPanel = panel;
                    moveSlider(x);
                }
            } else if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT || event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                row.option.next(event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT ? 1 : -1);
            }
            return true;
        }
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (hudEnabled("PlayerRadar") && hitsHud(x, y, config.radar)) movingHud = config.radar;
            if (hudEnabled("Welcomer") && hitsHud(x, y, config.welcome)) movingHud = config.welcome;
            if (movingHud != null) {
                grabX = x - movingHud.x;
                grabY = y - movingHud.y;
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (dragging != null) {
            dragging.position.setLocation((int) event.x() - grabX, (int) event.y() - grabY);
            clampPanel(dragging);
            return true;
        }
        if (movingHud != null) {
            movingHud.setLocation((int) event.x() - grabX, (int) event.y() - grabY);
            clampHud(movingHud);
            return true;
        }
        if (sliding != null) {
            moveSlider(event.x());
            return true;
        }
        return super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            dragging = null;
            movingHud = null;
            sliding = null;
            sliderPanel = null;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        for (Panel panel : panels.reversed()) {
            if (inside(x, y, panel.position.x, panel.position.y, PANEL_WIDTH, bottom(panel) - panel.position.y)) {
                panel.scroll = Math.clamp(panel.scroll - (int) Math.round(vertical * ROW_HEIGHT * 2),
                    0, maxScroll(panel, panel.rows().size()));
                return true;
            }
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (waitingForKey != null) {
            if (event.key() != GLFW.GLFW_KEY_ESCAPE) {
                waitingForKey.key = event.key() == GLFW.GLFW_KEY_BACKSPACE ? GLFW.GLFW_KEY_UNKNOWN : event.key();
                waitingForKey.keyDown = true;
            }
            waitingForKey = null;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        config.save();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int bottom(Panel panel) {
        int headerBottom = panel.position.y + HEADER_HEIGHT;
        return Math.max(headerBottom, Math.min(height - 17, headerBottom + panel.rows().size() * ROW_HEIGHT));
    }

    private int maxScroll(Panel panel, int rows) {
        return Math.max(0, rows * ROW_HEIGHT - (bottom(panel) - panel.position.y - HEADER_HEIGHT));
    }

    private void clampPanel(Panel panel) {
        panel.position.x = Math.clamp(panel.position.x, 0, Math.max(0, width - PANEL_WIDTH));
        panel.position.y = Math.clamp(panel.position.y, 22, Math.max(22, height - HEADER_HEIGHT - 32));
    }

    private void clampHud(Point point) {
        point.x = Math.clamp(point.x, 0, Math.max(0, width - PANEL_WIDTH));
        point.y = Math.clamp(point.y, 22, Math.max(22, height - HEADER_HEIGHT - 16));
    }

    private void moveSlider(double x) {
        sliding.setFraction((x - sliderPanel.position.x - 5) / (PANEL_WIDTH - 10));
    }

    private boolean hudEnabled(String name) {
        return panels.stream().flatMap(panel -> panel.modules.stream())
            .anyMatch(module -> module.enabled && module.name.equals(name));
    }

    private static boolean hitsHud(double x, double y, Point point) {
        return inside(x, y, point.x, point.y, PANEL_WIDTH, HEADER_HEIGHT);
    }

    private static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    private record Row(Module module, Module.Option option) {}

    private static final class Panel {
        final String title;
        final Point position;
        final List<Module> modules;
        Module expanded;
        boolean collapsed;
        int scroll;

        Panel(Module.Category category, Point position, List<Module> modules) {
            String name = category.name().toLowerCase(Locale.ROOT);
            this.title = Character.toUpperCase(name.charAt(0)) + name.substring(1);
            this.position = position;
            this.modules = modules;
        }

        List<Row> rows() {
            List<Row> rows = new ArrayList<>();
            if (!collapsed) {
                for (Module module : modules) {
                    rows.add(new Row(module, null));
                    if (module == expanded) {
                        for (Module.Option option : module.options) rows.add(new Row(module, option));
                    }
                }
            }
            return rows;
        }
    }
}
