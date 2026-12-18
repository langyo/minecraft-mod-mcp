package xyz.langyo.minecraft.mcp.common;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Keeps the OS cursor under the user's control while MCP holds the game.
 *
 * In control mode, and always in background input mode, the game may not
 * confine, hide or move the desktop cursor. Vanilla does all three on its own
 * events - a screen closing, a click in a world, a world being joined - and it
 * does so through whichever window system the version runs on: GLFW up to
 * 26.2, SDL from 26.3, where no GLFW class exists at all, the LWJGL 2 mouse
 * up to 1.12.2. A grab warps the OS cursor to the window centre first - on
 * GLFW and SDL always, on the LWJGL 2 mouse when its window is the one in
 * front. This guard undoes a grab on the next client tick, through the window
 * system actually in use, and puts the cursor back where the user had it.
 * Outside control mode and background input mode the guard makes no pass,
 * but a screen the agent's tool closes does not take the cursor either:
 * that grab is undone the moment the screen has closed (agentClosedScreen).
 *
 * The window systems are only called on the render thread. The desktop
 * cursor is read by a thread of its own, because the render thread stands
 * still while a world loads. The diagnostics are published through
 * volatiles for the HTTP thread to read.
 */
final class CursorGuard {

    private CursorGuard() {}

    /** The window system the game reads its mouse through. */
    enum Backend { GLFW, SDL, LWJGL2, NONE }

    /** How often the desktop cursor is read into the history below. */
    private static final long SAMPLE_PERIOD_MS = 25;
    /** How many readings of the desktop cursor are kept: about six seconds. */
    private static final int SAMPLES = 256;

    // Vanilla's grab and release, by the names its mappings give them:
    // Mojang (Mojang names at runtime on NeoForge, on Forge from 1.20.6 and
    // on the unobfuscated 26.x builds), Yarn, Fabric intermediary, and the
    // SRG ids of the Forge builds, which keep them at runtime:
    //  - 1.8-1.12.2: func_74372_a (read from MCP's tables of 1.8.9 and 1.12.2
    //    and from the bytecode of the 1.12.2 helper; those helpers keep no
    //    "grabbed" flag and grab through the LWJGL2 mouse alone);
    //  - 1.13.2-1.16.4: func_198034_i / func_198032_j;
    //  - 1.16.5-1.20.4: m_91601_ / m_91602_.
    // The last two sets, and the flag and the camera deltas below, were read
    // out of the two tables each version is built from, Mojang's client.txt
    // (official -> obfuscated) and MCPConfig's joined.tsrg (obfuscated ->
    // SRG), joined through the obfuscated names, for all 21 versions from
    // 1.14.4 to 1.20.4: the same ids all through each range. 1.13.2 has no
    // client mappings of Mojang's; its ids were read out of MCPConfig's
    // table of it against the bytecode of the vanilla jar, and are the ones
    // of 1.14.4. The 1.20.1 ones were also read back from the bytecode of
    // its SRG-named runtime jar.
    private static final String[] GRAB_METHOD_NAMES = {"grabMouse", "lockCursor", "method_1612", "grabMouseCursor", "func_74372_a",
        "func_198034_i", "m_91601_"};
    private static final String[] RELEASE_METHOD_NAMES = {"releaseMouse", "unlockCursor", "method_1610", "ungrabMouseCursor",
        "func_198032_j", "m_91602_"};

    // What vanilla's mouse handler keeps: the "grabbed" flag and the camera
    // deltas, where its names are not Mojang's or Yarn's. field_1783,
    // field_1789 and field_1787 are Fabric intermediary (mouseGrabbed,
    // cursorDeltaX, cursorDeltaY); the others are the SRG ids of the Forge
    // builds of 1.13.2-1.16.4 and of 1.16.5-1.20.4, from the same tables.
    private static final String[] GRABBED_FIELD_NAMES = {"field_1783", "field_198051_p", "f_91520_"};
    private static final String[] DELTA_X_FIELD_NAMES = {"field_1789", "field_198048_m", "f_91516_"};
    private static final String[] DELTA_Y_FIELD_NAMES = {"field_1787", "field_198049_n", "f_91517_"};

    // What the 1.7-1.12 clients remember in place of that flag: that they
    // have the in-game focus, which they take with a grab and give up with a
    // release. By the SRG ids their Forge builds keep at runtime - read from
    // MCP's tables of 1.8.9 and 1.12.2 and from the bytecode of the 1.12.2
    // classes, where the focus is what the click handling, the screen changes
    // and the camera turn read.
    private static final String INGAME_FOCUS_FIELD = "field_71415_G";
    private static final String INGAME_FOCUS_METHOD = "func_71381_h";
    private static volatile Field ingameFocusField;
    private static volatile boolean focusFieldInit;

    private static volatile Backend backend = Backend.NONE;
    private static volatile boolean backendResolved;
    private static volatile String backendNote = "";
    private static Method glfwGetInputMode;
    private static Method sdlGetRelativeMode, sdlSetRelativeMode, sdlWarpInWindow;
    private static Method lwjgl2IsGrabbed, lwjgl2SetGrabbed;
    /** Mouse.getX, Mouse.getY and Mouse.setCursorPosition of the LWJGL2 API,
     *  in that order; null where that API has them not. */
    private static Method[] lwjgl2CursorPosition;

    private static volatile Field mouseGrabbedField, accumulatedDXField, accumulatedDYField;
    private static volatile boolean mouseFieldsInit;

    private static volatile String lastCursorMode = "unknown";
    private static volatile int grabsReleased, cursorRestores;
    /** The last error the guard hit and how many it has hit. Neither is
     *  ever cleared: a failure that happened once stays visible, and a count
     *  that keeps growing says that it is still happening. */
    private static volatile String lastGuardError = "";
    private static volatile int guardErrors;

