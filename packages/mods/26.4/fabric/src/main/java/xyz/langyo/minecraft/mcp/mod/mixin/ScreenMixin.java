package xyz.langyo.minecraft.mcp.mod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import xyz.langyo.minecraft.mcp.mod.ModDevMcpMod;

// MC 26.x replaced Screen#render with extractRenderState(GuiGraphicsExtractor).
// 26.4 dropped the callback's (mouseX, mouseY, partialTick) parameters (26.3
// carried extractRenderState(GuiGraphicsExtractor, int, int, float)); the
// cursor position comes off the mouse handler the same way vanilla fed it in.
@Mixin(Screen.class)
public abstract class ScreenMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void onExtractRenderState(GuiGraphicsExtractor ctx, CallbackInfo ci) {
        ModDevMcpMod mod = ModDevMcpMod.INSTANCE;
        if (mod != null) {
            Minecraft mc = Minecraft.getInstance();
            mod.onScreenRender(ctx, (Screen) (Object) this,
                    (int) mc.mouseHandler.getScaledXPos(mc.getWindow()),
                    (int) mc.mouseHandler.getScaledYPos(mc.getWindow()), 0.0F);
        }
    }
}
