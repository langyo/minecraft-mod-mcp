package xyz.langyo.minecraft.mcp.mod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Mouse;
import xyz.langyo.minecraft.mcp.common.ReflectionHelper;

@Mixin(Mouse.class)
public abstract class MouseMixin {

    @Shadow private double cursorDeltaX;
    @Shadow private double cursorDeltaY;
    @Shadow private boolean cursorLocked;

    @Inject(method = "tick", at = @At("HEAD"))
    private void suppressInControlMode(CallbackInfo ci) {
        if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) {
            this.cursorDeltaX = 0.0;
            this.cursorDeltaY = 0.0;
            this.cursorLocked = false;
        }
    }

    // Vanilla locks the cursor whenever the open screen goes away (entering a
    // world, closing any menu) and confines it to the window. While the agent
    // owns the input the user's cursor has to stay free, so the lock is
    // refused at its source instead of being undone on the next tick.
    @Inject(method = "lockCursor", at = @At("HEAD"), cancellable = true)
    private void refuseLockInControlMode(CallbackInfo ci) {
        if (ReflectionHelper.isMcpControlMode()) {
            this.cursorLocked = false;
            ReflectionHelper.noteGrabRefused();
            ci.cancel();
        }
    }
}
