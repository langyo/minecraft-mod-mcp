package xyz.langyo.minecraft.mcp.common;

/** The fake game, as the cursor guard test drives it. Every implementation
 *  stands for one window system and does what vanilla does on it. */
public interface FakeGame {
    FakeMouse mouse();

    /** Joins a world. Vanilla grabs the mouse when it does. */
    void enterWorld();

    /** Opens a screen. Vanilla releases the mouse when it does. */
    void openScreen();

    /** Closes the open screen. In a world, vanilla grabs the mouse. */
    void closeScreen();

    /** Leaves the world: no level, the title screen is up. */
    void leaveWorld();

    /** No world and no screen: the moment a disconnect leaves. */
    void standNowhere();

    /** A click of the player's in the window, in a world with no screen:
     *  where vanilla does not hold the mouse - after an exit of control mode
     *  over the API, for one - it takes it. */
    void clickInWorld();

    /** Vanilla only grabs the mouse of a window it considers active. */
    void setWindowActive(boolean active);
}
