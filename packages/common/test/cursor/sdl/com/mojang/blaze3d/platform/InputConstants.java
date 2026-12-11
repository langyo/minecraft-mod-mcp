package com.mojang.blaze3d.platform;

/**
 * The grab of the SDL era, as 26.3 and 26.4 perform it (javap of
 * InputConstants.grabMouse and releaseMouse): the cursor is warped in the
 * window first, then relative mode is switched.
 */
public class InputConstants {
    public static void grabMouse(Window window, double x, double y) {
        org.lwjgl.sdl.SDLMouse.SDL_WarpMouseInWindow(window.handle(), (float) x, (float) y);
        org.lwjgl.sdl.SDLMouse.SDL_SetWindowRelativeMouseMode(window.handle(), true);
    }

    public static void releaseMouse(Window window, double x, double y) {
        org.lwjgl.sdl.SDLMouse.SDL_WarpMouseInWindow(window.handle(), (float) x, (float) y);
        org.lwjgl.sdl.SDLMouse.SDL_SetWindowRelativeMouseMode(window.handle(), false);
    }
}
