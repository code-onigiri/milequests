package dev.codeonigiri.milequests.neoforge;

import dev.codeonigiri.milequests.client.View;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Shows a {@link View} as a screen. */
final class ViewScreen extends Screen {
    private final View view;

    ViewScreen(View view) {
        super(Component.translatable("milequests.title"));
        this.view = view;
    }

    @Override
    protected void init() {
        view.resize(width, height);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        view.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Views draw their own backdrop; the vanilla blur would sit on top of it.
    }

    @Override
    public boolean isPauseScreen() {
        // The integrated server has to keep running to answer claims and edits.
        return false;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return view.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return view.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return view.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double amount) {
        return view.scroll(x, y, amount);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (!view.back()) {
                onClose();
            }
            return true;
        }
        return view.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        return view.charTyped(character, modifiers);
    }
}
