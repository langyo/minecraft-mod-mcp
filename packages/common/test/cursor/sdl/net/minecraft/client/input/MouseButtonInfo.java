package net.minecraft.client.input;

/**
 * The button of a press as the 26.x handlers are handed it (javap of
 * MouseButtonInfo of 26.2 and of 26.4): a button and its modifier keys. A
 * record there; a final class here, at the Java 8 level the test compiles
 * at. The number is the one the window system in use gives the button: 0 is
 * the left one on 26.2 (GLFW), 1 is the left one on 26.4 (SDL).
 */
public final class MouseButtonInfo {
    private final int button;
    private final int modifiers;

    public MouseButtonInfo(int button, int modifiers) {
        this.button = button;
        this.modifiers = modifiers;
    }

    public int input() { return button; }

    public int button() { return button; }

    public int modifiers() { return modifiers; }
}