    /** The wall clock the guard reads, replaceable so a test can say how
     *  much time went by between a grab and the tick that undoes it. */
    static volatile LongSupplier clock = System::currentTimeMillis;

    // Where the user's cursor was, read into a small history by a thread of
    // its own: the render thread can stand still for the seconds a world
    // takes to load, and that is exactly when vanilla grabs.
    /** How many readings or moves of the desktop cursor in a row may fail
     *  before its route is given up: one exception is nothing to give up on,
     *  a route that fails again and again is. */
    private static final int MAX_CURSOR_FAILURES = 3;
    private static volatile boolean desktopCursorBroken;
    private static int cursorFailures;
    /** How far, in what the route reads, a put-back may land from where it
     *  was asked to go before the route is called not exact. */
    private static final int PUT_BACK_TOLERANCE = 16;
    /** Set once a put-back landed somewhere else than where it was asked to
     *  go, and nowhere but there: the cursor is not put back again in this
     *  game. The routes go on reading - their readings agree with each
     *  other, so they still tell whether the cursor moved - but a second
     *  try is a second jump of the user's cursor, and the cursor is free
     *  where it is. Never cleared: the scaling of a display does not change
     *  under a game. */
    private static volatile boolean putBackNotExact;
    private static volatile DesktopCursor desktopCursor =
        new DesktopCursors(new Win32DesktopCursor(), new AwtDesktopCursor());
    /** Two slots per reading: the packed position and the time of it. The
     *  array is also the lock of everything that reads or moves the desktop
     *  cursor and of the route it takes there. */
    private static final java.util.concurrent.atomic.AtomicLongArray samples =
        new java.util.concurrent.atomic.AtomicLongArray(SAMPLES * 2);
    private static volatile int sampleCount;
    private static volatile Thread sampler;
    private static volatile boolean samplerWanted;
    /** Render thread only: when the current and the previous pass began. */
    private static long passStarted, lastPassTime;

    static Backend backend() {
        if (!backendResolved) resolveBackend();
        return backend;
    }

    /** True where vanilla grabs the mouse through SDL: the 26.3+ clients,
     *  which ship no GLFW module at all (the manifests of 26.3 and 26.4 list
     *  lwjgl-sdl and no lwjgl-glfw), and a pack that puts both bindings on
     *  the classpath of such a client. The paths of this mod that gate on
     *  GLFW for the mouse ask here too. The keyboard goes by GLFW alone
     *  (InputInjectionHelper.sendKey): on these clients that path falls back
     *  to AWT's Robot, of which the JVM of a 26.x game has none (see
     *  Win32DesktopCursor below). */
    static boolean isSdl() {
        return backend() == Backend.SDL;
    }

    /** The number the game gives its left mouse button, for a click of the
     *  player's that a lane reads off a loader event. GLFW numbers the
     *  buttons from 0 and SDL from 1 (SDL_BUTTON_LEFT), and vanilla's own
     *  table of mouse keys follows its window system: key.mouse.left is 0 on
     *  26.2 and 1 on 26.4 (javap of InputConstants.Type of both). */
    static int leftMouseButton() {
        return isSdl() ? 1 : 0;
    }

    /** The number the game gives a mouse button the tools name GLFW's way: 0
     *  left, 1 right, 2 middle, 3 and up for the rest. Where the window
     *  system is SDL they are SDL's numbers instead - left 1, middle 2,
     *  right 3, and one more from the fourth button on - which is what the
     *  table of mouse keys of 26.4 says. */
    static int buttonForGame(int button) {
        if (!isSdl() || button < 0) return button;
        if (button == 0) return 1;
        if (button == 1) return 3;
        if (button == 2) return 2;
        return button + 1;
    }

