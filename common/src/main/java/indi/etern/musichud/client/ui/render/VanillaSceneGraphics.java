package indi.etern.musichud.client.ui.render;

import indi.etern.musichud.client.ui.render.gpu.blaze3d.TextureSampling;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.client.gui.Font;
import org.joml.Matrix3x2fStack;

public class VanillaSceneGraphics implements SceneGraphics {
    private final GuiGraphicsExtractor graphics;

    public VanillaSceneGraphics(GuiGraphicsExtractor graphics) {
        this.graphics = graphics;
    }

    public GuiGraphicsExtractor vanilla() {
        return graphics;
    }

    @Override
    public Matrix3x2fStack pose() {
        return graphics.pose();
    }

    @Override
    public void nextStratum() {
        graphics.nextStratum();
    }

    @Override
    public void drawString(Font font, String text, int x, int y, int color, boolean dropShadow) {
        graphics.text(font, text, x, y, color, dropShadow);
    }

    @Override
    public void fill(int fromX, int fromY, int toX, int toY, int color) {
        graphics.fill(fromX, fromY, toX, toY, color);
    }

    @Override
    public int guiWidth() {
        return graphics.guiWidth();
    }

    @Override
    public int guiHeight() {
        return graphics.guiHeight();
    }

    @Override
    public void pushScissor(int fromX, int fromY, int toX, int toY) {
        graphics.enableScissor(fromX, fromY, toX, toY);
    }

    @Override
    public void popScissor() {
        graphics.disableScissor();
    }
}
