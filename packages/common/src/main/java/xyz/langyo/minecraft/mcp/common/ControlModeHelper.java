package xyz.langyo.minecraft.mcp.common;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ControlModeHelper {

    private static volatile boolean mcpControlMode = false;
    private static volatile long mcpControlModeEnterTime = 0;
    private static volatile long mcpControlModeExitTime = 0;
    private static volatile java.util.function.Consumer<String[]> eventLogger = null;

    private static volatile int overlayResumeX = -999, overlayResumeY = -999, overlayResumeW, overlayResumeH;
    private static volatile int overlayMenuX = -999, overlayMenuY = -999, overlayMenuW, overlayMenuH;
    private static volatile int overlayTransferX = -999, overlayTransferY = -999, overlayTransferW, overlayTransferH;

    private static volatile boolean mouseReleaseActive = false;
    /** Where an era module stands in for vanilla's mouse helper while
     *  control mode lasts - the Forge builds up to 1.12.2 - it puts vanilla's
     *  own back through this, on every way out of control mode, before the
     *  mouse is handed to the player through it. */
    private static volatile Runnable vanillaMouseRestore;
    /** Brings back the pause menu an era module swallowed while control mode
     *  lasted; the test stands in for vanilla's screen. */
    private static volatile java.util.function.Consumer<Object> pauseMenuRestore = ReflectionHelper::openPauseMenu;
    private static volatile boolean waitingForRelease = false;
    private static volatile boolean tickHookActive = false;
    // Set by the era modules when they cancel a pause-menu GUI while MCP
    // control mode is active (anti-pause). Exiting control mode then
    // reopens the pause menu so the user's screen is not swallowed
    // (issue #76 B8).
    private static volatile boolean pauseMenuSuppressed = false;

    private ControlModeHelper() {}

    public static void setEventLogger(java.util.function.Consumer<String[]> logger) { eventLogger = logger; }

    private static void logModEvent(String method, String detail) {
        java.util.function.Consumer<String[]> l = eventLogger;
        if (l != null) try { l.accept(new String[]{method, detail}); } catch (Exception ignored) {}
    }

    public static boolean isMcpControlMode() { return mcpControlMode; }

    /** Era modules call this when they cancel a pause menu while control
     *  mode is active; exiting control mode then restores it (issue #76 B8). */
    public static void notePauseMenuSuppressed() { pauseMenuSuppressed = true; }

    public static boolean isWaitingForRelease() { return waitingForRelease; }

    public static void clearWaitingForRelease() { waitingForRelease = false; }

    public static boolean shouldSuppressInput() {
        if (!mcpControlMode && mcpControlModeExitTime > 0) {
            return System.currentTimeMillis() - mcpControlModeExitTime < 200;
        }
        return false;
    }

    public static String enterMcpControlMode(Object mc) {
        ReflectionCache.initClassCache();
        try {
            mcpControlMode = true;
            mcpControlModeEnterTime = System.currentTimeMillis();
            pauseMenuSuppressed = false;
            mouseReleaseActive = false;
            // The cursor is freed here and then on every client tick by
            // CursorGuard, for as long as control mode lasts.
            CursorGuard.takeOver(mc);
            logModEvent("enter_control_mode", "MCP took control");
            ReflectionHelper.dbg(tickHookActive
                ? "enterMcpControlMode: cursor guard active"
                : "enterMcpControlMode: cursor guard active, no tick hook observed yet");
            return JsonHelper.builder().put("control_mode", true).put("platform", "internal").put("hook", tickHookActive)
                .put("cursor", CursorGuard.liveCursorMode(mc)).build();
        } catch (Exception e) { return JsonHelper.error(e.getMessage()); }
    }

    public static String exitMcpControlMode(Object mc) {
        return exitMcpControlMode(mc, false);
    }

    /**
     * Leaves control mode and hands the game back to vanilla.
     *
     * The game may only take the cursor as the player's own doing. When the
     * player clicked the overlay inside the game with a world loaded and no
     * screen open, that is the state vanilla holds the mouse in, so it is
     * handed over the vanilla way. Everywhere else - a menu, the title
     * screen, and every exit an agent asked for over the API - the cursor
     * stays free and vanilla takes it on the player's next click, instead of
     * the grab this used to force on every exit: it warped the player's
     * desktop cursor into the window centre and confined it there, behind a
     * menu or behind other windows, with no click of theirs to blame.
     */
    public static String exitMcpControlMode(Object mc, boolean playerHandover) {
        try {
            mcpControlMode = false;
            mcpControlModeExitTime = System.currentTimeMillis();
            logModEvent("exit_control_mode", "Manual control restored");
            mouseReleaseActive = false;
            waitingForRelease = true;
            Runnable restore = vanillaMouseRestore;
            if (restore != null) {
                try {
                    restore.run();
                } catch (Throwable t) {
                    ReflectionHelper.dbg("exitMcpControlMode: vanilla's mouse helper not put back: " + t);
                }
            }
            boolean handOver = playerHandover && !McpConfig.isBackgroundInputMode() && CursorGuard.vanillaWouldGrab(mc);
            boolean handedOver = handOver && CursorGuard.grabLikeVanilla(mc);
            if (handedOver) {
                ReflectionHelper.dbg("exitMcpControlMode: player clicked back into the game, mouse handed over as vanilla holds it");
            } else {
                CursorGuard.release(mc, false);
                ReflectionHelper.dbg(handOver
                    ? "exitMcpControlMode: vanilla grab not found, cursor left free for the player's next click"
                    : "exitMcpControlMode: cursor left free, the player's next click in the game takes it");
            }
            ReflectionHelper.dbg("exitMcpControlMode: OFF");
            // If the era module canceled a pause menu while we were in
            // control mode (anti-pause behavior), bring the user's menu back
            // instead of leaving them with a swallowed screen (issue #76 B8).
            // Not over a game the player has just taken back by hand: they
            // clicked to play, and the menu would open the moment the mouse
            // was handed over, and take it out of their hands again.
            if (pauseMenuSuppressed) {
                pauseMenuSuppressed = false;
                if (handedOver) {
                    ReflectionHelper.dbg("exitMcpControlMode: the player took the game back, the pause menu they asked for before is not opened over their play");
                } else {
                    try {
                        Object s = ReflectionCache.getCurrentScreen(mc);
                        if (s == null) {
                            pauseMenuRestore.accept(mc);
                            ReflectionHelper.dbg("exitMcpControlMode: restored suppressed pause menu");
                        }
                    } catch (Exception e) {
                        ReflectionHelper.dbg("exitMcpControlMode: pause menu restore failed: " + e.getMessage());
                    }
                }
            }
            return JsonHelper.builder().put("control_mode", false).put("cursor", CursorGuard.liveCursorMode(mc)).build();
        } catch (Exception e) { return JsonHelper.error(e.getMessage()); }
    }

    /** The cursor mode as the guard last read it on the render thread. */
    private static String cursorModeForStatus() {
        return tickHookActive ? CursorGuard.lastCursorMode() : "never-run";
    }

    public static void setOverlayButtonBounds(int rx, int ry, int rw, int rh, int mx, int my, int mw, int mh) {
        overlayResumeX = rx; overlayResumeY = ry; overlayResumeW = rw; overlayResumeH = rh;
        overlayMenuX = mx; overlayMenuY = my; overlayMenuW = mw; overlayMenuH = mh;
    }

    public static void setTransferButtonBounds(int x, int y, int w, int h) {
        overlayTransferX = x; overlayTransferY = y; overlayTransferW = w; overlayTransferH = h;
    }

    public static String handleTransferOverlayClick(int guiX, int guiY, Object mc) {
        if (mcpControlMode) return "already_in_control_mode";
        if (System.currentTimeMillis() - mcpControlModeExitTime < 500) return "cooldown";
        boolean hit = guiX >= overlayTransferX && guiX <= overlayTransferX + overlayTransferW
                   && guiY >= overlayTransferY && guiY <= overlayTransferY + overlayTransferH;
        if (hit) {
            enterMcpControlMode(mc);
            try {
                Object screen = ReflectionCache.getCurrentScreen(mc);
                if (screen != null) {
                    String cn = screen.getClass().getName().toLowerCase();
                    if (cn.contains("ingamemenu") || cn.contains("pausemenu") || cn.contains("pausescreen")
                            || cn.contains("gamemenu") || cn.contains("options")) {
                        ReflectionCache.setScreen(mc, null);
                    }
                }
            } catch (Exception e) {
                System.err.println("[MCP] handleTransferOverlayClick closeScreen failed: " + e.getMessage());
            }
            return "transfer_to_mcp";
        }
        return "missed";
    }

    public static String handleOverlayClick(int guiX, int guiY, Object mc) {
        if (!mcpControlMode) return "not_in_control_mode";
        if (System.currentTimeMillis() - mcpControlModeEnterTime < 300) return "cooldown";
        boolean hitResume = guiX >= overlayResumeX && guiX <= overlayResumeX + overlayResumeW
                         && guiY >= overlayResumeY && guiY <= overlayResumeY + overlayResumeH;
        boolean hitMenu = guiX >= overlayMenuX && guiX <= overlayMenuX + overlayMenuW
                       && guiY >= overlayMenuY && guiY <= overlayMenuY + overlayMenuH;
        if (hitResume) {
            // The player clicked inside the game to take it back.
            exitMcpControlMode(mc, true);
            return "resume_manual";
        }
        if (hitMenu) {
            exitMcpControlMode(mc);
            ReflectionHelper.openPauseMenu(mc);
            return "system_menu";
        }
        return "blocked";
    }

    public static boolean isMouseReleaseActive() { return mouseReleaseActive; }

    public static void setVanillaMouseRestore(Runnable restore) {
        vanillaMouseRestore = restore;
    }

    static void setPauseMenuRestore(java.util.function.Consumer<Object> restore) {
        pauseMenuRestore = restore;
    }

    private static volatile Field missTimeField;
    private static volatile boolean missTimeReported;

    /**
     * Called by the era mixins after they cancelled vanilla's cursor grab in
     * control mode. The grab also armed vanilla's post-grab attack delay
     * (missTime, attackCooldown up to 1.21.11): a left button that is still
     * held when the screen goes away does not attack until it is released.
     * Keep that part, or the click that closed a screen would hit the world
     * behind it.
     */
    public static void noteGrabRefused() {
        try {
            Object mc = ReflectionHelper.getMinecraftInstance();
            if (mc == null) return;
            Field f = missTimeField;
            if (f == null) {
                for (Field cand : ReflectionCache.getAllFields(mc.getClass())) {
                    String n = cand.getName();
                    if (cand.getType() != int.class || Modifier.isStatic(cand.getModifiers())) continue;
                    // field_71429_W and f_91078_ are the SRG ids of it on the
                    // Forge builds from 1.13.2 to 1.16.4 and from 1.16.5 to
                    // 1.20.4 (read from the same tables as the ids in
                    // CursorGuard).
                    if (n.equals("missTime") || n.equals("attackCooldown") || n.equals("field_1771")
                        || n.equals("field_71429_W") || n.equals("f_91078_")) {
                        cand.setAccessible(true);
                        f = cand;
                        missTimeField = cand;
                        ReflectionHelper.dbg("noteGrabRefused: attack delay is " + n);
                        break;
                    }
                }
                if (f == null && !missTimeReported) {
                    missTimeReported = true;
                    ReflectionHelper.dbg("noteGrabRefused: no attack-delay field on " + mc.getClass().getName());
                }
            }
            if (f != null) f.setInt(mc, 10000);
        } catch (Throwable e) {
            // Runs inside a mixin handler: nothing may reach vanilla from here.
            ReflectionHelper.dbg("noteGrabRefused: " + e);
        }
    }

    public static void tickMcpControlMode(Object mc) {
        // Latches once the era entry's client-tick handler has actually run,
        // so the control-mode status reports a real hook state (issue #45).
        tickHookActive = true;
        // In control mode the guard owns the cursor. In background input mode
        // it also runs outside control mode: vanilla grabs the cursor on
        // screen open/close and would confine the user's desktop cursor
        // (issue #54).
        try {
            CursorGuard.tick(mc, mcpControlMode || McpConfig.isBackgroundInputMode());
        } catch (Throwable e) {
            CursorGuard.recordError(e);
            ReflectionHelper.dbg("tickMcpControlMode: " + e.getMessage());
        }
    }

    /** What the last guard pass saw: "normal" / "hidden" / "disabled" /
     *  "unknown", or "never-run" before the first guard tick. */
    public static String getLastCursorMode() {
        return cursorModeForStatus();
    }

    /** How many grabs the guard has undone since the game started. */
    public static int getGrabsReleased() { return CursorGuard.grabsReleased(); }

    /** The last error the cursor guard hit, or "" while it hit none. It is
     *  never cleared: one that happened once stays visible. */
    public static String getLastGuardError() { return CursorGuard.lastGuardError(); }

    /** How many errors the cursor guard has hit since the game started: one
     *  that keeps growing says the error is still happening. */
    public static int getGuardErrors() { return CursorGuard.guardErrors(); }

    /** Frees the cursor for the player. Where the game had it, the cursor
     *  shows up again where vanilla's own release puts it - at the window
     *  centre, or on the LWJGL 2 clients where LWJGL 2 had it when the grab
     *  began. Vanilla holds it again from its next grab of its own. */
    public static String releaseMouse(Object mc) {
        ReflectionCache.initClassCache();
        boolean released = CursorGuard.release(mc, false);
        mouseReleaseActive = true;
        return JsonHelper.builder().put("mouse_released", true).put("released_grab", released)
            .put("continuous", true).put("cursor", CursorGuard.lastCursorMode()).build();
    }

    /** close_screen, a tool that answers outside control mode as well, where
     *  the guard makes no pass: vanilla takes the mouse when a screen closes
     *  on a world in a window that is in front, and the agent's call would
     *  take the user's cursor that way. So the grab is undone the moment the
     *  screen has closed, and the cursor is back where it was; the player's
     *  next click in the window takes the mouse, as after an exit over the
     *  API. In control mode, and in background input mode, this is the grab
     *  the next pass of the guard would undo, only sooner. On the render
     *  thread, as the close is. */
    public static String closeScreenAsAgent(Object mc, java.util.function.Supplier<String> close) {
        int[] cursor = CursorGuard.desktopPosition();
        try {
            return close.get();
        } finally {
            try {
                CursorGuard.agentClosedScreen(mc, cursor);
            } catch (Throwable e) {
                CursorGuard.recordError(e);
                ReflectionHelper.dbg("closeScreenAsAgent: " + e.getMessage());
            }
        }
    }

    public static String closeScreenAsAgent(Object mc) {
        return closeScreenAsAgent(mc, () -> ReflectionHelper.closeScreen(mc));
    }

    public static String getMcpControlPauseTransferTranslationKey() { return "mcpmod.control.transfer"; }
}
