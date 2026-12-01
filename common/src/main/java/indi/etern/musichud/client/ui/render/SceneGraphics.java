package indi.etern.musichud.client.ui.render;

import net.minecraft.client.gui.Font;
import org.joml.Matrix3x2fStack;

public interface SceneGraphics {
    Matrix3x2fStack pose();

    void nextStratum();

    void drawString(Font font, String text, int x, int y, int color, boolean dropShadow);

    void fill(int fromX, int fromY, int toX, int toY, int color);

    int guiWidth();

    int guiHeight();

    void pushScissor(int fromX, int fromY, int toX, int toY);

    void popScissor();
}
