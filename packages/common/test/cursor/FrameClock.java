package xyz.langyo.minecraft.mcp.common;

/**
 * An object that a scan for a window holder takes for one, on the clients up
 * to 1.12.2. No class of those clients is a window - there is neither GLFW
 * nor SDL to name one to - so the scan of last resort goes by shape, and an
 * object with a long and an int to give is taken for the window
 * (WindowHelper.isWindowHolderType). Which object it is on the real 1.12.2
 * build was not looked for; a game on it answered "unknown" for a cursor the
 * guard could have read, by the number that scan handed it. The long here is
 * far above the first 4 GiB, as a pointer is (WindowHelper.looksLikeWindowHandle).
 */
public final class FrameClock {
    private long frame = 0x3_0000_0000L;

    public long lastFrame() { return frame; }

    public int frames() { return 20; }
}
