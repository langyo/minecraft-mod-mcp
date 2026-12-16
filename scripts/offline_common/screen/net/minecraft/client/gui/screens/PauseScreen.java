package net.minecraft.client.gui.screens;

/**
 * A stand-in for the pause screen, under the class name the common code looks
 * it up by. It is on the class path of the second run of OfflineCheck only;
 * scripts/test_common_offline.py compiles it apart from everything else.
 */
public class PauseScreen {
    public final boolean showPauseMenu;

    public PauseScreen(boolean showPauseMenu) { this.showPauseMenu = showPauseMenu; }
}
