package com.mojang.blaze3d.platform;

import xyz.langyo.minecraft.mcp.common.FakeDesktop;

/** The game window of the GLFW era: a handle and a size. */
public class Window {
    public long handle() { return 0x7fff0001L; }
    public int getScreenWidth() { return FakeDesktop.WIDTH; }
    public int getScreenHeight() { return FakeDesktop.HEIGHT; }
}
