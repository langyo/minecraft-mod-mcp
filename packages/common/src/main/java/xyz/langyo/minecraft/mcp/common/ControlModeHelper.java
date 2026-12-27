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
            // [DeepCraft 定制] 已移除控制鼠标的功能：不再调用 CursorGuard.takeOver 接管/锁定光标。
            // 这里的 control mode 现在只是一个状态标志（供状态查询使用），不会碰鼠标。
            mcpControlMode = true;
            mcpControlModeEnterTime = System.currentTimeMillis();
            pauseMenuSuppressed = false;
            mouseReleaseActive = false;
            logModEvent("enter_control_mode", "MCP took control");
            return JsonHelper.builder().put("control_mode", true).put("platform", "internal").put("hook", tickHookActive)
                .put("cursor", "untouched").build();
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
            // [DeepCraft 定制] 已移除控制鼠标的功能：不再调用 CursorGuard 做
            // 光标释放/归还/抓取；光标完全交给原版和玩家自己管。
            mcpControlMode = false;
            mcpControlModeExitTime = System.currentTimeMillis();
            logModEvent("exit_control_mode", "Manual control restored");
            mouseReleaseActive = false;
            waitingForRelease = true;
            ReflectionHelper.dbg("exitMcpControlMode: OFF (鼠标控制已移除)");
            if (pauseMenuSuppressed) {
                pauseMenuSuppressed = false;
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
            return JsonHelper.builder().put("control_mode", false).put("cursor", "untouched").build();
        } catch (Exception e) { return JsonHelper.error(e.getMessage()); }
    }

    /** The cursor mode as the guard last read it on the render thread. */
    private static String cursorModeForStatus() {
        // [DeepCraft 定制] 鼠标控制已移除，不再有光标状态可报。
        return "untouched";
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
        // [DeepCraft 定制] 已移除控制鼠标的功能：这里不再调用 CursorGuard.tick，
        // 客户端每 tick 都不会再去抢/锁/还原光标。
    }

    /** What the last guard pass saw: "normal" / "hidden" / "disabled" /
     *  "unknown", or "never-run" before the first guard tick. */
    public static String getLastCursorMode() {
        return cursorModeForStatus();
    }

    /** [DeepCraft 定制] 鼠标控制已移除：这些状态接口保留但恒为 0/空。 */
    public static int getGrabsReleased() { return 0; }

    /** [DeepCraft 定制] 鼠标控制已移除。 */
    public static String getLastGuardError() { return ""; }

    /** [DeepCraft 定制] 鼠标控制已移除。 */
    public static int getGuardErrors() { return 0; }

    /** [DeepCraft 定制] 已移除控制鼠标的功能：release_mouse 不再做任何光标操作，
     *  保留这个接口只是为了兼容旧的调用方。 */
    public static String releaseMouse(Object mc) {
        return JsonHelper.builder().put("mouse_released", false)
            .put("note", "mouse control removed").build();
    }

    /** [DeepCraft 定制] 已移除控制鼠标的功能：close_screen 只关屏幕，不再碰光标。 */
    public static String closeScreenAsAgent(Object mc, java.util.function.Supplier<String> close) {
        return close.get();
    }

    public static String closeScreenAsAgent(Object mc) {
        return closeScreenAsAgent(mc, () -> ReflectionHelper.closeScreen(mc));
    }

    public static String getMcpControlPauseTransferTranslationKey() { return "mcpmod.control.transfer"; }
}
