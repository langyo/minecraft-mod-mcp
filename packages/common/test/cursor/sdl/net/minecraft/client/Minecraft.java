package net.minecraft.client;

import com.mojang.blaze3d.platform.Window;
import xyz.langyo.minecraft.mcp.common.FakeGame;

/**
 * Minecraft of the SDL era, reduced to what the cursor guard looks at. The
 * names are the Mojang ones, except the open screen: 26.2 and later keep it
 * in the gui, which this fake flattens into a field the guard reaches
 * through the same ReflectionCache lookup.
 */
public class Minecraft implements FakeGame {
    private static Minecraft instance;

    private final Window window = new Window();
    public final MouseHandler mouseHandler = new MouseHandler(this);
    private Object level;
    private Object screen;
    public int missTime;
    private boolean windowActive = true;

    public Minecraft() {
        instance = this;
    }

    public static Minecraft getInstance() { return instance; }

    public Window getWindow() { return window; }

    public boolean isWindowActive() { return windowActive; }

    @Override
    public MouseHandler mouse() { return mouseHandler; }

    @Override
    public void enterWorld() {
        level = new Object();
        screen = null;
        mouseHandler.grabMouse();
    }

    @Override
    public void openScreen() {
        screen = new Object();
        mouseHandler.releaseMouse();
    }

    @Override
    public void closeScreen() {
        screen = null;
        mouseHandler.grabMouse();
    }

    @Override
    public void leaveWorld() {
        level = null;
        screen = new Object();
    }

    @Override
    public void standNowhere() {
        level = null;
        screen = null;
    }

    /** The mouse handler's press, with no screen up: the game does not hold
     *  the mouse, so it takes it. */
    @Override
    public void clickInWorld() {
        if (screen == null) mouseHandler.grabMouse();
    }

    @Override
    public void setWindowActive(boolean active) { windowActive = active; }
}
