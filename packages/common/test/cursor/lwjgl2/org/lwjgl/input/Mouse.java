package org.lwjgl.input;

import xyz.langyo.minecraft.mcp.common.FakeDesktop;

/**
 * LWJGL2's mouse over the fake desktop, as LWJGL 2.9 behaves on Windows
 * (Mouse.setGrabbed, WindowsMouse, WindowsDisplay): a grab remembers where
 * the cursor was in the window, and, in a window that has the focus, hides
 * the cursor, clips it to the window and moves it to the window's centre,
 * where every poll that saw movement puts it back. Letting go shows the
 * cursor, lifts the clip, and moves the cursor back to where it was when
 * the grab began - the last place LWJGL2 saw it inside the window, in
 * window coordinates from the lower left corner.
 */
public final class Mouse {
    private static int grabX = FakeDesktop.WIDTH / 2;
    private static int grabY = FakeDesktop.HEIGHT / 2;

    private Mouse() {}

    public static void setGrabbed(boolean grabbed) {
        if (grabbed) {
            if (!FakeDesktop.confined) {
                // "store location mouse was grabbed"
                grabX = FakeDesktop.inWindowX();
                grabY = FakeDesktop.inWindowY();
                FakeDesktop.setConfined(true);
            }
            // WindowsDisplay.centerCursor: only a window in front is centred.
            if (FakeDesktop.windowActive) FakeDesktop.warpToWindowCentre();
        } else {
            if (!FakeDesktop.confined) return;
            // "move mouse back to location it was grabbed before ungrabbing"
            FakeDesktop.setConfined(false);
            FakeDesktop.warpInWindow(grabX, FakeDesktop.HEIGHT - 1 - grabY);
        }
    }

    /** The grabbed LWJGL2 mouse is the state the old clients go by. */
    public static boolean isGrabbed() {
        return FakeDesktop.confined;
    }

    /** In window coordinates, from the lower left corner. While the mouse
     *  is grabbed this only moves where the next release puts the cursor. */
    public static void setCursorPosition(int x, int y) {
        if (FakeDesktop.confined) {
            grabX = x;
            grabY = y;
        } else {
            FakeDesktop.warpInWindow(x, FakeDesktop.HEIGHT - 1 - y);
        }
    }
}
