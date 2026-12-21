package xyz.langyo.minecraft.mcp.mod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import xyz.langyo.minecraft.mcp.mod.ModDevMcpMod;

// MC 26.x replaced InGameHud#render with Hud#extractRenderState(GuiGraphicsExtractor).
// 26.4 dropped the callback's DeltaTracker parameter (26.3 carried
// extractRenderState(GuiGraphicsExtractor, DeltaTracker)); the partial tick
// still comes off the client's own DeltaTracker.
@Mixin(Hud.class)
public abstract class InGameHudMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void onExtractRenderState(GuiGraphicsExtractor ctx, CallbackInfo ci) {
        ModDevMcpMod mod = ModDevMcpMod.INSTANCE;
        if (mod != null) {
            mod.onInGameHudRender(ctx,
                    Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
        }
    }
}
