package org.lwjgl.system.windows;

import java.nio.ByteBuffer;
import xyz.langyo.minecraft.mcp.common.FakeDesktop;

/** The slice of LWJGL's Win32 bindings the cursor guard reads the desktop
 *  cursor through, with the shape LWJGL 3.1 to 3.4 share, over the fake
 *  desktop. */
public final class User32 {
    private User32() {}

    /** Writes the POINT at the address: x, then y. */
    public static int nGetCursorPos(long point) {
        ByteBuffer buffer = org.lwjgl.system.MemoryUtil.bufferOf(point);
        buffer.putInt(0, FakeDesktop.cursorX);
        buffer.putInt(4, FakeDesktop.cursorY);
        return 1;
    }

    public static boolean SetCursorPos(int x, int y) {
        if (FakeDesktop.refuseMoves) return false;
        FakeDesktop.cursorX = x;
        FakeDesktop.cursorY = y;
        return true;
    }
}
