package com.mojang.blaze3d.platform;

/**
 * The grab of the GLFW era, as 26.2 and every version before it perform it
 * (javap of InputConstants.grabOrReleaseMouse): the cursor goes to the
 * position first, then the input mode is set.
 */
public class InputConstants {
    public static void grabOrReleaseMouse(Window window, int mode, double x, double y) {
        org.lwjgl.glfw.GLFW.glfwSetCursorPos(window.handle(), x, y);
        org.lwjgl.glfw.GLFW.glfwSetInputMode(window.handle(), org.lwjgl.glfw.GLFW.GLFW_CURSOR, mode);
    }
}