    private static synchronized void resolveBackend() {
        if (backendResolved) return;
        Backend found = Backend.NONE;
        try {
            boolean glfw = present("org.lwjgl.glfw.GLFW");
            boolean sdl = present("org.lwjgl.sdl.SDLMouse");
            if (sdl && (!glfw || vanillaGrabsThroughSdl())) {
                Class<?> sdlMouse = Class.forName("org.lwjgl.sdl.SDLMouse");
                sdlGetRelativeMode = sdlMouse.getMethod("SDL_GetWindowRelativeMouseMode", long.class);
                sdlSetRelativeMode = sdlMouse.getMethod("SDL_SetWindowRelativeMouseMode", long.class, boolean.class);
                sdlWarpInWindow = sdlMouse.getMethod("SDL_WarpMouseInWindow", long.class, float.class, float.class);
                found = Backend.SDL;
            } else if (glfw) {
                ReflectionCache.initClassCache();
                glfwGetInputMode = Class.forName("org.lwjgl.glfw.GLFW").getMethod("glfwGetInputMode", long.class, int.class);
                found = Backend.GLFW;
            }
            // The LWJGL2 mouse is taken wherever its API is on the classpath,
            // not only where it is the window system. It is the only way to
            // the cursor of a client of the LWJGL 2 era that was moved to
            // LWJGL 3 and kept that API (Cleanroom on 1.12.2): that runtime
            // carries GLFW too, but no window object this mod can name, and
            // GLFW is never called without one - a handle made up for it
            // takes the JVM down (issue #76 B7). See lwjgl2Mouse for where
            // the cursor is that mouse's.
            if (present("org.lwjgl.input.Mouse")) {
                Class<?> mouse = Class.forName("org.lwjgl.input.Mouse");
                lwjgl2IsGrabbed = mouse.getMethod("isGrabbed");
                lwjgl2SetGrabbed = mouse.getMethod("setGrabbed", boolean.class);
                try {
                    lwjgl2CursorPosition = new Method[]{mouse.getMethod("getX"), mouse.getMethod("getY"),
                        mouse.getMethod("setCursorPosition", int.class, int.class)};
                } catch (Throwable t) {
                    // Not in that API: the cursor is put back through the route to the desktop cursor there.
                    ReflectionHelper.dbg("cursor: the LWJGL2 mouse cannot move the cursor: " + t);
                }
                if (found == Backend.NONE) found = Backend.LWJGL2;
            }
        } catch (Throwable t) {
            backendNote = " (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")";
        }
        backend = found;
        backendResolved = true;
        ReflectionHelper.dbg("cursor: window system is " + found + backendNote);
    }

    private static boolean present(String className) {
        try { Class.forName(className); return true; } catch (Throwable t) { return false; }
    }

    /** A mod pack can put both bindings on the classpath. Vanilla's own
     *  InputConstants tells which one it grabs through: the SDL-era class has
     *  grabMouse(Window, double, double), the GLFW-era one
     *  grabOrReleaseMouse(Window, int, double, double). */
    private static boolean vanillaGrabsThroughSdl() {
        try {
            for (Method m : Class.forName("com.mojang.blaze3d.platform.InputConstants").getDeclaredMethods()) {
                if (m.getName().equals("grabMouse") && Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 3) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** Whether the cursor here is the LWJGL2 mouse's. It is where that is
     *  the window system, the clients up to 1.12.2: they have no window
     *  object, and a scan for one can still dig up a number there, which is
     *  no window's (a game on 1.12.2 answered "unknown" for a cursor it
     *  could have read while the guard went by that number). And it is where
     *  GLFW or SDL is on the classpath next to the LWJGL2 API and there is
     *  no window the mappings named: a client of that era moved to LWJGL 3
     *  (Cleanroom), where GLFW and SDL are never called. */
    private static boolean lwjgl2Mouse(long handle) {
        if (backend() == Backend.LWJGL2) return lwjgl2IsGrabbed != null;
        return lwjgl2IsGrabbed != null && !WindowHelper.isHandleTrusted();
    }

    /** "disabled" while the game confines the cursor (GLFW_CURSOR_DISABLED, SDL
     *  relative mode, a grabbed LWJGL2 mouse), else "normal" or "hidden";
     *  "unknown" without a window or a query. */
    static String cursorMode(long handle) {
        try {
            // The LWJGL2 mouse belongs to the one display: there is no window
            // to name for it.
            if (lwjgl2Mouse(handle)) {
                return Boolean.TRUE.equals(lwjgl2IsGrabbed.invoke(null)) ? "disabled" : "normal";
            }
            if (handle == 0) return "unknown";
            switch (backend()) {
                case GLFW:
                    int mode = (Integer) glfwGetInputMode.invoke(null, handle, ReflectionCache.getGlfwCursor());
                    if (mode == ReflectionCache.getGlfwCursorDisabled()) return "disabled";
                    return mode == ReflectionCache.getGlfwCursorNormal() ? "normal" : "hidden";
                case SDL:
                    return Boolean.TRUE.equals(sdlGetRelativeMode.invoke(null, handle)) ? "disabled" : "normal";
                default:
                    return "unknown";
            }
        } catch (Throwable t) {
            return "unknown";
        }
    }

    static boolean isConfined(long handle) {
        return "disabled".equals(cursorMode(handle));
    }

    /** The mode right now, for a caller on the render thread. */
    static String liveCursorMode(Object mc) {
        return cursorMode(WindowHelper.getWindowHandle(mc));
    }

    static void setConfined(long handle, boolean confined) throws Exception {
        // The LWJGL2 mouse's, as cursorMode reads it.
        if (lwjgl2Mouse(handle)) {
            lwjgl2SetGrabbed.invoke(null, confined);
            return;
        }
        switch (backend()) {
            case GLFW:
                ReflectionCache.initClassCache();
                ReflectionCache.getGlfwSetInputModeMethod().invoke(null, handle, ReflectionCache.getGlfwCursor(),
                        confined ? ReflectionCache.getGlfwCursorDisabled() : ReflectionCache.getGlfwCursorNormal());
                return;
            case SDL:
                sdlSetRelativeMode.invoke(null, handle, confined);
                return;
            default:
        }
    }

    /** Moves the cursor inside the game window through that window's own
     *  system; false when there is none to move it through. */
    static boolean warpInWindow(long handle, double x, double y) {
        try {
            // Never GLFW or SDL without a window the mappings named.
            if (lwjgl2Mouse(handle)) return false;
            if (handle == 0) return false;
            switch (backend()) {
                case GLFW:
                    ReflectionCache.getGlfwSetCursorPosMethod().invoke(null, handle, x, y);
                    return true;
                case SDL:
                    sdlWarpInWindow.invoke(null, handle, (float) x, (float) y);
                    return true;
                default:
                    return false;
            }
        } catch (Throwable t) {
            return false;
        }
    }

    /** Control mode takes the game: remember where the user's cursor is while
     *  it is still free, then free it if vanilla is holding it. */
    static void takeOver(Object mc) {
        beginPass(true);
        // A route to the desktop cursor that was given up gets a new chance
        // with every take-over: one exception must not cost the put-back for
        // the rest of the game.
        forgetDesktopCursorFailures();
        startSampler();
        long handle = WindowHelper.getWindowHandle(mc);
        boolean confined = isConfined(handle);
        if (!confined) sampleDesktopCursor();
        enforce(mc, handle, confined);
    }

    /** One pass of the policy. Called every client tick; enforce is true in
     *  control mode and in background input mode. The rest of the time the
     *  pass only reads the cursor mode, so the status can say whether the
     *  game confines the cursor - and it reads through a window handle the
     *  mappings named, never one the shape scan dug up, or through the
     *  LWJGL2 mouse, which needs no window. */
    static void tick(Object mc, boolean enforce) {
        beginPass(false);
        if (enforce) startSampler(); else stopSampler();
        long handle = WindowHelper.getWindowHandle(mc);
        String mode = "unknown";
        if (enforce || WindowHelper.isHandleTrusted() || lwjgl2Mouse(handle)) mode = cursorMode(handle);
        lastCursorMode = mode;
        if (enforce) enforce(mc, handle, "disabled".equals(mode));
    }

    /** A grab undone in this pass happened after the previous pass began,
     *  so the readings since then say where the cursor was before it. On
     *  taking over there is no previous pass: the history starts here. */
    private static void beginPass(boolean fresh) {
        lastPassTime = passStarted;
        passStarted = clock.getAsLong();
        if (fresh) lastPassTime = passStarted;
    }

    private static void enforce(Object mc, long handle, boolean confined) {
        if (confined || isVanillaGrabbed(mc)) {
            release(mc, true);
            return;
        }
        quietDeltas(mc);
        sampleDesktopCursor();
    }

    /** Frees the OS cursor and makes vanilla agree that it is free. With
     *  putBack the cursor returns to where the user had it before the grab.
     *  Returns true when there was a grab to undo. */
    static boolean release(Object mc, boolean putBack) {
        long handle = WindowHelper.getWindowHandle(mc);
        boolean confined = isConfined(handle);
        boolean vanillaGrabbed = isVanillaGrabbed(mc);
        if (!confined && !vanillaGrabbed) {
            quietDeltas(mc);
            return false;
        }

        // Where the user's cursor was before the grab warped it, read before
        // anything is lifted: the newest reading that is not where the
        // cursor is right now. The lift moves the cursor as well - the
        // LWJGL2 mouse to where it saw the cursor when the grab began - but
        // that is no place to put it back to, so it is not looked for after
        // the lift. Where the window system is free already and only vanilla
        // still believes in the grab, vanilla's grab has warped the cursor
        // all the same (GLFW and SDL always do on a grab), so it goes back
        // from there too. The guard cleared the flag on its last pass, so
        // that grab is one pass old at most, and the put-back lands on a
        // reading at most one sampler interval behind the user. Not on the
        // LWJGL2 mouse where that mouse was not grabbed: vanilla can believe
        // in a grab it never took - the helper the mod puts in place on the
        // old lanes while control mode lasts refuses it - and nothing warped
        // the cursor then; a reading that differs from where the cursor is
        // is only the user moving it.
        int[] where = putBack && (confined || !lwjgl2Mouse(handle)) ? preGrabPosition() : null;
        Object mouseHandler = ReflectionCache.getMouseHandler(mc);
        if (confined) {
            // Vanilla's own release knows the bookkeeping of its window system
            // (26.4's also resets its input-type anchor: javap of its
            // releaseMouse). It returns at once once the flag is cleared, so
            // it has to come first.
            if (vanillaGrabbed && mouseHandler != null) invokeNamed(mouseHandler, RELEASE_METHOD_NAMES);
            // Vanilla's release was not found, or the confinement is one
            // nobody owns any more (an interrupted exit, a killed screen).
            if (isConfined(handle)) setConfinedQuietly(handle, false);
        }
        clearGrab(mc, mouseHandler);
        // Where no reading is left over, where the user had the cursor is
        // not known, and the cursor stays where the lift left it.
        if (where != null) moveDesktopCursor(where[0], where[1]);
        grabsReleased++;
        if (vanillaGrabbed) ControlModeHelper.noteGrabRefused();
        lastCursorMode = cursorMode(handle);
        sampleDesktopCursor();
        return true;
    }

    /** A screen the agent closed while nobody holds the game - close_screen
     *  answers outside control mode too, and there the guard makes no pass.
     *  Vanilla takes the mouse when a screen closes on a world in a window
     *  that is in front, which is how the player goes back to playing a menu
     *  of their own; closed by the agent's call, that would take the user's
     *  cursor with nobody holding the game. Called on the render thread,
     *  right after the screen closed, with the position the cursor had right
     *  before (desktopPosition): the grab is undone at once and the cursor
     *  is back where it was. The player's next click in the window takes the
     *  mouse, as after an exit over the API. False where nothing was grabbed.
     *  The lift is that of release; what differs is where the cursor goes:
     *  to where it was read a moment ago, not to a reading of the history,
     *  which nobody kept while the guard made no pass. */
    static boolean agentClosedScreen(Object mc, int[] whereTheCursorWas) {
        long handle = WindowHelper.getWindowHandle(mc);
        boolean confined = isConfined(handle);
        boolean vanillaGrabbed = isVanillaGrabbed(mc);
        if (!confined && !vanillaGrabbed) {
            quietDeltas(mc);
            return false;
        }
        Object mouseHandler = ReflectionCache.getMouseHandler(mc);
        if (confined) {
            // Vanilla's own release first, as in release.
            if (vanillaGrabbed && mouseHandler != null) invokeNamed(mouseHandler, RELEASE_METHOD_NAMES);
            if (isConfined(handle)) setConfinedQuietly(handle, false);
        }
        clearGrab(mc, mouseHandler);
        // Only where the grab and the lift moved the cursor: back to where it
        // was read a moment ago. (LWJGL2's release carries it to where that
        // mouse saw the cursor when the grab began, which is where the user
        // had it only while their cursor was over the game window.)
        int[] nowAt = desktopPosition();
        if (nowAt != null && whereTheCursorWas != null && (nowAt[0] != whereTheCursorWas[0] || nowAt[1] != whereTheCursorWas[1])) {
            moveDesktopCursor(whereTheCursorWas[0], whereTheCursorWas[1]);
        }
        grabsReleased++;
        if (vanillaGrabbed) ControlModeHelper.noteGrabRefused();
        return true;
    }

    /** Vanilla holds the cursor grabbed in exactly one state: a world is
     *  loaded and no screen is open - in a window it considers active, which
     *  its own grab insists on, so a handover through that grab checks it. */
    static boolean vanillaWouldGrab(Object mc) {
        try {
            if (ReflectionCache.getLevel(mc) == null) return false;
            return ReflectionCache.getCurrentScreen(mc) == null;
        } catch (Exception e) {
            return false;
        }
    }

    /** Hands the mouse to the player the way vanilla does, after the player
     *  clicked inside the game. Vanilla itself decides whether the window is
     *  active enough to hold the cursor; false when the game did not take the
     *  mouse - its grab was not found, or it refused the window - in which
     *  case the cursor stays free and the player's next click takes it. */
    static boolean grabLikeVanilla(Object mc) {
        try {
            // The 1.7-1.12 clients decide it in the method that takes the
            // in-game focus: it refuses an inactive window, and otherwise
            // takes the focus and grabs. Their helper's own grab has no such
            // check, so it is not asked where the focus is known: what the
            // game holds afterwards is what the focus says.
            initFocusField(mc);
            if (ingameFocusField != null) {
                invokeNamed(mc, new String[]{INGAME_FOCUS_METHOD});
                return isVanillaGrabbed(mc);
            }
            Object mouseHandler = ReflectionCache.getMouseHandler(mc);
            return mouseHandler != null && invokeNamed(mouseHandler, GRAB_METHOD_NAMES);
        } catch (Throwable t) {
            recordError(t);
            return false;
        }
    }

    static String backendName() {
        return backend().name().toLowerCase(java.util.Locale.ROOT) + backendNote;
    }

    static String lastCursorMode() { return lastCursorMode; }
    static int grabsReleased() { return grabsReleased; }
    static int cursorRestores() { return cursorRestores; }
    static String lastGuardError() { return lastGuardError; }
    static int guardErrors() { return guardErrors; }

    static void recordError(Throwable t) {
        guardErrors++;
        lastGuardError = t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    /** True where the guard knows the flag vanilla's mouse handler keeps. */
    static boolean knowsVanillaFlag(Object mc) {
        try {
            Object mouseHandler = ReflectionCache.getMouseHandler(mc);
            if (mouseHandler == null) return false;
            initMouseFields(mouseHandler);
            return mouseGrabbedField != null;
        } catch (Throwable t) {
            recordError(t);
            return false;
        }
    }

    // ---- vanilla's mouse handler state ----

    private static boolean isVanillaGrabbed(Object mc) {
        try {
            Object mouseHandler = ReflectionCache.getMouseHandler(mc);
            if (mouseHandler != null) {
                initMouseFields(mouseHandler);
                if (mouseGrabbedField != null && mouseGrabbedField.getBoolean(mouseHandler)) return true;
            }
            initFocusField(mc);
            return ingameFocusField != null && ingameFocusField.getBoolean(mc);
        } catch (Throwable t) {
            recordError(t);
            return false;
        }
    }

    /** The in-game focus of the 1.7-1.12 clients, looked for once. */
    private static void initFocusField(Object mc) throws Exception {
        if (focusFieldInit) return;
        focusFieldInit = true;
        // Only the clients of the LWJGL 2 era run the versions in which that
        // id is the in-game focus. They are known by the LWJGL2 mouse on the
        // classpath, on LWJGL 2 itself or kept on LWJGL 3 (resolveBackend).
        backend();
        if (lwjgl2IsGrabbed == null) return;
        for (Field f : ReflectionCache.getAllFields(mc.getClass())) {
            if (f.getType() == boolean.class && f.getName().equals(INGAME_FOCUS_FIELD)) {
                f.setAccessible(true);
                ingameFocusField = f;
                ReflectionHelper.dbg("cursor: found inGameHasFocus=" + f.getName());
            }
        }
    }

    private static void clearGrab(Object mc, Object mouseHandler) {
        try {
            if (mouseHandler != null) {
                initMouseFields(mouseHandler);
                if (mouseGrabbedField != null) mouseGrabbedField.setBoolean(mouseHandler, false);
            }
        } catch (Throwable t) {
            recordError(t);
        }
        try {
            initFocusField(mc);
            if (ingameFocusField != null) ingameFocusField.setBoolean(mc, false);
        } catch (Throwable t) {
            recordError(t);
        }
        quietDeltas(mc);
    }

    /** The camera must not follow the user's physical mouse while the agent
     *  looks around, whatever the grabbed flag says. */
    private static void quietDeltas(Object mc) {
        try {
            Object mouseHandler = ReflectionCache.getMouseHandler(mc);
            if (mouseHandler == null) return;
            initMouseFields(mouseHandler);
            if (accumulatedDXField != null) accumulatedDXField.setDouble(mouseHandler, 0.0);
            if (accumulatedDYField != null) accumulatedDYField.setDouble(mouseHandler, 0.0);
        } catch (Throwable t) {
            recordError(t);
        }
    }

    private static void initMouseFields(Object mouseHandler) throws Exception {
        if (mouseFieldsInit) return;
        mouseFieldsInit = true;
        List<Field> booleanFields = new ArrayList<>();
        for (Field f : ReflectionCache.getAllFields(mouseHandler.getClass())) {
            String fn = f.getName().toLowerCase(java.util.Locale.ROOT);
            if (f.getType() == boolean.class && (fn.contains("grabbed") || fn.contains("cursorlocked") || isNamed(fn, GRABBED_FIELD_NAMES))) {
                f.setAccessible(true);
                mouseGrabbedField = f;
                ReflectionHelper.dbg("cursor: found mouseGrabbed=" + f.getName());
            }
            if (f.getType() == double.class && (fn.contains("accumulateddx") || fn.contains("cursordeltax") || isNamed(fn, DELTA_X_FIELD_NAMES))) {
                f.setAccessible(true);
                accumulatedDXField = f;
                ReflectionHelper.dbg("cursor: found accDX=" + f.getName());
            }
            if (f.getType() == double.class && (fn.contains("accumulateddy") || fn.contains("cursordeltay") || isNamed(fn, DELTA_Y_FIELD_NAMES))) {
                f.setAccessible(true);
                accumulatedDYField = f;
                ReflectionHelper.dbg("cursor: found accDY=" + f.getName());
            }
            if (f.getType() == boolean.class && fn.contains("cursor")) {
                booleanFields.add(f);
            }
        }
        // A runtime with none of the known names: a handler with a single
        // boolean field can only mean the flag.
        if (mouseGrabbedField == null) {
            if (booleanFields.isEmpty()) {
                for (Field f : ReflectionCache.getAllFields(mouseHandler.getClass())) {
                    if (f.getType() == boolean.class) booleanFields.add(f);
                }
            }
            if (booleanFields.size() == 1) {
                mouseGrabbedField = booleanFields.get(0);
                mouseGrabbedField.setAccessible(true);
                ReflectionHelper.dbg("cursor: using sole boolean field as mouseGrabbed: " + mouseGrabbedField.getName());
            }
        }
        if (mouseGrabbedField == null) {
            ReflectionHelper.dbg("cursor: no mouseGrabbed field on this mouse handler (the 1.7-1.12 helpers keep none: the guard goes by the in-game focus there), its camera deltas are cleared only where they are known by name");
        }
    }

    /** Whether a lowercased field name is one of the names given. */
    private static boolean isNamed(String lowercased, String[] names) {
        for (String name : names) {
            if (lowercased.equals(name)) return true;
        }
        return false;
    }

    /** The three mouse fields initMouseFields resolves, after a fresh lookup
     *  on the handler given: [grabbed, deltaX, deltaY], null entries where
     *  the lookup found none. Called by the offline check through
     *  reflection, so that the names it accepts stay covered without the
     *  check living in this package. */
    static Field[] resolveMouseFieldsForTest(Object mouseHandler) throws Exception {
        mouseFieldsInit = false;
        mouseGrabbedField = null;
        accumulatedDXField = null;
        accumulatedDYField = null;
        initMouseFields(mouseHandler);
        return new Field[]{mouseGrabbedField, accumulatedDXField, accumulatedDYField};
    }

    private static boolean invokeNamed(Object target, String[] names) {
        for (Method m : target.getClass().getMethods()) {
            String n = m.getName();
            if (m.getParameterCount() != 0 || m.getReturnType() != void.class) continue;
            for (String name : names) {
                if (n.equals(name)) {
                    try {
                        m.setAccessible(true);
                        m.invoke(target);
                        return true;
                    } catch (Throwable t) {
                        recordError(t);
                    }
                }
            }
        }
        return false;
    }

    private static void setConfinedQuietly(long handle, boolean confined) {
        try {
            setConfined(handle, confined);
        } catch (Throwable t) {
            recordError(t);
        }
    }

    // ---- the user's desktop cursor position ----

    /** The user's cursor on the desktop, outside what the game window knows:
     *  read on every guard pass while the cursor is free, written back after
     *  a grab is undone. */
    interface DesktopCursor {
        /** True where the position can be both read and written. */
        boolean available();
        /** The current position {x, y}, or null when it cannot be read. */
        int[] position() throws Exception;
        void move(int x, int y) throws Exception;
    }

    /** The user's cursor through LWJGL's own Win32 bindings, which every
     *  LWJGL 3 client carries: from 3.1.6 to 3.4.3 the entry points below are
     *  there with the same shape (javap of every LWJGL 3 build in a launcher
     *  store). Not through AWT: the main class of 26.x sets
     *  java.awt.headless=true the moment it loads (javap of it on 26.2 and
     *  26.4), so MouseInfo and Robot throw on exactly the versions people run
     *  now. The process is per-monitor DPI aware by then (GLFW and SDL make
     *  it so; Win32 answered "per monitor v2" for the window of a 26.4
     *  game), so GetCursorPos and SetCursorPos agree on pixels. */
    private static final class Win32DesktopCursor implements DesktopCursor {
        private Method getCursorPos, setCursorPos;
        /** One POINT, two ints: x then y. */
        private java.nio.ByteBuffer point;
        private long pointAddress;

        public boolean available() {
            if (!System.getProperty("os.name", "").startsWith("Windows")) return false;
            synchronized (this) {
                if (point != null) return true;
                try {
                    Class<?> user32 = Class.forName("org.lwjgl.system.windows.User32");
                    Class<?> memoryUtil = Class.forName("org.lwjgl.system.MemoryUtil");
                    // The raw entry point takes the address of a POINT, which
                    // spares the struct classes that changed between LWJGL
                    // 3.3 and 3.4.
                    getCursorPos = user32.getMethod("nGetCursorPos", long.class);
                    setCursorPos = user32.getMethod("SetCursorPos", int.class, int.class);
                    point = (java.nio.ByteBuffer) memoryUtil.getMethod("memAlloc", int.class).invoke(null, 8);
                    point.order(java.nio.ByteOrder.nativeOrder());
                    pointAddress = (Long) memoryUtil.getMethod("memAddress", java.nio.ByteBuffer.class).invoke(null, point);
                    return true;
                } catch (Throwable t) {
                    point = null;
                    ReflectionHelper.dbg("cursor: no Win32 cursor through LWJGL: " + t);
                    return false;
                }
            }
        }

        public synchronized int[] position() throws Exception {
            Object ok = getCursorPos.invoke(null, pointAddress);
            // The raw entry answers a boolean, as a boolean or as JNI's int.
            if (Boolean.FALSE.equals(ok) || (ok instanceof Number && ((Number) ok).intValue() == 0)) return null;
            return new int[]{point.getInt(0), point.getInt(4)};
        }

        public synchronized void move(int x, int y) throws Exception {
            // The raw entry answers false, as a boolean or as JNI's int, and
            // moves nothing where the system refuses the move: the read-back
            // of the move says so (moveDesktopCursor).
            setCursorPos.invoke(null, x, y);
        }
    }

    /** The cursor through AWT, for the clients that carry no LWJGL 3: the
     *  LWJGL 2 ones run on Java 8, where the JVM is not headless. Nothing
     *  tells that JVM about display scaling, and on a display whose monitors
     *  are scaled differently this route reads one place and writes another:
     *  in a game on 1.12.2 a cursor read at (922, 628) was written to
     *  (544, 416). Its readings agree with each other, so they tell whether
     *  the cursor moved; where the LWJGL2 mouse is the window system, that
     *  mouse does the moves (moveByLwjgl2Mouse); and every move of this
     *  route is read back, one that lands elsewhere being the last it makes
     *  in that game (moveDesktopCursor). */
    private static final class AwtDesktopCursor implements DesktopCursor {
        private java.awt.Robot robot;

        public synchronized boolean available() {
            if (robot != null) return true;
            if (!System.getProperty("os.name", "").startsWith("Windows")) return false;
            try {
                if (java.awt.GraphicsEnvironment.isHeadless()) return false;
                robot = new java.awt.Robot();
                return true;
            } catch (Throwable t) {
                ReflectionHelper.dbg("cursor: no desktop cursor through AWT: " + t);
                return false;
            }
        }

        public synchronized int[] position() {
            java.awt.PointerInfo info = java.awt.MouseInfo.getPointerInfo();
            if (info == null) return null;
            java.awt.Point at = info.getLocation();
            return new int[]{at.x, at.y};
        }

        public synchronized void move(int x, int y) {
            robot.mouseMove(x, y);
        }
    }

    /** The first of the routes that works on this runtime, taken once:
     *  LWJGL 3's Win32 binding, else AWT. Without one there is no put-back,
     *  and a grab is still undone. */
    private static final class DesktopCursors implements DesktopCursor {
        private final DesktopCursor[] routes;
        private DesktopCursor route;
        private boolean resolved;

        /** Looks for a route again, for where none was found: what there
         *  was none of at first can be there later. */
        public synchronized void retry() {
            resolved = false;
        }

        DesktopCursors(DesktopCursor... routes) {
            this.routes = routes;
        }

        public synchronized boolean available() {
            if (!resolved) {
                resolved = true;
                for (DesktopCursor candidate : routes) {
                    if (candidate.available()) {
                        route = candidate;
                        break;
                    }
                }
            }
            return route != null;
        }

        public int[] position() throws Exception {
            return route.position();
        }

        public void move(int x, int y) throws Exception {
            route.move(x, y);
        }
    }

    /** Tests swap the desktop cursor for one that is not the real desktop,
     *  and keep the sampler thread from running next to their own readings. */
    static void useDesktopCursor(DesktopCursor cursor) {
        synchronized (samples) {
            desktopCursor = cursor;
            cursorFailures = 0;
            desktopCursorBroken = false;
        }
    }

    /** How many readings of the desktop cursor were taken. */
    static int readings() {
        return sampleCount;
    }

    /** True where the guard gave up its route to the desktop cursor. */
    static boolean desktopCursorGivenUp() {
        return desktopCursorBroken;
    }

    static volatile boolean samplerEnabled = true;

    private static void startSampler() {
        if (!samplerEnabled || desktopCursorBroken) return;
        synchronized (CursorGuard.class) {
            if (samplerWanted && sampler != null && sampler.isAlive()) return;
            samplerWanted = true;
            Thread thread = new Thread(CursorGuard::readDesktopCursorUntilStopped, "mcp-cursor-sampler");
            thread.setDaemon(true);
            sampler = thread;
            thread.start();
        }
    }

    private static void stopSampler() {
        samplerWanted = false;
    }

    private static void readDesktopCursorUntilStopped() {
        Thread self = Thread.currentThread();
        // A sampler that control mode left and took again within one of its
        // sleeps finds itself replaced, and ends with that sleep instead of
        // going on reading next to its successor.
        while (samplerWanted && sampler == self && !desktopCursorBroken) {
            sampleDesktopCursor();
            try { Thread.sleep(SAMPLE_PERIOD_MS); } catch (InterruptedException e) { return; }
        }
    }

    /** One reading of the desktop cursor into the history. The render thread
     *  reads here too, right before it lifts a grab and right after: the
     *  readings of both threads go in one at a time, or two of them could
     *  write the same slot and lose one of the two. */
    static void sampleDesktopCursor() {
        synchronized (samples) {
            DesktopCursor cursor = desktopCursor;
            if (desktopCursorBroken || cursor == null || !cursor.available()) return;
            try {
                int[] at = cursor.position();
                if (at == null) return;
                int slot = (sampleCount % SAMPLES) * 2;
                samples.set(slot, pack(at[0], at[1]));
                samples.set(slot + 1, clock.getAsLong());
                // Published last: a reader that sees the count finds the slots filled.
                sampleCount++;
                cursorFailures = 0;
            } catch (Throwable t) {
                desktopCursorFailed(t, "cursor: desktop cursor position unavailable, undone grabs will leave the cursor at the window centre: ");
            }
        }
    }

    /** Where the user's cursor was before the grab: the newest reading since
     *  the previous pass began that is not where the cursor is now.
     *  A grab warps the cursor to the window centre and keeps it there, so
     *  those readings end at the warp wherever the user had got to, even
     *  across a stall of the render thread. When every reading since then is
     *  where the cursor already is, nothing says where the user had it - they
     *  had parked it on the spot, or the grab warped it before the first of
     *  them - and nothing is put back: the cursor stays where the lift left
     *  it. Read under the lock of the readings, so that a count and its
     *  slots belong together. */
    private static int[] preGrabPosition() {
        synchronized (samples) {
            int[] nowAt = desktopPosition();
            if (nowAt == null) return null;
            long pinned = pack(nowAt[0], nowAt[1]);
            long since = lastPassTime;
            int newest = sampleCount;
            for (int n = newest - 1; n >= Math.max(0, newest - SAMPLES); n--) {
                int slot = (n % SAMPLES) * 2;
                if (samples.get(slot + 1) < since) break;
                long at = samples.get(slot);
                if (at != pinned) return new int[]{(int) (at >> 32), (int) at};
            }
            return null;
        }
    }

    /** Where the desktop cursor is right now, or null without a route to it.
     *  For a caller on the render thread; a put-back reads where the cursor
     *  is right before it moves it, and reads back where it landed. */
    static int[] desktopPosition() {
        synchronized (samples) {
            DesktopCursor cursor = desktopCursor;
            if (desktopCursorBroken || cursor == null || !cursor.available()) return null;
            try {
                int[] at = cursor.position();
                if (at != null) cursorFailures = 0;
                return at;
            } catch (Throwable t) {
                desktopCursorFailed(t, "cursor: cannot read the desktop cursor: ");
                return null;
            }
        }
    }

    private static long pack(int x, int y) {
        return ((long) x << 32) | (y & 0xffffffffL);
    }

    /** Puts the cursor at a place on the desktop and reads back where it
     *  landed. Every caller holds the lock of the readings. */
    private static void moveDesktopCursor(int x, int y) {
        synchronized (samples) {
            if (putBackNotExact) return;
            try {
                int[] from = desktopCursor.position();
                boolean moved = false;
                if (from != null) {
                    try {
                        moved = moveByLwjgl2Mouse(x, y, from);
                    } catch (Throwable t) {
                        // The route to the desktop cursor puts it back all the same.
                        Throwable why = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
                        recordError(why);
                        ReflectionHelper.dbg("cursor: the LWJGL2 mouse did not move the cursor: " + why);
                    }
                }
                if (!moved) desktopCursor.move(x, y);
                // Read back. A route can read one place and write another: on
                // a display whose monitors are scaled differently, AWT's did
                // in a game on 1.12.2 (a cursor read at (922, 628) was written
                // to (544, 416)). The user's cursor moving at that instant is
                // a few pixels; that is hundreds.
                int[] landed = desktopCursor.position();
                if (landed != null && (Math.abs(landed[0] - x) > PUT_BACK_TOLERANCE || Math.abs(landed[1] - y) > PUT_BACK_TOLERANCE)) {
                    String asked = "cursor: the cursor was asked for " + x + ", " + y + " and is read at " + landed[0] + ", " + landed[1];
                    if (from != null && landed[0] == from[0] && landed[1] == from[1]) {
                        // It did not move: the system refused. LWJGL2's route
                        // says nothing of that. The next put-back asks again.
                        recordError(new IllegalStateException(asked + ": it was not moved"));
                    } else {
                        putBackNotExact = true;
                        recordError(new IllegalStateException(asked + ": the route to the cursor is not exact here, it does not move the cursor again in this game"));
                    }
                    ReflectionHelper.dbg(lastGuardError);
                    return;
                }
                cursorFailures = 0;
                cursorRestores++;
            } catch (Throwable t) {
                desktopCursorFailed(t, "cursor: cannot put the desktop cursor back: ");
            }
        }
    }

    /** Moves the cursor through the LWJGL2 mouse, where that is the window
     *  system: the clients up to 1.12.2. That mouse moves the cursor in
     *  coordinates of its own window, counted from its lower left corner
     *  (Mouse.setCursorPosition of 2.9.0 and of 2.9.4: javap;
     *  WindowsDisplay.setCursorPosition, which sets the cursor to the left
     *  edge of the window plus x, and to the bottom of it minus 1 minus y),
     *  and believes the cursor wherever it last put it or last saw it over
     *  its window (Mouse.getX, Mouse.getY). A lift through it leaves the
     *  cursor just where it believes it, and the route to the desktop cursor
     *  reads that same place (at): so the place asked for is a step from
     *  there, the same step in the coordinates of the window. The route is
     *  not written through instead where it is AWT: on a display whose
     *  monitors are scaled differently it read one place and wrote another
     *  in a game on 1.12.2 (AwtDesktopCursor). False where that mouse cannot
     *  do it: it is not this game's window system, or its API has not the
     *  methods. (Asked for while it is grabbed, that mouse moves nothing,
     *  which the read-back of the move then says.) */
    private static boolean moveByLwjgl2Mouse(int x, int y, int[] at) throws Exception {
        if (backend() != Backend.LWJGL2 || lwjgl2CursorPosition == null) return false;
        int inWindowX = (Integer) lwjgl2CursorPosition[0].invoke(null);
        int inWindowY = (Integer) lwjgl2CursorPosition[1].invoke(null);
        // A step down on the desktop is a step down in the window's coordinates, which count from below.
        lwjgl2CursorPosition[2].invoke(null, inWindowX + (x - at[0]), inWindowY - (y - at[1]));
        return true;
    }

    /** True where a put-back did not land where it was asked to go, since
     *  when the cursor is not put back again in this game. */
    static boolean putBackNotExact() {
        return putBackNotExact;
    }

    /** A failure of the route to the desktop cursor: counted, and the route
     *  given up once they come in a row. Every caller holds the lock of the
     *  readings, under which the failure count is kept. */
    private static void desktopCursorFailed(Throwable t, String what) {
        if (!desktopCursorBroken && ++cursorFailures >= MAX_CURSOR_FAILURES) desktopCursorBroken = true;
        recordError(t);
        ReflectionHelper.dbg(what + t);
    }

    /** The route to the desktop cursor gets a new chance, with the failures
     *  it had so far forgotten. Called on the render thread. */
    private static void forgetDesktopCursorFailures() {
        synchronized (samples) {
            cursorFailures = 0;
            desktopCursorBroken = false;
            DesktopCursor cursor = desktopCursor;
            if (cursor instanceof DesktopCursors) ((DesktopCursors) cursor).retry();
        }
    }
}
