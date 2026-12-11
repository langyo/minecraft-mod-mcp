package xyz.langyo.minecraft.mcp.common;

import java.awt.Robot;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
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
    private static volatile boolean waitingForRelease = false;
    private static volatile boolean tickHookActive = false;

    private static int GLFW_CURSOR_VAL = -1;
    private static int GLFW_CURSOR_NORMAL_VAL = -1;
    private static boolean cursorCacheInit = false;
    private static Field mouseGrabbedField = null;
    private static Field accumulatedDXField = null;
    private static Field accumulatedDYField = null;
    private static boolean mouseFieldsInit = false;
    private static boolean hadScreenOnEnter = false;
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
            try {
                Object s = ReflectionCache.getCurrentScreen(mc);
                hadScreenOnEnter = (s != null);
            } catch (Exception ignored) {}
            pauseMenuSuppressed = false;
            mouseReleaseActive = false;
            forceCursorAndReleaseMouse(mc);
            logModEvent("enter_control_mode", "MCP took control");
            ReflectionHelper.dbg(tickHookActive
                ? "enterMcpControlMode: cursor forced to NORMAL"
                : "enterMcpControlMode: cursor forced to NORMAL, no tick hook observed yet");
            return JsonHelper.builder().put("control_mode", true).put("platform", "internal").put("hook", tickHookActive).build();
        } catch (Exception e) { return JsonHelper.error(e.getMessage()); }
    }

    public static String exitMcpControlMode(Object mc) {
        try {
            mcpControlMode = false;
            mcpControlModeExitTime = System.currentTimeMillis();
            logModEvent("exit_control_mode", "Manual control restored");
            mouseReleaseActive = false;
            waitingForRelease = true;
            if (McpConfig.isBackgroundInputMode()) {
                // Background input mode: never lock or confine the OS cursor
                // (issue #54) - GLFW would centre and ClipCursor the user's
                // desktop cursor even though the window is in the background.
                try {
                    Object mh = ReflectionCache.getMouseHandler(mc);
                    if (mh != null) {
                        initMouseFields(mh);
                        if (mouseGrabbedField != null) {
                            mouseGrabbedField.setBoolean(mh, false);
                        }
                    }
                } catch (Exception ignored) {}
                ReflectionHelper.dbg("exitMcpControlMode: background input mode, OS cursor untouched");
            } else if (ReflectionCache.LWJGL3) {
                try {
                    Object mh = ReflectionCache.getMouseHandler(mc);
                    if (mh != null) {
                        initMouseFields(mh);
                        for (Method m : mh.getClass().getMethods()) {
                            String n = m.getName();
                            if (m.getParameterCount() == 0 && (n.equals("lockCursor") || n.equals("method_1611") || n.equals("func_224798_b") || n.equals("grabMouse"))) {
                                m.setAccessible(true);
                                m.invoke(mh);
                                break;
                            }
                        }
                        if (mouseGrabbedField != null) {
                            mouseGrabbedField.setBoolean(mh, true);
                        }
                    }
                    long handle = WindowHelper.getWindowHandle(mc);
                    if (handle != 0) {
                        initCursorCache();
                        int GLFW_CURSOR_DISABLED = 212995;
                        try {
                            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
                            GLFW_CURSOR_DISABLED = glfw.getField("GLFW_CURSOR_DISABLED").getInt(null);
                        } catch (Exception ignored) {}
                        Method glfwSetInputMode = ReflectionCache.getGlfwSetInputModeMethod();
                        if (glfwSetInputMode != null) {
                            glfwSetInputMode.invoke(null, handle, GLFW_CURSOR_VAL, GLFW_CURSOR_DISABLED);
                        }
                    }
                    ReflectionHelper.dbg("exitMcpControlMode: locked cursor via lockCursor + GLFW_CURSOR_DISABLED");
                } catch (Exception ce) {
                    ReflectionHelper.dbg("exitMcpControlMode: failed: " + ce.getMessage());
                }
            } else {
                try {
                    Class<?> mouseClass = Class.forName("org.lwjgl.input.Mouse");
                    mouseClass.getMethod("setGrabbed", boolean.class).invoke(null, true);
                    ReflectionHelper.dbg("exitMcpControlMode LWJGL2: cursor grabbed");
                } catch (Exception e) {
                    ReflectionHelper.dbg("exitMcpControlMode LWJGL2: " + e.getMessage());
                }
            }
            ReflectionHelper.dbg("exitMcpControlMode: OFF");
            // If the era module canceled a pause menu while we were in
            // control mode (anti-pause behavior), bring the user's menu back
            // instead of leaving them with a swallowed screen (issue #76 B8).
            if (pauseMenuSuppressed) {
                pauseMenuSuppressed = false;
                try {
                    Object s = ReflectionCache.getCurrentScreen(mc);
                    if (s == null) {
                        ReflectionHelper.openPauseMenu(mc);
                        ReflectionHelper.dbg("exitMcpControlMode: restored suppressed pause menu");
                    }
                } catch (Exception e) {
                    ReflectionHelper.dbg("exitMcpControlMode: pause menu restore failed: " + e.getMessage());
                }
            }
            return JsonHelper.kv("control_mode", false);
        } catch (Exception e) { return JsonHelper.error(e.getMessage()); }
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
            exitMcpControlMode(mc);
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
                    if (n.equals("missTime") || n.equals("attackCooldown") || n.equals("field_1771")) {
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
        // In background input mode the un-grab guard also runs outside MCP
        // control mode: vanilla re-grabs the cursor on screen open/close and
        // would confine the user's desktop cursor via GLFW (issue #54).
        if (!mcpControlMode && !McpConfig.isBackgroundInputMode()) return;
        try {
            if (ReflectionCache.LWJGL3 && mcpControlMode) {
                forceCursorAndReleaseMouse(mc);
            } else if (ReflectionCache.LWJGL3) {
                releaseConfinedCursorIfDisabled(mc);
            }
            Object mouseHandler = ReflectionCache.getMouseHandler(mc);
            if (mouseHandler != null) {
                initMouseFields(mouseHandler);
                if (mouseGrabbedField != null && mouseGrabbedField.getBoolean(mouseHandler)) {
                    mouseGrabbedField.setBoolean(mouseHandler, false);
                }
                if (accumulatedDXField != null) accumulatedDXField.setDouble(mouseHandler, 0.0);
                if (accumulatedDYField != null) accumulatedDYField.setDouble(mouseHandler, 0.0);
            }
        } catch (Exception e) {
            ReflectionHelper.dbg("tickMcpControlMode: " + e.getMessage());
        }
    }

    public static String releaseMouse(Object mc) {
        ReflectionCache.initClassCache();
        try {
            long handle = WindowHelper.getWindowHandle(mc);
            if (handle != 0 && ReflectionCache.LWJGL3) {
                Method glfwSetInputMode = ReflectionCache.getGlfwSetInputModeMethod();
                if (glfwSetInputMode != null) {
                    glfwSetInputMode.invoke(null, handle, ReflectionCache.getGlfwCursor(), ReflectionCache.getGlfwCursorNormal());
                } else {
                    Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
                    glfw.getMethod("glfwSetInputMode", long.class, int.class, int.class)
                        .invoke(null, handle, glfw.getField("GLFW_CURSOR").getInt(null), glfw.getField("GLFW_CURSOR_NORMAL").getInt(null));
                }
            } else {
                // No verified GLFW window: LWJGL2 Mouse API instead of a
                // fabricated handle (issue #76 B7).
                try {
                    Class<?> mouseClass = Class.forName("org.lwjgl.input.Mouse");
                    mouseClass.getMethod("setGrabbed", boolean.class).invoke(null, false);
                } catch (Exception e) {
                    ReflectionHelper.dbg("releaseMouse LWJGL2: " + e.getMessage());
                }
            }
            Object mouseHandler = ReflectionCache.getMouseHandler(mc);
            if (mouseHandler != null) {
                for (Field f : ReflectionCache.getAllFields(mouseHandler.getClass())) {
                    String fn = f.getName().toLowerCase();
                    if (fn.contains("grabbed") && f.getType() == boolean.class) {
                        f.setAccessible(true);
                        f.setBoolean(mouseHandler, false);
                    }
                }
            }
            mouseReleaseActive = true;
            return JsonHelper.builder().put("mouse_released", true).put("continuous", true).build();
        } catch (Exception e) {
            return JsonHelper.error(e.getMessage());
        }
    }

    static void forceCursorAndReleaseMouse(Object mc) throws Exception {
        long handle = 0;
        if (ReflectionCache.LWJGL3) {
            // Only touch GLFW with a handle that came from a verified window
            // object; a fabricated handle crashes glfwSetInputMode natively
            // (issue #76 B7, Cleanroom 1.12.2 LWJGL3 has no Window object).
            handle = WindowHelper.getWindowHandle(mc);
            if (handle != 0) {
                initCursorCache();
                Method glfwSetInputMode = ReflectionCache.getGlfwSetInputModeMethod();
                if (glfwSetInputMode != null) {
                    glfwSetInputMode.invoke(null, handle, GLFW_CURSOR_VAL, GLFW_CURSOR_NORMAL_VAL);
                }
            }
        }
        if (handle == 0) {
            // No real GLFW window object (LWJGL2 eras, or LWJGL3 runtimes
            // without a Window holder): fall back to the LWJGL2 Mouse API.
            try {
                Class<?> mouseClass = Class.forName("org.lwjgl.input.Mouse");
                Method setGrabbed = mouseClass.getMethod("setGrabbed", boolean.class);
                setGrabbed.invoke(null, false);
            } catch (Exception e) {
                ReflectionHelper.dbg("forceCursor LWJGL2: " + e.getMessage());
            }
        }
        Object mouseHandler = ReflectionCache.getMouseHandler(mc);
        if (mouseHandler != null) {
            initMouseFields(mouseHandler);
            if (mouseGrabbedField != null) mouseGrabbedField.setBoolean(mouseHandler, false);
            if (accumulatedDXField != null) accumulatedDXField.setDouble(mouseHandler, 0.0);
            if (accumulatedDYField != null) accumulatedDYField.setDouble(mouseHandler, 0.0);
        }
    }

    private static void initCursorCache() throws Exception {
        if (cursorCacheInit) return;
        ReflectionCache.initClassCache();
        GLFW_CURSOR_VAL = ReflectionCache.getGlfwCursor();
        GLFW_CURSOR_NORMAL_VAL = ReflectionCache.getGlfwCursorNormal();
        cursorCacheInit = true;
    }

    /**
     * Background input mode only: if vanilla put the GLFW cursor into
     * DISABLED (which centres and ClipCursor-confines the user's desktop
     * cursor even for a background window, issue #54), flip it back to
     * NORMAL so the user keeps control of their cursor.
     */
    private static void releaseConfinedCursorIfDisabled(Object mc) {
        try {
            long handle = WindowHelper.getWindowHandle(mc);
            if (handle == 0) return;
            initCursorCache();
            int mode;
            try {
                java.lang.reflect.Method getMode = ReflectionCache.getGlfwClass().getMethod("glfwGetInputMode", long.class, int.class);
                mode = (Integer) getMode.invoke(null, handle, GLFW_CURSOR_VAL);
            } catch (Exception e) {
                return;
            }
            if (mode == ReflectionCache.getGlfwCursorDisabled()) {
                Method setMode = ReflectionCache.getGlfwSetInputModeMethod();
                if (setMode != null) {
                    setMode.invoke(null, handle, GLFW_CURSOR_VAL, GLFW_CURSOR_NORMAL_VAL);
                    ReflectionHelper.dbg("background mode: released vanilla cursor confinement");
                }
            }
        } catch (Exception e) {
            ReflectionHelper.dbg("releaseConfinedCursorIfDisabled: " + e.getMessage());
        }
    }

    private static void initMouseFields(Object mouseHandler) throws Exception {
        if (mouseFieldsInit) return;
        mouseFieldsInit = true;
        // Besides their official names, the three fields are looked up by the
        // names a production game gives them: field_198051_p, field_198048_m
        // and field_198049_n in the Forge SRG names up to 1.16.5, f_91520_,
        // f_91516_ and f_91517_ from 1.17.1 on, and field_1783, field_1789
        // and field_1787 in a production Fabric game. The ids were read from
        // the Forge mapping files of 1.14.4, 1.15.2, 1.16.1, 1.16.5, 1.17.1,
        // 1.20.1 and 1.20.4, and from the intermediary files of 1.14.4, 1.15.2,
        // 1.16.5 and 1.17.1 and the Yarn files of 1.18.2, 1.20.1 and 1.21.11.
        List<Field> booleanFields = new ArrayList<>();
        for (Field f : ReflectionCache.getAllFields(mouseHandler.getClass())) {
            String fn = f.getName().toLowerCase();
            if (f.getType() == boolean.class && (fn.contains("grabbed") || fn.contains("cursorlocked")
                    || fn.equals("f_91520_") || fn.equals("field_198051_p") || fn.equals("field_1783"))) {
                f.setAccessible(true);
                mouseGrabbedField = f;
                ReflectionHelper.dbg("cursor: found mouseGrabbed=" + f.getName());
            }
            if (f.getType() == double.class && (fn.contains("accumulateddx") || fn.contains("cursordeltax")
                    || fn.equals("f_91516_") || fn.equals("field_198048_m") || fn.equals("field_1789"))) {
                f.setAccessible(true);
                accumulatedDXField = f;
                ReflectionHelper.dbg("cursor: found accDX=" + f.getName());
            }
            if (f.getType() == double.class && (fn.contains("accumulateddy") || fn.contains("cursordeltay")
                    || fn.equals("f_91517_") || fn.equals("field_198049_n") || fn.equals("field_1787"))) {
                f.setAccessible(true);
                accumulatedDYField = f;
                ReflectionHelper.dbg("cursor: found accDY=" + f.getName());
            }
            if (f.getType() == boolean.class && fn.contains("cursor")) {
                booleanFields.add(f);
            }
        }
        if (mouseGrabbedField == null) {
            for (Field f : ReflectionCache.getAllFields(mouseHandler.getClass())) {
                if (f.getType() == boolean.class) {
                    f.setAccessible(true);
                    booleanFields.add(f);
                    ReflectionHelper.dbg("cursor: candidate boolean field: " + f.getName());
                }
            }
            if (booleanFields.size() == 1) {
                mouseGrabbedField = booleanFields.get(0);
                ReflectionHelper.dbg("cursor: using sole boolean field as mouseGrabbed: " + mouseGrabbedField.getName());
            }
        }
        if (mouseGrabbedField == null) {
            ReflectionHelper.dbg("cursor: WARNING - mouseGrabbedField not found, camera rotation suppression will not work");
        }
    }

    public static String getMcpControlPauseTransferTranslationKey() { return "mcpmod.control.transfer"; }
}
