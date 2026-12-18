package org.lwjgl.glfw;

/**
 * GLFW as the runtime of Cleanroom on 1.12.2 carries it: on the classpath
 * next to the LWJGL2 API (the lwjgl2 folder is compiled with this one), and
 * with no window object the mod can name (issue #76 B7). The game of that
 * era grabs through the LWJGL2 mouse, so nothing here is the way to its
 * cursor. The mod has no window to name on this runtime, and GLFW called
 * with a window of its own making takes the JVM down: so every call counts,
 * and answers nothing.
 */
public final class GLFW {
    public static final int GLFW_CURSOR = 0x00033001;
    public static final int GLFW_CURSOR_NORMAL = 0x00034001;
    public static final int GLFW_CURSOR_HIDDEN = 0x00034002;
    public static final int GLFW_CURSOR_DISABLED = 0x00034003;

    /** How often the mod called GLFW on this runtime. Never is the rule. */
    public static int calls;

    private GLFW() {}

    private static UnsatisfiedLinkError called(long window) {
        calls++;
        return new UnsatisfiedLinkError("GLFW was called with window " + window + ", which this runtime never gave the mod");
    }

    public static void glfwSetInputMode(long window, int mode, int value) {
        throw called(window);
    }

    public static int glfwGetInputMode(long window, int mode) {
        throw called(window);
    }

    public static void glfwSetCursorPos(long window, double x, double y) {
        throw called(window);
    }
}
