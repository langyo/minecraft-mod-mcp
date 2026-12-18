package net.minecraft.client;

import xyz.langyo.minecraft.mcp.common.FakeDesktop;
import xyz.langyo.minecraft.mcp.common.FakeGame;

/**
 * Minecraft of the 1.12.2 Forge build under the names it has at runtime
 * there - the launcher deobfuscates to SRG names - and reduced to what the
 * cursor guard looks at. Vanilla holds the mouse through the LWJGL2 mouse
 * alone; what it remembers is that it has the in-game focus (field_71415_G).
 * It takes the focus, with a grab, when a screen closes on a world or when a
 * click reaches a game that believes it lost it, and gives it up, with a
 * release, when a screen opens.
 */
public class Minecraft implements FakeGame {
    private static Minecraft instance;

    /** field_71417_B */
    public final MouseHelper field_71417_B = new MouseHelper();
    /** field_71441_e */
    private Object field_71441_e;
    /** field_71462_r */
    private Object field_71462_r;
    /** field_71415_G, inGameHasFocus */
    private boolean field_71415_G;
    private boolean windowActive = true;
    /** This client has no window object, and the mod's scan for one takes
     *  this for it all the same, as it does on the real 1.12.2 build: the
     *  number it digs up from here is no window's. */
    private final xyz.langyo.minecraft.mcp.common.FrameClock frameClock = new xyz.langyo.minecraft.mcp.common.FrameClock();

    public Minecraft() {
        instance = this;
    }

    public static Minecraft getInstance() { return instance; }

    public boolean isWindowActive() { return windowActive; }

    public boolean hasIngameFocus() { return field_71415_G; }

    @Override
    public MouseHelper mouse() { return field_71417_B; }

    /** A screen closing on a world: displayGuiScreen(null), then the focus. */
    @Override
    public void enterWorld() {
        field_71441_e = new Object();
        field_71462_r = null;
        func_71381_h();
    }

    /** displayGuiScreen(screen): the focus is given up, the mouse let go. */
    @Override
    public void openScreen() {
        field_71462_r = new Object();
        func_71364_i();
    }

    @Override
    public void closeScreen() {
        field_71462_r = null;
        if (field_71441_e != null) func_71381_h();
    }

    @Override
    public void leaveWorld() {
        field_71441_e = null;
        field_71462_r = new Object();
        func_71364_i();
    }

    @Override
    public void standNowhere() {
        field_71441_e = null;
        field_71462_r = null;
    }

    /** A click that reaches a game which believes it lost the focus, with no
     *  screen up: the focus is taken, with a grab (runTick). */
    @Override
    public void clickInWorld() {
        if (field_71462_r == null) func_71381_h();
    }

    @Override
    public void setWindowActive(boolean active) {
        windowActive = active;
        FakeDesktop.windowActive = active;
    }

    /** func_71381_h, setIngameFocus (javap of the 1.12.2 class): only a
     *  window that is active, and only when the game believes it lost the
     *  focus. */
    public void func_71381_h() {
        if (!windowActive || field_71415_G) return;
        field_71415_G = true;
        field_71417_B.func_74372_a();
    }

    /** func_71364_i, setIngameNotInFocus: nothing to let go when the game has
     *  no focus. */
    public void func_71364_i() {
        if (!field_71415_G) return;
        field_71415_G = false;
        field_71417_B.func_74373_b();
    }
}
