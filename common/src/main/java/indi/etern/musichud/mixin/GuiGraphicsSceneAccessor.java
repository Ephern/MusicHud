package indi.etern.musichud.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.state.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GuiGraphics.class)
public interface GuiGraphicsSceneAccessor {
    @Accessor("guiRenderState")
    GuiRenderState music_hud$guiRenderState();
}
