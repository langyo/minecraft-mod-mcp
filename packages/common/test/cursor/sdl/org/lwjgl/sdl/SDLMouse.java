package org.lwjgl.sdl;

import xyz.langyo.minecraft.mcp.common.FakeDesktop;

/**
 * The slice of LWJGL's SDL bindings that vanilla grabs the mouse through
 * from 26.3 on (javap of InputConstants.grabMouse and releaseMouse of 26.3
 * and 26.4), over the fake desktop.
 */
public final class SDLMouse {
    private SDLMouse() {}

    public static boolean SDL_SetWindowRelativeMouseMode(long window, boolean enabled) {
        FakeDesktop.setConfined(enabled);
        return true;
    }

    public static boolean SDL_GetWindowRelativeMouseMode(long window) {
        return FakeDesktop.confined;
    }

    public static void SDL_WarpMouseInWindow(long window, float x, float y) {
        FakeDesktop.warpInWindow(x, y);
    }
}
