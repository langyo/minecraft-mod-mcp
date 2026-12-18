package net.minecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.input.MouseButtonInfo;
import xyz.langyo.minecraft.mcp.common.FakeDesktop;
import xyz.langyo.minecraft.mcp.common.FakeMouse;

/**
 * MouseHandler of 26.2, reduced to what moves the cursor (javap of grabMouse,
 * releaseMouse, onMove and handleAccumulatedMovement), and to the callbacks
 * the mod's input helpers reach. The field and method names are the real ones.
 */
public class MouseHandler implements FakeMouse {
    // The doubles are declared as 26.2 declares them, and none is left out:
    // the cursor move of the agent's input takes the two positions out of
    // them in this order, one at a time.
    private final Minecraft minecraft;
    private double xpos;
    private double ypos;
    private double mousePressedTime;
    private double accumulatedDX;
    private double accumulatedDY;
    private double lastHandleMovementTime;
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
        xpos = minecraft.getWindow().getScreenWidth() / 2;
        ypos = minecraft.getWindow().getScreenHeight() / 2;
        InputConstants.grabOrReleaseMouse(minecraft.getWindow(), 212995, xpos, ypos);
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
        xpos = minecraft.getWindow().getScreenWidth() / 2;
        ypos = minecraft.getWindow().getScreenHeight() / 2;
        InputConstants.grabOrReleaseMouse(minecraft.getWindow(), 212993, xpos, ypos);
    }

    @Override
    public boolean grabbed() { return isMouseGrabbed(); }

    public boolean isMouseGrabbed() { return mouseGrabbed; }

    @Override
    public void userMovesMouse(double dx, double dy) {
        // 26.2 accumulates whenever the window is active, grabbed or not.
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

    // ---- the callbacks GLFW feeds, as the mod's InputInjectionHelper
    // reaches them (javap of onButton, onScroll, onMove and of the lambdas
    // of setup of 26.2). Their order here is not the one of 26.2's class:
    // the drop callback, which has the press callback's shape, and the
    // lambda of the cursor position, which has the scroll callback's, are
    // declared before the callbacks themselves. Which method of a shape
    // reflection hands out first is not fixed, and the mod must not depend
    // on it. ----

    private final StringBuilder input = new StringBuilder();

    /** The buttons as the table of mouse keys of 26.2 numbers them (javap
     *  of InputConstants.Type): GLFW's way. */
    private static String buttonName(int button) {
        return button == 0 ? "left" : button == 1 ? "right" : button == 2 ? "middle" : "button " + button;
    }

    /** lambda$setup$7: files dropped on the window. */
    private void lambda$setup$7(long window, java.util.List<java.lang.String> files, int action) {
        if (window != minecraft.getWindow().handle()) return;
        input.append("drop; ");
    }

    /** lambda$setup$0 hands over to lambda$setup$1: the cursor position. */
    private void lambda$setup$0(long window, double x, double y) { lambda$setup$1(window, x, y); }

    private void lambda$setup$1(long window, double x, double y) { onMove(window, x, y); }

    /** lambda$setup$2 hands over to lambda$setup$3: a button. */
    private void lambda$setup$2(long window, int button, int action, int modifiers) {
        lambda$setup$3(window, new MouseButtonInfo(button, modifiers), action);
    }

    private void lambda$setup$3(long window, MouseButtonInfo info, int action) { onButton(window, info, action); }

    private void onButton(long window, MouseButtonInfo info, int action) {
        if (window != minecraft.getWindow().handle()) return;
        input.append(buttonName(info.button())).append(' ').append(action == 1 ? "down" : "up").append("; ");
    }

    /** lambda$setup$4 hands over to lambda$setup$5: the scroll. */
    private void lambda$setup$4(long window, double x, double y) { lambda$setup$5(window, x, y); }

    private void lambda$setup$5(long window, double x, double y) { onScroll(window, x, y); }

    private void onScroll(long window, double xOffset, double yOffset) {
        if (window != minecraft.getWindow().handle()) return;
        input.append("scroll ").append(yOffset).append("; ");
    }

    private void onMove(long window, double x, double y) {
        if (window != minecraft.getWindow().handle()) return;
        input.append("move ").append(x).append(',').append(y).append("; ");
    }

    @Override
    public String takeInput() {
        String taken = input.toString();
        input.setLength(0);
        return taken;
    }

    @Override
    public int leftButton() { return 0; }
}
