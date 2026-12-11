package xyz.langyo.minecraft.mcp.common;

/** Vanilla's mouse handler of the fake game, as the cursor guard test drives it. */
public interface FakeMouse {
    /** Vanilla's own grab. */
    void grab();

    /** Vanilla's own release. */
    void release();

    /** Vanilla's own release fails the next time it is called, as it does
     *  when its window is gone. */
    void failNextRelease();

    /** Vanilla's "the mouse is grabbed" flag, or the window system's state
     *  on the old clients that keep no such flag. */
    boolean grabbed();

    /** The user moving the physical mouse over the active window: what
     *  vanilla accumulates for the camera. */
    void userMovesMouse(double dx, double dy);

    /** What vanilla has accumulated for the camera, left and right. */
    double accumulatedX();

    /** The same, up and down. */
    double accumulatedY();

    /** True where vanilla keeps a "grabbed" flag of its own. */
    boolean keepsFlag();

    /** True where a grab moves the cursor to the window centre first. */
    boolean warpsOnGrab();

    /** How many of vanilla's releases took effect: a release is a no-op
     *  while vanilla does not believe in a grab. */
    int releases();

    /** What the game was told through the callbacks of its mouse handler
     *  since this was last asked, one entry per callback; cleared by asking.
     *  Empty where no window system feeds the handler such callbacks. */
    String takeInput();

    /** The number the window system gives the left mouse button: 0 on GLFW
     *  and on the LWJGL2 mouse, 1 on SDL. */
    int leftButton();

    /** Where the game believes the cursor is, in pixels of its window, as
     *  x and y: a click of the agent's is aimed by it. Null where the helper
     *  keeps no such position (the LWJGL2 mouse reports it). */
    double[] position();
}
