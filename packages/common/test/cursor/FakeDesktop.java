package xyz.langyo.minecraft.mcp.common;

/**
 * The desktop around the fake game, for the cursor guard test: where the
 * user's cursor is, and whether the window system under test confines it.
 * The fakes of each window system (the glfw/, sdl/ and lwjgl2/ folders next
 * to this file) only forward to this.
 */
public final class FakeDesktop {

    /** The game window's place on the desktop. */
    public static final int WINDOW_X = 100, WINDOW_Y = 100, WIDTH = 854, HEIGHT = 480;
    /** Where the user's cursor is before the test touches it. */
    public static final int HOME_X = 534, HOME_Y = 233;

    /** Where the user's cursor is. */
    public static int cursorX = HOME_X;
    public static int cursorY = HOME_Y;
    /** Where the LWJGL2 mouse believes the cursor: the last place it saw
     *  the cursor over its window (it only hears of the cursor there), or
     *  put it itself, in window coordinates from the lower left corner. */
    private static int inWindowX = HOME_X - WINDOW_X;
    private static int inWindowY = HEIGHT - 1 - (HOME_Y - WINDOW_Y);

    /** Whether the window system confines the cursor: GLFW_CURSOR_DISABLED,
     *  SDL relative mode, a grabbed LWJGL2 mouse. */
    public static boolean confined;

    /** How many confinements began. A vanilla grab adds one; the guard must
     *  never add one, except by vanilla's own grab when it hands the mouse
     *  over. */
    public static int confinements;

    /** Whether the game window is the one in front. The LWJGL2 mouse moves
     *  and holds the cursor only in a window that is; the other two window
     *  systems leave that check to vanilla. */
    public static boolean windowActive = true;

    /** Whether the window system refuses to move the cursor: Win32's
     *  SetCursorPos answers false and moves nothing. */
    public static boolean refuseMoves;

    /** Whether the LWJGL2 mouse is not created, and says so of any place it
     *  is asked to move the cursor to (Mouse is not created). */
    public static boolean mouseNotCreated;

    private FakeDesktop() {}

    public static int centreX() { return WINDOW_X + WIDTH / 2; }
    public static int centreY() { return WINDOW_Y + HEIGHT / 2; }

    /** The window system switching confinement on or off. */
    public static void setConfined(boolean value) {
        if (value && !confined) confinements++;
        confined = value;
    }

    /** A confinement no grab accounts for, switched on behind the game's back. */
    public static void forceConfined(boolean value) {
        confined = value;
    }

    /** What a vanilla grab does first: the cursor goes to the window centre. */
    public static void warpToWindowCentre() {
        warpInWindow(WIDTH / 2, HEIGHT / 2);
    }

    public static void warpInWindow(double x, double y) {
        cursorX = WINDOW_X + (int) x;
        cursorY = WINDOW_Y + (int) y;
        inWindowX = (int) x;
        inWindowY = HEIGHT - 1 - (int) y;
    }

    /** How many places the LWJGL2 mouse was asked to move the cursor to,
     *  its release of a grab included. */
    public static int mouseMoves;

    /** The LWJGL2 mouse's own move of the cursor (WindowsDisplay.setCursorPosition),
     *  in window coordinates from the lower left corner. The mouse believes
     *  the cursor there from then on whether the system moved it or not: a
     *  move that failed is only logged (nSetCursorPosition). */
    public static void lwjgl2Move(int x, int y) {
        mouseMoves++;
        inWindowX = x;
        inWindowY = y;
        if (!refuseMoves) {
            cursorX = WINDOW_X + x;
            cursorY = WINDOW_Y + (HEIGHT - 1 - y);
        }
    }

    public static int inWindowX() { return inWindowX; }
    public static int inWindowY() { return inWindowY; }

    /** The user or the test moves the cursor somewhere on the desktop. */
    public static void moveCursor(int x, int y) {
        cursorX = x;
        cursorY = y;
        int wx = x - WINDOW_X, wy = y - WINDOW_Y;
        if (wx >= 0 && wx < WIDTH && wy >= 0 && wy < HEIGHT) {
            inWindowX = wx;
            inWindowY = HEIGHT - 1 - wy;
        }
    }

    public static boolean cursorIsAt(int x, int y) {
        return cursorX == x && cursorY == y;
    }
}
