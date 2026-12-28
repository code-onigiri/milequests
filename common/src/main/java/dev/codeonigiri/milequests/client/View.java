package dev.codeonigiri.milequests.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * A screen's content. The {@code Screen} class itself differs between Minecraft versions, so each
 * target wraps views in its own thin one and forwards input here.
 *
 * <p>Buttons are immediate mode: drawing one also registers where it can be clicked.
 */
public abstract class View {
    static final int TEXT = 0xFFE8E8E8;
    static final int MUTED = 0xFF9A9A9A;
    static final int GOOD = 0xFF6BD66B;
    static final int GOLD = 0xFFFFC83D;
    static final int BAD = 0xFFFF6B6B;
    static final int PANEL = 0xF0202024;
    static final int EDGE = 0xFF55555C;

    private record Hit(int x, int y, int width, int height, Runnable action) {
    }

    private final List<Hit> hits = new ArrayList<>();
    protected int width;
    protected int height;

    public void resize(int width, int height) {
        this.width = width;
        this.height = height;
    }

    public abstract void render(GuiGraphics g, int mouseX, int mouseY, float partialTick);

    public boolean mouseClicked(double x, double y, int button) {
        return button == 0 && press(x, y);
    }

    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return false;
    }

    public boolean mouseReleased(double x, double y, int button) {
        return false;
    }

    public boolean scroll(double x, double y, double amount) {
        return false;
    }

    public boolean keyPressed(int key, int scanCode, int modifiers) {
        return false;
    }

    public boolean charTyped(char character, int modifiers) {
        return false;
    }

    /** Handles escape; false closes the screen. */
    public boolean back() {
        return false;
    }

    protected static Font font() {
        return Minecraft.getInstance().font;
    }

    protected void clearHits() {
        hits.clear();
    }

    protected void hit(int x, int y, int width, int height, Runnable action) {
        hits.add(new Hit(x, y, width, height, action));
    }

    protected boolean press(double x, double y) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (inside(x, y, hit.x, hit.y, hit.width, hit.height)) {
                hit.action.run();
                return true;
            }
        }
        return false;
    }

    static boolean inside(double mx, double my, int x, int y, int width, int height) {
        return mx >= x && my >= y && mx < x + width && my < y + height;
    }

    static void frame(GuiGraphics g, int x, int y, int width, int height, int fill, int edge) {
        g.fill(x, y, x + width, y + height, edge);
        g.fill(x + 1, y + 1, x + width - 1, y + height - 1, fill);
    }

    static void text(GuiGraphics g, Component text, int x, int y, int color) {
        g.drawString(font(), text, x, y, color, false);
    }

    /** Draws text cut off to fit {@code width}. */
    static void fitted(GuiGraphics g, Component text, int x, int y, int width, int color) {
        String value = text.getString();
        if (font().width(value) > width) {
            value = font().plainSubstrByWidth(value, Math.max(0, width - font().width("…"))) + "…";
        }
        g.drawString(font(), value, x, y, color, false);
    }

    static void icon(GuiGraphics g, ItemStack stack, int x, int y) {
        g.renderItem(stack, x, y);
    }

    static int buttonWidth(Component label) {
        return font().width(label) + 10;
    }

    /** A 14 pixel high button; returns its width. */
    int button(GuiGraphics g, Component label, int x, int y, int mouseX, int mouseY, Runnable action) {
        int width = buttonWidth(label);
        boolean hovered = inside(mouseX, mouseY, x, y, width, 14);
        g.fill(x, y, x + width, y + 14, hovered ? 0xFFFFFFFF : 0xFF000000);
        g.fill(x + 1, y + 1, x + width - 1, y + 13, 0xFF9C9C9C);
        g.fill(x + 2, y + 2, x + width - 1, y + 13, 0xFF4C4C52);
        g.fill(x + 2, y + 2, x + width - 2, y + 12, hovered ? 0xFF7A80A8 : 0xFF6A6A72);
        text(g, label, x + 5, y + 3, 0xFFFFFFFF);
        hit(x, y, width, 14, action);
        return width;
    }

    /** A popup list of choices, drawn above everything else. */
    record Menu(int x, int y, List<Component> labels, List<Runnable> actions) {
        Menu(int x, int y) {
            this(x, y, new ArrayList<>(), new ArrayList<>());
        }

        Menu add(Component label, Runnable action) {
            labels.add(label);
            actions.add(action);
            return this;
        }
    }

    void menu(GuiGraphics g, Menu menu, int mouseX, int mouseY, Runnable close) {
        clearHits();
        hit(0, 0, width, height, close);
        int w = menu.labels().stream().mapToInt(label -> font().width(label)).max().orElse(0) + 12;
        int h = menu.labels().size() * 14 + 4;
        int x = Math.min(menu.x(), width - w - 2);
        int y = Math.min(menu.y(), height - h - 2);
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        frame(g, x, y, w, h, PANEL, EDGE);
        for (int i = 0; i < menu.labels().size(); i++) {
            int row = y + 2 + i * 14;
            if (inside(mouseX, mouseY, x + 1, row, w - 2, 14)) {
                g.fill(x + 1, row, x + w - 1, row + 14, 0xFF50567A);
            }
            text(g, menu.labels().get(i), x + 6, row + 3, TEXT);
            Runnable action = menu.actions().get(i);
            hit(x, row, w, 14, () -> {
                close.run();
                action.run();
            });
        }
        g.pose().popPose();
    }
}
