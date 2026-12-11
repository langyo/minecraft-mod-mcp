package net.minecraft.client;

import org.lwjgl.input.Mouse;
import xyz.langyo.minecraft.mcp.common.FakeDesktop;
import xyz.langyo.minecraft.mcp.common.FakeMouse;

/**
 * MouseHelper of the 1.12.2 Forge build under the names it has at runtime
 * there (the launcher deobfuscates to SRG names), reduced to what the
 * bytecode of the real one does (javap of net.minecraft.util.MouseHelper):
 * a grab that is the LWJGL2 mouse's and a release that puts the cursor at
 * the window centre first. It keeps no "grabbed" flag, and its deltas are
 * two ints under names the guard does not know.
 */
public class MouseHelper implements FakeMouse {
    /** deltaX of the frame (field_74377_a). */
    public int field_74377_a;
    /** deltaY of the frame (field_74375_b). */
    public int field_74375_b;
    private int releases;

    /** func_74372_a, grabMouseCursor: LWJGL2 does the rest. */
    public void func_74372_a() {
        Mouse.setGrabbed(true);
        field_74377_a = 0;
        field_74375_b = 0;
    }

    /** func_74373_b, ungrabMouseCursor: the cursor goes to the window centre
     *  and is let go. */
    // An int, not a boolean: the real helper has no boolean field at all,
    // and the test's own switch must not give it one.
    private int failNextRelease;

    @Override
    public void failNextRelease() { failNextRelease = 1; }

    public void func_74373_b() {
        if (failNextRelease > 0) {
            failNextRelease = 0;
            throw new IllegalStateException("the window is gone");
        }
        Mouse.setCursorPosition(FakeDesktop.WIDTH / 2, FakeDesktop.HEIGHT / 2);
        Mouse.setGrabbed(false);
        releases++;
    }

    @Override
    public void grab() { func_74372_a(); }

    @Override
    public void release() { func_74373_b(); }

    @Override
    public boolean grabbed() { return Mouse.isGrabbed(); }

    @Override
    public void userMovesMouse(double dx, double dy) {
        // LWJGL2 reports the raw movement of the cursor over its window,
        // grabbed or not (WindowsMouse.handleMouseMoved).
        if (FakeDesktop.windowActive) {
            field_74377_a += (int) dx;
            field_74375_b += (int) dy;
        }
    }

    /** What the camera turns by: EntityRenderer reads the deltas only while
     *  the game believes it has the in-game focus (javap of the 1.12.2
     *  class). */
    @Override
    public double accumulatedX() {
        return Minecraft.getInstance().hasIngameFocus() ? field_74377_a : 0.0;
    }

    @Override
    public double accumulatedY() {
        return Minecraft.getInstance().hasIngameFocus() ? field_74375_b : 0.0;
    }

    @Override
    public boolean keepsFlag() { return false; }

    @Override
    public boolean warpsOnGrab() { return true; }

    @Override
    public int releases() { return releases; }

    /** The LWJGL2 mouse has no callbacks a window system feeds the helper:
     *  the agent's input goes through that mouse, not through the helper. */
    @Override
    public String takeInput() { return ""; }

    @Override
    public int leftButton() { return 0; }

    /** The helper keeps no position of the cursor. */
    @Override
    public double[] position() { return null; }
}
