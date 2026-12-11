package org.lwjgl.input;

import xyz.langyo.minecraft.mcp.common.FakeDesktop;

/**
 * LWJGL2's mouse over the fake desktop, as LWJGL 2.9 behaves on Windows
 * (Mouse.setGrabbed and Mouse.setCursorPosition of 2.9.0 and of 2.9.4:
 * javap; WindowsDisplay.grabMouse, setCursorPosition and centerCursor): a
 * grab remembers where the mouse believed the cursor in the window and, in
 * a window that is in front, hides the cursor, clips it to the window and
 * moves it to the window's centre, where every poll that saw movement puts
 * it back. Letting go shows the cursor, lifts the clip, and moves the
 * cursor back to where it was when the grab began - the last place the
 * mouse saw it over the window -, and the mouse believes the cursor there
 * from then on. The mouse moves the cursor to a place of its own only
 * while it is not grabbed (Mouse.setCursorPosition). All of it in window
 * coordinates, counted from the lower left corner.
 */
public final class Mouse {
    /** grab_x and grab_y: where the mouse believed the cursor, in the
     *  window, when the grab began. */
    private static int grabX = FakeDesktop.WIDTH / 2;
    private static int grabY = FakeDesktop.HEIGHT / 2;

    private Mouse() {}

    public static void setGrabbed(boolean grabbed) {
        boolean was = FakeDesktop.confined;
        if (grabbed && !was) {
            // "store location mouse was grabbed"
            grabX = getX();
            grabY = getY();
        }
        if (!grabbed && was) {
            // "move mouse back to location it was grabbed before ungrabging",
            // through the mouse's own move.
            FakeDesktop.lwjgl2Move(grabX, grabY);
        }
        FakeDesktop.setConfined(grabbed);
        // WindowsDisplay.centerCursor: a grab centres the cursor only in a
        // window that is in front.
        if (grabbed && FakeDesktop.windowActive) FakeDesktop.warpToWindowCentre();
    }

    /** The grabbed LWJGL2 mouse is the state the old clients go by. */
    public static boolean isGrabbed() {
        return FakeDesktop.confined;
    }

    /** Where the mouse believes the cursor: the last place it saw the
     *  cursor over its window, or put it itself. In window coordinates,
     *  counted from the lower left corner. */
    public static int getX() { return FakeDesktop.inWindowX(); }

    public static int getY() { return FakeDesktop.inWindowY(); }

    /** Asked for while the mouse is grabbed, the place is only what the
     *  mouse reports for the event that follows: no cursor is moved, and no
     *  release ends anywhere else for it. */
    public static void setCursorPosition(int x, int y) {
        if (FakeDesktop.confined) return;
        if (FakeDesktop.mouseNotCreated) throw new IllegalStateException("Mouse is not created");
        FakeDesktop.lwjgl2Move(x, y);
    }
}
