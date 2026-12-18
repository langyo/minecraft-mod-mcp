package org.lwjgl.glfw;

import xyz.langyo.minecraft.mcp.common.FakeDesktop;

/**
 * The slice of GLFW the mod and vanilla use, over the fake desktop. The
 * constants are those of the real class.
 */
public final class GLFW {
    public static final int GLFW_CURSOR = 0x00033001;
    public static final int GLFW_CURSOR_NORMAL = 0x00034001;
    public static final int GLFW_CURSOR_HIDDEN = 0x00034002;
    public static final int GLFW_CURSOR_DISABLED = 0x00034003;

    private GLFW() {}

    public static void glfwSetInputMode(long window, int mode, int value) {
        if (mode != GLFW_CURSOR) throw new IllegalArgumentException("mode " + mode);
        if (value != GLFW_CURSOR_NORMAL && value != GLFW_CURSOR_HIDDEN && value != GLFW_CURSOR_DISABLED) {
            throw new IllegalArgumentException("cursor " + value);
        }
        FakeDesktop.setConfined(value == GLFW_CURSOR_DISABLED);
    }

    public static int glfwGetInputMode(long window, int mode) {
        if (mode != GLFW_CURSOR) throw new IllegalArgumentException("mode " + mode);
        return FakeDesktop.confined ? GLFW_CURSOR_DISABLED : GLFW_CURSOR_NORMAL;
    }

    public static void glfwSetCursorPos(long window, double x, double y) {
        FakeDesktop.warpInWindow(x, y);
    }
}
