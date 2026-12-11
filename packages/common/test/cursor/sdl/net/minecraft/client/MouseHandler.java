package net.minecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.input.MouseButtonInfo;
import xyz.langyo.minecraft.mcp.common.FakeMouse;

/**
 * MouseHandler of 26.3 and 26.4, reduced to what moves the cursor (javap of
 * grabMouse, releaseMouse and onMove), and to the callbacks the mod's input
 * helpers reach. The field and method names are the real ones.
 */
public class MouseHandler implements FakeMouse {
    // The doubles are declared as 26.4 declares them, and none is left out:
    // the cursor move of the agent's input takes the two positions out of
    // them in this order, one at a time.
    private static final double MOUSE_INPUT_SWITCH_DISTANCE = 7.0;
    private final Minecraft minecraft;
    private double xpos;
    private double ypos;
    private double mousePressedTime;
    private double accumulatedDX;
    private double accumulatedDY;
    private double lastHandleMovementTime;
    private double inputTypeAnchorX;
    private double inputTypeAnchorY;
    private boolean mouseGrabbed;
    private int releases;

    public MouseHandler(Minecraft minecraft) {
        this.minecraft = minecraft;
    }

    @Override
    public double[] position() { return new double[]{xpos, ypos}; }

    @Override
    public void grab() { grabMouse(); }

    public void grabMouse() {
        if (!minecraft.isWindowActive()) return;
        if (mouseGrabbed) return;
        mouseGrabbed = true;
        xpos = minecraft.getWindow().getScreenWidth() / 2.0;
        ypos = minecraft.getWindow().getScreenHeight() / 2.0;
        InputConstants.grabMouse(minecraft.getWindow(), xpos, ypos);
        minecraft.missTime = 10000;
    }

    @Override
    public void release() { releaseMouse(); }

    private boolean failNextRelease;

    @Override
    public void failNextRelease() { failNextRelease = true; }

    public void releaseMouse() {
        if (!mouseGrabbed) return;
        if (failNextRelease) {
            failNextRelease = false;
            throw new IllegalStateException("the window is gone");
        }
        mouseGrabbed = false;
        releases++;
        xpos = minecraft.getWindow().getScreenWidth() / 2.0;
        ypos = minecraft.getWindow().getScreenHeight() / 2.0;
        InputConstants.releaseMouse(minecraft.getWindow(), xpos, ypos);
    }

    @Override
    public boolean grabbed() { return isMouseGrabbed(); }

    public boolean isMouseGrabbed() { return mouseGrabbed; }

    @Override
    public void userMovesMouse(double dx, double dy) {
        if (minecraft.isWindowActive()) {
            accumulatedDX += dx;
            accumulatedDY += dy;
        }
    }

    @Override
    public double accumulatedX() { return accumulatedDX; }

    @Override
    public double accumulatedY() { return accumulatedDY; }

    @Override
    public boolean keepsFlag() { return true; }

    @Override
    public boolean warpsOnGrab() { return true; }

    @Override
    public int releases() { return releases; }

    /** What the camera turn of handleAccumulatedMovement reads. */
    public double cameraInput() {
        double turn = mouseGrabbed ? accumulatedDX : 0.0;
        accumulatedDX = 0.0;
        accumulatedDY = 0.0;
        return turn;
    }

    // ---- the callbacks SDL feeds, as the mod's InputInjectionHelper reaches
    // them (javap of onButton and onScroll of 26.4). ----

    private final StringBuilder input = new StringBuilder();

    /** The buttons as the table of mouse keys of 26.4 numbers them (javap
     *  of InputConstants.Type): SDL's way. */
    private static String buttonName(int button) {
        return button == 1 ? "left" : button == 3 ? "right" : button == 2 ? "middle" : "button " + button;
    }

    public void onButton(long window, MouseButtonInfo info, int action) {
        if (window != minecraft.getWindow().handle()) return;
        input.append(buttonName(info.button())).append(' ').append(action == 1 ? "down" : "up").append("; ");
    }

    public void onScroll(long window, double xOffset, double yOffset) {
        if (window != minecraft.getWindow().handle()) return;
        input.append("scroll ").append(yOffset).append("; ");
    }

    @Override
    public String takeInput() {
        String taken = input.toString();
        input.setLength(0);
        return taken;
    }

    @Override
    public int leftButton() { return 1; }
}
