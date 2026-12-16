package xyz.langyo.minecraft.mcp.common;

/**
 * The cursor guard against a fake game, without starting one.
 *
 * The common module is compiled together with one set of fakes (glfw,
 * sdl or lwjgl2: the window systems the supported clients run on; cleanroom:
 * the 1.12.2 fakes next to GLFW, a client of the LWJGL 2 era moved to LWJGL 3
 * that kept the LWJGL2 API) and this test drives ControlModeHelper and
 * CursorGuard through the states a real game goes through.
 * scripts/test_cursor_guard.py runs it once per set, and once more per set in
 * background input mode.
 *
 * The GLFW fake runs three times: under the Mojang names it is written
 * with, and under the SRG ids the Forge builds of 1.13.2-1.16.4 and of
 * 1.16.5-1.20.4 keep at runtime (scripts/test_cursor_guard.py renames it).
 *
 * The agent's own input is covered on the GLFW and the SDL fakes as they
 * are written: InputInjectionHelper is driven into their mouse handlers'
 * callbacks, which mirror the bytecode of 26.2 and of 26.4.
 *
 * Usage: java CursorGuardTest <glfw|sdl|lwjgl2|cleanroom> [srg-classic|srg-compact] [-Dmcp.background_input=true]
 */
public final class CursorGuardTest {

    private static int checks;
    /** The guard's clock: the test says how much time passes. */
    private static long now = 1_000_000L;
    /** Grabs vanilla made that confined the cursor. */
    private static int vanillaGrabs;
    /** Ways out of control mode the test made, and how often the era module's
     *  hook ran: once per way out, and never with the cursor confined. */
    private static int exits, hookRuns;
    private static boolean hookSawConfined;
    /** How often the pause menu that control mode swallowed was brought back. */
    private static int pauseRestores;
    /** The errors the test made the guard hit, one by one: no other may come. */
    private static int guardErrorsProvoked;
    /** The desktop cursor the test lends the guard in the last scenarios. */
    private static FakeDesktopCursor route;
    /** A run on a client of the LWJGL 2 era: the LWJGL2 fake, or the 1.12.2
     *  fake next to a GLFW that answers nothing (Cleanroom's shape). */
    private static boolean oldEra;
    /** A run on that second shape: the LWJGL2 API next to GLFW, no window. */
    private static boolean cleanroom;

    private CursorGuardTest() {}

    public static void main(String[] args) throws Exception {
        // Without LWJGL 3 the guard reaches the desktop cursor through AWT,
        // and the runs on the fakes of the LWJGL 2 era start before they lend
        // the guard a route of its own: run headless, as
        // scripts/test_cursor_guard.py does, or not at all - never on
        // somebody's real cursor.
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            System.err.println("CursorGuardTest: run it with -Djava.awt.headless=true, it must not touch a real cursor");
            System.exit(2);
        }
        String fake = args[0];
        String names = args.length > 1 ? args[1] : null;
        String run = names == null ? fake : names;
        // The cleanroom fake is the 1.12.2 one next to GLFW: a window system
        // GLFW says it is, with the game of the LWJGL 2 era on it.
        oldEra = fake.equals("lwjgl2") || fake.equals("cleanroom");
        cleanroom = fake.equals("cleanroom");
        String backend = fake.equals("cleanroom") ? "GLFW" : fake;
        // The guard reads the desktop cursor through LWJGL's Win32 bindings
        // wherever Windows is the system, so the test is Windows for it.
        System.setProperty("os.name", "Windows 11 (the test's)");
        CursorGuard.clock = () -> now;
        // The test writes the readings of the desktop cursor itself, where
        // the sampler thread would take them.
        CursorGuard.samplerEnabled = false;
        check(CursorGuard.backend().name().equalsIgnoreCase(backend),
            "the window system is " + backend + ", got " + CursorGuard.backend());
        if (fake.equals("cleanroom")) glfwIsNeverCalled();
        FakeGame game = (FakeGame) Class.forName("net.minecraft.client.Minecraft").getConstructor().newInstance();
        ReflectionHelper.setMinecraftInstance(game);
        ControlModeHelper.setVanillaMouseRestore(() -> {
            hookRuns++;
            if (FakeDesktop.confined) hookSawConfined = true;
        });
        ControlModeHelper.setPauseMenuRestore(mc -> pauseRestores++);
        if (oldEra) noRouteToTheDesktopCursor(game);
        if (Boolean.getBoolean("mcp.background_input")) {
            backgroundInputMode(game);
            agentsCloseScreen(game);
        } else {
            controlMode(game);
            // The GLFW and the SDL fakes as they are written. The SRG-named
            // runs rename what the guard looks up by an SRG id; the callbacks
            // the input helpers take would keep the names of the fake there,
            // which no SRG build has. The LWJGL2 helper has none of them.
            if (names == null && !oldEra) agentsInput(game);
            theSamplerThread(game);
            readingsOfSeveralThreads();
            if (!oldEra) aRefusedMove(game);
            desktopCursorFailures(game);
            anErrorStaysVisible(game);
            agentsCloseScreen(game);
            check(CursorGuard.guardErrors() == guardErrorsProvoked,
                "the guard hit no error but the ones the test made it hit: " + CursorGuard.guardErrors());
            // Last: the second of them leaves the cursor not put back again.
            if (fake.equals("lwjgl2")) theMousePutsItBack(game);
            else aRouteThatLandsElsewhere(game);
        }
        if (fake.equals("cleanroom")) glfwIsNeverCalled();
        check(CursorGuard.guardErrors() == 0 || !Boolean.getBoolean("mcp.background_input"),
            "the guard hit no error in background input mode: " + CursorGuard.lastGuardError());
        check(FakeDesktop.confinements == vanillaGrabs,
            "the guard confines the cursor only by vanilla's own grab when it hands the mouse over: "
            + FakeDesktop.confinements + " confinements for " + vanillaGrabs + " vanilla grabs");
        check(hookRuns == exits && !hookSawConfined,
            "every way out of control mode puts vanilla's mouse helper back before anything is handed over: "
            + hookRuns + " hooks for " + exits + " exits, confined " + hookSawConfined);
        System.out.println("CursorGuardTest " + run + (Boolean.getBoolean("mcp.background_input") ? " background" : "")
            + ": " + checks + " checks passed");
    }

    /** The LWJGL 2 clients carry no LWJGL 3, and the test JVM is headless, so
     *  there is no route to the desktop cursor for them here. A grab is
     *  still undone; nothing can be put back, and nothing goes wrong. The
     *  test then lends the guard a route, the fake desktop's cursor. */
    private static void noRouteToTheDesktopCursor(FakeGame game) {
        FakeMouse mouse = game.mouse();
        // The mod's scan for a window object finds no window in this client,
        // but a number all the same, which is no window's. The guard goes by
        // the LWJGL2 mouse whatever it is handed as a handle, and sends no
        // cursor move to a window system with it.
        long handle = WindowHelper.getWindowHandle(game);
        check(handle != 0 && !WindowHelper.isHandleTrusted(),
            "the scan for a window hands the guard a number that is no window's, as on the real client: " + handle);
        check(!CursorGuard.warpInWindow(handle, 120, 80), "and a cursor move inside the window is sent to no window system with that number");
        game.enterWorld();
        vanillaGrabs++;
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "a grab is undone with no route to the desktop cursor");
        check(FakeDesktop.cursorIsAt(FakeDesktop.HOME_X, FakeDesktop.HOME_Y),
            "and LWJGL2 itself puts the cursor back where it last saw it inside the window");
        check(CursorGuard.cursorRestores() == 0, "nothing could be put back by the guard");
        exit(game);
        game.leaveWorld();
        CursorGuard.useDesktopCursor(new FakeDesktopCursor());
        // The user moves their cursor on the title screen.
        FakeDesktop.moveCursor(FakeDesktop.HOME_X, FakeDesktop.HOME_Y);
    }

    private static void controlMode(FakeGame game) {
        FakeMouse mouse = game.mouse();
        check(mouse.keepsFlag() == CursorGuard.knowsVanillaFlag(game),
            "the guard knows vanilla's flag exactly where vanilla keeps one: it knows " + CursorGuard.knowsVanillaFlag(game));
        int grabsBefore = vanillaGrabs;
        int undoneBefore = ControlModeHelper.getGrabsReleased();

        // ---- nobody controls the game: the status still tells the truth ----
        game.leaveWorld();
        tick(game);
        check(ControlModeHelper.getLastCursorMode().equals("normal"), "the status reads the cursor mode with nobody controlling the game");
        FakeDesktop.forceConfined(true);
        tick(game);
        check(ControlModeHelper.getLastCursorMode().equals("disabled"), "and reads a confinement it did not cause");
        check(FakeDesktop.confined, "without lifting it: nobody is controlling the game");
        FakeDesktop.forceConfined(false);

        // ---- the title screen: the exit that used to trap the cursor ----
        String entered = ControlModeHelper.enterMcpControlMode(game);
        check(!FakeDesktop.confined, "control mode on the title screen leaves the cursor free");
        check(entered.contains("\"cursor\":\"normal\""), "entering answers the cursor mode: " + entered);
        tick(game);
        check(ControlModeHelper.getLastCursorMode().equals("normal"), "the status reads the cursor as normal");
        String exited = exit(game);
        check(!FakeDesktop.confined, "an exit over the API on the title screen leaves the cursor free");
        check(!mouse.grabbed(), "and vanilla agrees that the mouse is not grabbed");
        check(vanillaGrabs == grabsBefore, "nothing confined the cursor at all on the title screen");
        check(exited.contains("\"cursor\":\"normal\""), "the exit answers the cursor mode: " + exited);

        // ---- the cursor is the user's while an agent holds the game ----
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        game.enterWorld();
        vanillaGrabs++;
        // The sampler reads while the cursor is held too.
        CursorGuard.sampleDesktopCursor();
        check(FakeDesktop.confined, "joining a world grabs");
        check(FakeDesktop.cursorIsAt(FakeDesktop.centreX(), FakeDesktop.centreY()) == mouse.warpsOnGrab(),
            "the grab holds the cursor at the window centre where the window system warps it there");
        tick(game);
        check(!FakeDesktop.confined, "the guard frees the cursor on its next tick");
        check(!mouse.grabbed(), "and vanilla agrees");
        check(FakeDesktop.cursorIsAt(FakeDesktop.HOME_X, FakeDesktop.HOME_Y), "the cursor is back where the user had it");
        check(ControlModeHelper.getGrabsReleased() == undoneBefore + 1, "one grab undone");
        check(mouse.releases() == (mouse.keepsFlag() ? 1 : 0),
            "vanilla's own release runs while it still believes in the grab: " + mouse.releases());
        check(ControlModeHelper.getLastCursorMode().equals("normal"), "the status reads the cursor as normal in a world");

        // The user works in another window and their cursor is far away.
        FakeDesktop.moveCursor(2400, 1300);
        tick(game);
        grab(mouse);
        tick(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "a click of the user's on the game is undone too");
        check(FakeDesktop.cursorIsAt(2400, 1300), "and the cursor returns to where the user was");
        check(ControlModeHelper.getGrabsReleased() == undoneBefore + 2, "two grabs undone");

        // Undoing a grab arms vanilla's post-grab attack delay again, as the
        // grab itself did: a left button still held does not hit the world.
        if (mouse.keepsFlag()) {
            setAttackDelay(game, 0);
            grab(mouse);
            setAttackDelay(game, 0);
            tick(game);
            check(attackDelay(game) == 10000, "the guard arms vanilla's post-grab attack delay when it undoes a grab");
        }

        // The user's physical mouse must not turn the agent's camera.
        mouse.userMovesMouse(12, -4);
        tick(game);
        check(mouse.accumulatedX() == 0.0 && mouse.accumulatedY() == 0.0, "the camera input of the user's mouse is dropped, left and right and up and down: "
            + mouse.accumulatedX() + ", " + mouse.accumulatedY());
        mouse.userMovesMouse(30, 2);
        tick(game);
        check(mouse.accumulatedX() == 0.0 && mouse.accumulatedY() == 0.0, "and stays dropped tick after tick");
        check(!FakeDesktop.confined && !mouse.grabbed(), "the cursor is still free and vanilla still agrees");

        // Menus the agent opens and closes.
        game.openScreen();
        tick(game);
        check(!FakeDesktop.confined, "a menu open in control mode keeps the cursor free");
        FakeDesktop.moveCursor(1500, 900);
        tick(game);
        game.closeScreen();
        vanillaGrabs++;
        check(FakeDesktop.confined, "closing the menu grabs");
        tick(game);
        check(!FakeDesktop.confined && FakeDesktop.cursorIsAt(1500, 900), "the guard frees the cursor where the user had it");

        // A confinement nobody owns: the flag says free, the window system
        // says confined.
        int before = ControlModeHelper.getGrabsReleased();
        int releases = mouse.releases();
        FakeDesktop.forceConfined(true);
        tick(game);
        check(!FakeDesktop.confined, "a confinement with no grab behind it is lifted");
        check(ControlModeHelper.getGrabsReleased() == before + 1, "and counted");
        check(mouse.releases() == releases, "vanilla is not asked to release what it never grabbed");

        // The window system dropped the confinement, vanilla still believes
        // in the grab. Vanilla's own grab is what makes it believe: a screen
        // closing on the world.
        game.openScreen();
        game.closeScreen();
        vanillaGrabs++;
        check(FakeDesktop.confined, "a screen closing on the world grabs");
        FakeDesktop.forceConfined(false);
        tick(game);
        check(!mouse.grabbed(), "a grab vanilla believes in but no longer confines is cleared from vanilla too");
        check(mouse.releases() == releases, "cleared by hand: the window system was already free");
        if (oldEra) {
            // On the LWJGL2 mouse nothing the guard lifts moves the cursor
            // where that mouse was not grabbed. So nothing is put back:
            // a reading that differs from where the cursor is, is no proof
            // of a warp there.
            check(FakeDesktop.cursorIsAt(FakeDesktop.centreX(), FakeDesktop.centreY()),
                "and the cursor stays where the grab left it: nothing the guard lifted moved it");
            // The user moves their cursor back to where they work.
            FakeDesktop.moveCursor(1500, 900);
            tick(game);
        } else {
            check(FakeDesktop.cursorIsAt(1500, 900), "and the cursor is back where the user had it: vanilla's grab warped it, whatever the window system says by now");
        }

        // The render thread stands still while a world loads: no pass runs,
        // the sampler keeps reading. The grab at the end of it is still put
        // back to where the user's cursor was last seen away from the centre.
        now += 10_000;
        grab(mouse);
        tick(game);
        check(!FakeDesktop.confined, "the grab at the end of a stall is undone");
        check(FakeDesktop.cursorIsAt(1500, 900), "and the cursor is put back to where the user's was before the stall");

        // The user moved during the stall.
        now += 8_000;
        FakeDesktop.moveCursor(300, 700);
        CursorGuard.sampleDesktopCursor();
        now += 20;
        grab(mouse);
        tick(game);
        check(FakeDesktop.cursorIsAt(300, 700), "and to where they moved it during the stall, not to where it was before");

        // Control mode comes over a mouse vanilla grabbed before it: no
        // reading says where the user had it. The cursor does not move on
        // the way out: it stays where the lift left it. For GLFW and SDL
        // that is the centre, where the grab had put it. The release of the
        // LWJGL2 mouse carries the cursor to the point of that grab, which
        // here is where the user's was - and nothing older is dug up to
        // move it from there to the centre.
        exit(game);
        FakeDesktop.moveCursor(700, 400);
        tick(game);
        grab(mouse);
        int restoresAtTakeOver = CursorGuard.cursorRestores();
        ControlModeHelper.enterMcpControlMode(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "a mouse vanilla grabbed before control mode came is let go");
        check(FakeDesktop.cursorIsAt(oldEra ? 700 : FakeDesktop.centreX(), oldEra ? 400 : FakeDesktop.centreY()),
            "and the cursor stays where it was when control mode came: nowhere is put back where no reading says where the user had it");
        check(CursorGuard.cursorRestores() == restoresAtTakeOver, "by no move of the guard's");

        // The user's cursor is on the spot the grab warps it to, and has been
        // for a pass: there is nothing to put back, and nothing older is dug
        // up instead. (A tick goes by first, as one would.)
        now += 50;
        FakeDesktop.moveCursor(FakeDesktop.centreX(), FakeDesktop.centreY());
        tick(game);
        int restores = CursorGuard.cursorRestores();
        grab(mouse);
        tick(game);
        check(CursorGuard.cursorRestores() == restores, "a grab that finds the cursor already at the centre does not move it");

        // ---- leaving control mode ----
        FakeDesktop.moveCursor(700, 400);
        tick(game);
        before = ControlModeHelper.getGrabsReleased();
        exited = exit(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "an exit over the API in a world leaves the cursor free");
        check(FakeDesktop.cursorIsAt(700, 400), "and does not move it");
        check(exited.contains("\"cursor\":\"normal\""), "the exit answers the cursor mode: " + exited);
        check(ControlModeHelper.getGrabsReleased() == before, "nothing was grabbed, so nothing was undone");

        // With a menu open.
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        game.openScreen();
        exit(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "an exit over a menu leaves the cursor free for the menu");

        // The player's own click hands the mouse over the vanilla way, in
        // the one state vanilla holds it in.
        game.closeScreen();
        vanillaGrabs++;
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        exitByHandover(game);
        check(FakeDesktop.confined && mouse.grabbed(), "the player clicking back into a world gets the mouse grabbed as vanilla holds it");
        vanillaGrabs++;

        // Not with a menu open.
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        game.openScreen();
        exitByHandover(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "the player's click on a menu leaves the cursor free");

        // Not without a world: vanilla has nothing to mouse-look at there.
        game.standNowhere();
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        exitByHandover(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "the player's click with no world in the game leaves the cursor free");

        // Back into a world.
        game.enterWorld();
        vanillaGrabs++;
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);

        // Not behind an inactive window: vanilla refuses the grab there.
        game.openScreen();
        game.closeScreen();
        vanillaGrabs++;
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        game.setWindowActive(false);
        exitByHandover(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "a handover to an inactive window does not grab");
        game.setWindowActive(true);

        // A pause menu of the player's that control mode swallowed is brought
        // back by an exit over the API - and not over a game the player has
        // just clicked back into: they asked to play, not for that menu.
        int menus = pauseRestores;
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        ControlModeHelper.notePauseMenuSuppressed();
        exitByHandover(game);
        check(FakeDesktop.confined && mouse.grabbed(), "the player takes a world back with a pause menu pending: the mouse is handed over all the same");
        vanillaGrabs++;
        check(pauseRestores == menus, "and the menu they asked for before is not opened over the game they took back");
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        ControlModeHelper.notePauseMenuSuppressed();
        exit(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "an exit over the API in a world leaves the cursor free, pause menu pending or not");
        check(pauseRestores == menus + 1, "and brings the pause menu control mode swallowed back");

        // ---- manual play, no control mode ----
        game.leaveWorld();
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        game.enterWorld();
        vanillaGrabs++;
        tick(game);
        exit(game);
        grab(mouse);
        String released = ControlModeHelper.releaseMouse(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "release_mouse frees the cursor of a manual game");
        check(released.contains("\"mouse_released\":true"), "and answers so: " + released);
        before = ControlModeHelper.getGrabsReleased();
        ControlModeHelper.releaseMouse(game);
        check(ControlModeHelper.getGrabsReleased() == before, "a release with no grab behind it is not counted");

        // After control mode the status still reads, and still does not act.
        FakeDesktop.forceConfined(true);
        tick(game);
        check(ControlModeHelper.getLastCursorMode().equals("disabled"), "the status sees the cursor mode after control mode ended");
        check(FakeDesktop.confined, "and does not free it: nobody is controlling the game");
        FakeDesktop.forceConfined(false);
    }

    /** The agent's click, scroll and cursor move reach the game through the
     *  callbacks its mouse handler gets from the window system: each taken
     *  by its name, and with the button numbered the way that window system
     *  numbers it. AWT is no way there: this JVM is headless and has no
     *  robot. The LWJGL2 clients are left out: their helper has no such
     *  callbacks, the agent's input goes through the LWJGL2 mouse. */
    private static void agentsInput(FakeGame game) {
        FakeMouse mouse = game.mouse();
        ControlModeHelper.enterMcpControlMode(game);
        game.enterWorld();
        vanillaGrabs++;
        tick(game);
        long handle = WindowHelper.getWindowHandle(game);
        check(handle != 0, "the game window has a handle for the input helpers");
        check(CursorGuard.leftMouseButton() == mouse.leftButton(), "the guard names the left button as the window system of the game does: "
            + CursorGuard.leftMouseButton() + " against " + mouse.leftButton());
        mouse.takeInput();
        InputInjectionHelper.sendMouseButton(handle, 0, 1);
        InputInjectionHelper.sendMouseButton(handle, 0, 0);
        String told = mouse.takeInput();
        check("left down; left up; ".equals(told), "the agent's left click reaches the game as a press and a release of its left button: " + told);
        InputInjectionHelper.sendMouseButton(handle, 1, 1);
        InputInjectionHelper.sendMouseButton(handle, 1, 0);
        told = mouse.takeInput();
        check("right down; right up; ".equals(told), "and its right click of its right button: " + told);
        InputInjectionHelper.sendMouseButton(handle, 2, 1);
        InputInjectionHelper.sendMouseButton(handle, 2, 0);
        told = mouse.takeInput();
        check("middle down; middle up; ".equals(told), "and its middle click of its middle button: " + told);
        InputInjectionHelper.sendScroll(handle, 3.0);
        told = mouse.takeInput();
        check("scroll 3.0; ".equals(told), "the agent's scroll reaches the scroll callback and no other: " + told);
        // The callbacks are taken by their names, not as whichever method of
        // their shape the JVM hands out first: that order differs from one
        // run of a JVM to the next (seen on JDK 8, 17, 21 and 25), and the
        // handler of 26.2 has other methods of both shapes - a lambda for
        // files dropped on the window, and the lambdas of the cursor
        // position. So each rule is tried once more on an order of the
        // test's own, by name, where the others of the shape come first.
        java.lang.reflect.Method[] byName = mouse.getClass().getDeclaredMethods();
        java.util.Arrays.sort(byName, java.util.Comparator.comparing(java.lang.reflect.Method::getName));
        String press = ReflectionCache.pickMouseButtonMethod(byName).getName();
        check(press.equals("onButton"), "a press goes to onButton where other methods of its shape come first: " + press);
        String scroll = InputInjectionHelper.pickScrollCallback(byName).getName();
        check(scroll.equals("onScroll"), "and a scroll to onScroll where lambdas of its shape come first: " + scroll);
        double turnX = mouse.accumulatedX();
        double turnY = mouse.accumulatedY();
        InputInjectionHelper.setCursorPos(handle, 120.0, 80.0);
        check(FakeDesktop.cursorIsAt(FakeDesktop.WINDOW_X + 120, FakeDesktop.WINDOW_Y + 80), "the agent's cursor move lands inside the game window");
        double[] at = mouse.position();
        check(at != null && at[0] == 120.0 && at[1] == 80.0, "and the game believes the cursor there, where the click after it lands: " + java.util.Arrays.toString(at));
        check(mouse.accumulatedX() == turnX && mouse.accumulatedY() == turnY,
            "and the move writes no other double of the mouse handler: the camera input is still " + mouse.accumulatedX() + " and " + mouse.accumulatedY());
        // For another window: the callbacks of the game take their own
        // window's handle only, as vanilla's do.
        InputInjectionHelper.sendMouseButton(0, 0, 1);
        InputInjectionHelper.sendMouseButton(0x1234L, 0, 1);
        InputInjectionHelper.sendScroll(0x1234L, 3.0);
        told = mouse.takeInput();
        check(told.isEmpty(), "input meant for another window reaches nothing of the game: " + told);
        exit(game);
        tick(game);
    }

    /** close_screen answers outside control mode too, and there the guard
     *  makes no pass of its own. Vanilla takes the mouse when a screen closes
     *  on a world in a window that is in front - which is how the player goes
     *  back to playing a menu of their own. Closed by the agent's call, the
     *  grab is undone the moment the screen has closed and the cursor is back
     *  where the user had it; the player's click in the window takes the
     *  mouse from there. */
    private static void agentsCloseScreen(FakeGame game) {
        FakeMouse mouse = game.mouse();
        // Control mode was left over the API with a menu open, and the user
        // works next to the game: their cursor is outside the window.
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        game.openScreen();
        exit(game);
        FakeDesktop.moveCursor(2400, 1300);
        tick(game);
        int undone = ControlModeHelper.getGrabsReleased();
        int restores = CursorGuard.cursorRestores();
        int releases = mouse.releases();
        int mouseMoves = FakeDesktop.mouseMoves;
        String closed = ControlModeHelper.closeScreenAsAgent(game, () -> {
            game.closeScreen();
            vanillaGrabs++;
            check(FakeDesktop.confined && mouse.grabbed(), "a screen closing on the world with nobody holding the game grabs, as vanilla does");
            // The grab itself armed the attack delay, as vanilla's does.
            if (mouse.keepsFlag()) setAttackDelay(game, 0);
            return "{\"screen_closed\":true}";
        });
        check(closed.equals("{\"screen_closed\":true}"), "and the tool answers what the close answered: " + closed);
        check(!FakeDesktop.confined && !mouse.grabbed(), "the agent's close is undone the moment the screen has closed");
        check(FakeDesktop.cursorIsAt(2400, 1300), "and the cursor is back where the user had it");
        check(ControlModeHelper.getGrabsReleased() == undone + 1, "counted as a grab undone");
        check(CursorGuard.cursorRestores() == restores + 1, "and as a put-back: neither window system puts it back itself");
        // On the LWJGL2 fake the mouse moves the cursor twice: its release
        // of the grab, and the put-back. On Cleanroom's shape its release
        // only: there the put-back goes through the Win32 binding, for that
        // mouse is GLFW's underneath. On GLFW and SDL it moves nothing.
        check(FakeDesktop.mouseMoves == mouseMoves + (cleanroom ? 1 : oldEra ? 2 : 0),
            "through the LWJGL2 mouse where that mouse is the window system, and through no other there: " + (FakeDesktop.mouseMoves - mouseMoves) + " moves of it");
        check(mouse.releases() == releases + (mouse.keepsFlag() ? 1 : 0),
            "vanilla's own release runs while it still believes in the grab: " + mouse.releases());
        if (mouse.keepsFlag()) check(attackDelay(game) == 10000, "and vanilla's post-grab attack delay is armed again");
        check(ControlModeHelper.getLastCursorMode().equals("normal"), "the status reads the cursor as normal");
        tick(game);
        check(ControlModeHelper.getGrabsReleased() == undone + 1, "and the pass after finds nothing left to undo");
        // The player's click in the window takes the mouse, and it stays
        // taken - in a default game; in background input mode the guard undoes
        // every grab, with nobody holding the game or not.
        if (!Boolean.getBoolean("mcp.background_input")) {
            game.clickInWorld();
            vanillaGrabs++;
            tick(game);
            check(FakeDesktop.confined && mouse.grabbed(), "the player's click in the window takes the mouse again, with nobody holding the game");
            check(ControlModeHelper.getGrabsReleased() == undone + 1, "and the guard leaves it taken");
        }

        // The cursor is on the spot the grab warps it to: nothing to put back.
        game.openScreen();
        FakeDesktop.moveCursor(FakeDesktop.centreX(), FakeDesktop.centreY());
        restores = CursorGuard.cursorRestores();
        ControlModeHelper.closeScreenAsAgent(game, () -> {
            game.closeScreen();
            vanillaGrabs++;
            return "{\"screen_closed\":true}";
        });
        check(!FakeDesktop.confined && !mouse.grabbed(), "the agent's close is undone with the cursor on the spot the grab warps it to");
        check(FakeDesktop.cursorIsAt(FakeDesktop.centreX(), FakeDesktop.centreY()), "and the cursor stays there");
        check(CursorGuard.cursorRestores() == restores, "with nothing to put back, nothing is put back");

        // Behind another window vanilla does not grab: nothing to undo.
        game.openScreen();
        game.setWindowActive(false);
        undone = ControlModeHelper.getGrabsReleased();
        ControlModeHelper.closeScreenAsAgent(game, () -> {
            game.closeScreen();
            return "{\"screen_closed\":true}";
        });
        check(!FakeDesktop.confined && !mouse.grabbed(), "a screen closing behind another window grabs nothing");
        check(ControlModeHelper.getGrabsReleased() == undone, "and nothing is undone");
        game.setWindowActive(true);

        // No screen to close: the answer is the close's, and nothing is undone.
        String none = ControlModeHelper.closeScreenAsAgent(game, () -> "{\"error\":\"no screen to close\"}");
        check(none.contains("no screen to close"), "the tool answers what the close answered: " + none);
        check(ControlModeHelper.getGrabsReleased() == undone, "and nothing is undone where no screen closed");
    }

    /** The mod has no window to name on the runtime of the cleanroom fake:
     *  GLFW is never called there (the fake counts every call). */
    private static void glfwIsNeverCalled() throws Exception {
        int calls = Class.forName("org.lwjgl.glfw.GLFW").getField("calls").getInt(null);
        check(calls == 0, "GLFW is never called on a runtime that gives the mod no window: " + calls + " calls");
    }

    private static void backgroundInputMode(FakeGame game) {
        FakeMouse mouse = game.mouse();
        check(McpConfig.isBackgroundInputMode(), "the run is in background input mode");
        check(mouse.keepsFlag() == CursorGuard.knowsVanillaFlag(game),
            "the guard knows vanilla's flag exactly where vanilla keeps one: it knows " + CursorGuard.knowsVanillaFlag(game));

        // Nobody holds the game: vanilla's own grabs are still undone.
        game.leaveWorld();
        game.enterWorld();
        vanillaGrabs++;
        check(FakeDesktop.confined, "joining a world grabs");
        tick(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "the guard frees the cursor with no control mode at all");
        FakeDesktop.moveCursor(900, 450);
        tick(game);
        grab(mouse);
        tick(game);
        check(!FakeDesktop.confined, "a later grab is undone too");
        check(FakeDesktop.cursorIsAt(900, 450), "and the cursor returns to where the user was");

        // The player's handover does not grab either.
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        exitByHandover(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "a handover in background input mode leaves the cursor free");
    }

    /** The sampler thread itself, which the rest of the test keeps from
     *  running and stands in for: one while control mode lasts, gone when
     *  control mode ends, and never two where control mode was left and
     *  taken again within one of its sleeps. */
    private static void theSamplerThread(FakeGame game) {
        CursorGuard.samplerEnabled = true;
        try {
            ControlModeHelper.enterMcpControlMode(game);
            check(samplers() == 1, "one sampler reads the desktop cursor while control mode lasts, got " + samplers());
            // Leaving control mode asks the sampler to stop, and taking
            // control again at once - before it woke from its sleep and saw
            // that - starts a second one. The first has to go.
            exit(game);
            ControlModeHelper.tickMcpControlMode(game);
            now += 50;
            ControlModeHelper.enterMcpControlMode(game);
            check(samplers() >= 1, "a sampler reads the desktop cursor again once control mode is taken back");
            long limit = System.currentTimeMillis() + 5_000;
            while (samplers() != 1 && System.currentTimeMillis() < limit) sleep(20);
            check(samplers() == 1, "exactly one: the one on its way out ends with its sleep, got " + samplers());
            exit(game);
            ControlModeHelper.tickMcpControlMode(game);
            now += 50;
            limit = System.currentTimeMillis() + 5_000;
            while (samplers() != 0 && System.currentTimeMillis() < limit) sleep(20);
            check(samplers() == 0, "no sampler is left once control mode has ended");
        } finally {
            CursorGuard.samplerEnabled = false;
        }
    }

    /** The render thread reads the desktop cursor right where the sampler
     *  does, so the readings of several threads must all be kept. */
    private static void readingsOfSeveralThreads() throws Exception {
        final int threads = 4, each = 500;
        int before = CursorGuard.readings();
        final Throwable[] failed = new Throwable[1];
        Thread[] readers = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            readers[t] = new Thread(() -> {
                try {
                    for (int i = 0; i < each; i++) CursorGuard.sampleDesktopCursor();
                } catch (Throwable e) {
                    synchronized (failed) {
                        if (failed[0] == null) failed[0] = e;
                    }
                }
            });
            readers[t].start();
        }
        for (Thread reader : readers) reader.join();
        if (failed[0] != null) throw new AssertionError("a reading failed", failed[0]);
        check(CursorGuard.readings() == before + threads * each,
            "every reading of every thread is kept: " + (CursorGuard.readings() - before) + " of " + threads * each);
    }

    /** The system refuses to move the cursor: nothing was put back, and the
     *  guard says so, by reading the move back and finding the cursor where
     *  it was. (The Win32 binding answers false of a refused move, and the
     *  guard goes by the reading all the same, as it must for the LWJGL2
     *  mouse, which says nothing: theMousePutsItBack.) */
    private static void aRefusedMove(FakeGame game) {
        FakeMouse mouse = game.mouse();
        ControlModeHelper.enterMcpControlMode(game);
        FakeDesktop.moveCursor(520, 310);
        tick(game);
        int restores = CursorGuard.cursorRestores();
        FakeDesktop.refuseMoves = true;
        guardErrorsProvoked++;
        try {
            grab(mouse);
            tick(game);
            check(CursorGuard.cursorRestores() == restores, "a move the window system refused is not counted as a restore");
            check(!CursorGuard.desktopCursorGivenUp(), "one refused move does not give the route to the desktop cursor up");
        } finally {
            FakeDesktop.refuseMoves = false;
        }
        // The route works on.
        FakeDesktop.moveCursor(610, 370);
        tick(game);
        grab(mouse);
        tick(game);
        check(FakeDesktop.cursorIsAt(610, 370), "and the cursor is put back again after a refused move");
        exit(game);
    }

    /** A route to the desktop cursor that fails once is not given up, one
     *  that fails again and again is - a grab is still undone without it -
     *  and taking control again gives it a new chance. */
    private static void desktopCursorFailures(FakeGame game) {
        FakeMouse mouse = game.mouse();
        FakeDesktopCursor cursor = route = new FakeDesktopCursor();
        CursorGuard.useDesktopCursor(cursor);
        ControlModeHelper.enterMcpControlMode(game);
        // Failures that do not come in a row do not add up: a good reading
        // of the sampler after each one makes its count start again, on the
        // readings of the sampler alone, with nothing read or moved by the
        // guard in between.
        for (int failure = 1; failure <= 4; failure++) {
            route.failReads = 1;
            guardErrorsProvoked++;
            CursorGuard.sampleDesktopCursor();
            CursorGuard.sampleDesktopCursor();
            check(!CursorGuard.desktopCursorGivenUp(),
                "failure " + failure + " of the route to the desktop cursor, each with a good reading after it, does not give the route up");
        }
        FakeDesktop.moveCursor(1300, 150);
        // One reading fails.
        guardErrorsProvoked++;
        cursor.failReads = 1;
        tick(game);
        check(!CursorGuard.desktopCursorGivenUp(), "one failed reading does not give the route to the desktop cursor up");
        CursorGuard.sampleDesktopCursor();
        grab(mouse);
        tick(game);
        check(FakeDesktop.cursorIsAt(1300, 150), "and the cursor is still put back where the user had it");
        // The third failure in a row is one too many.
        cursor.failReads = 1000;
        guardErrorsProvoked++;
        tick(game);
        guardErrorsProvoked++;
        tick(game);
        check(!CursorGuard.desktopCursorGivenUp(), "two failed readings in a row do not give the route up");
        guardErrorsProvoked++;
        tick(game);
        check(CursorGuard.desktopCursorGivenUp(), "three failed readings in a row give the route up");
        // Without a route a grab is still undone, and nothing is put back.
        int restores = CursorGuard.cursorRestores();
        FakeDesktop.moveCursor(410, 260);
        grab(mouse);
        tick(game);
        check(!FakeDesktop.confined, "a grab is still undone without a route to the desktop cursor");
        check(CursorGuard.cursorRestores() == restores, "and nothing is put back where nothing can be read");
        // Taking control again gives the route a new chance.
        exit(game);
        FakeDesktop.moveCursor(640, 330);
        cursor.failReads = 0;
        ControlModeHelper.enterMcpControlMode(game);
        check(!CursorGuard.desktopCursorGivenUp(), "taking control again gives the route to the desktop cursor a new chance");
        tick(game);
        grab(mouse);
        tick(game);
        check(FakeDesktop.cursorIsAt(640, 330), "and the cursor is put back again");
        exit(game);
    }

    /** A route to the cursor can read one place and write another: on a
     *  display whose monitors are scaled differently, AWT's did in a game on
     *  1.12.2 - a cursor read at (922, 628) was written to (544, 416). Every
     *  put-back is read back. One that lands elsewhere is reported, is no
     *  restore, and is the last: the route goes on reading, so a grab is
     *  still found and undone, but the cursor is not moved again in this
     *  game, and the guard does not say so twice. The LWJGL2 run goes
     *  through theMousePutsItBack instead: there the mouse does the moves. */
    private static void aRouteThatLandsElsewhere(FakeGame game) {
        FakeMouse mouse = game.mouse();
        FakeDesktopCursor cursor = route = new FakeDesktopCursor();
        cursor.landsFarOff = true;
        CursorGuard.useDesktopCursor(cursor);
        ControlModeHelper.enterMcpControlMode(game);
        // The user's cursor, far from the game window.
        FakeDesktop.moveCursor(2400, 1300);
        tick(game);
        int undone = ControlModeHelper.getGrabsReleased();
        int restores = CursorGuard.cursorRestores();
        guardErrorsProvoked++;
        grab(mouse);
        tick(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "the grab is undone all the same");
        check(ControlModeHelper.getGrabsReleased() == undone + 1, "and counted");
        check(cursor.moves == 1, "the route was asked for the move");
        check(!FakeDesktop.cursorIsAt(2400, 1300), "and the cursor did not land where it was asked to go: " + FakeDesktop.cursorX + ", " + FakeDesktop.cursorY);
        check(CursorGuard.guardErrors() == guardErrorsProvoked, "a put-back that lands elsewhere is reported: " + CursorGuard.guardErrors() + " for " + guardErrorsProvoked + " made");
        check(CursorGuard.lastGuardError().contains("not exact"), "and says what happened: " + CursorGuard.lastGuardError());
        check(CursorGuard.cursorRestores() == restores, "and is no restore: " + CursorGuard.cursorRestores());
        check(CursorGuard.putBackNotExact(), "and no put-back is tried again in this game");
        // The route still reads: the next grab is found and undone. The
        // cursor stays where the lift left it.
        FakeDesktop.moveCursor(2500, 1400);
        tick(game);
        grab(mouse);
        tick(game);
        int leftX = FakeDesktop.cursorX, leftY = FakeDesktop.cursorY;
        check(ControlModeHelper.getGrabsReleased() == undone + 2, "the next grab is still undone");
        check(FakeDesktop.cursorIsAt(leftX, leftY) && leftX == FakeDesktop.centreX() && leftY == FakeDesktop.centreY(),
            "and the cursor stays where the lift left it, the centre the grab warped it to: the route is not written through again");
        check(cursor.moves == 1, "for " + cursor.moves + " moves of the route");
        check(CursorGuard.guardErrors() == guardErrorsProvoked, "and the guard does not report it twice");
        exit(game);
    }

    /** On the LWJGL2 mouse the cursor is put back through that mouse, in the
     *  coordinates of its window, and not through the route to the desktop
     *  cursor: that route is AWT's on those clients, and on a display whose
     *  monitors are scaled differently it writes somewhere else than where
     *  it read. The mouse's move is read back like any other. */
    private static void theMousePutsItBack(FakeGame game) {
        FakeMouse mouse = game.mouse();
        FakeDesktopCursor cursor = route = new FakeDesktopCursor();
        cursor.landsFarOff = true;
        CursorGuard.useDesktopCursor(cursor);
        ControlModeHelper.enterMcpControlMode(game);
        FakeDesktop.moveCursor(2400, 1300);
        tick(game);
        int undone = ControlModeHelper.getGrabsReleased();
        int restores = CursorGuard.cursorRestores();
        grab(mouse);
        tick(game);
        check(!FakeDesktop.confined && !mouse.grabbed(), "the grab is undone");
        check(FakeDesktop.cursorIsAt(2400, 1300), "and the cursor is back where the user had it, through the LWJGL2 mouse");
        check(cursor.moves == 0, "and the route that lands elsewhere was not asked to move it: " + cursor.moves + " moves");
        check(CursorGuard.cursorRestores() == restores + 1, "and the put-back is counted");
        check(CursorGuard.guardErrors() == guardErrorsProvoked, "with no error: " + CursorGuard.lastGuardError());

        // The system refuses to move the cursor: LWJGL2's route only logs
        // that, and believes the cursor where it asked for it.
        FakeDesktop.moveCursor(2500, 1400);
        tick(game);
        FakeDesktop.refuseMoves = true;
        guardErrorsProvoked++;
        try {
            grab(mouse);
            tick(game);
        } finally {
            FakeDesktop.refuseMoves = false;
        }
        check(!FakeDesktop.confined && !mouse.grabbed(), "the grab is undone after a move that was refused");
        check(CursorGuard.guardErrors() == guardErrorsProvoked, "a put-back that did not move the cursor is reported: " + CursorGuard.guardErrors() + " for " + guardErrorsProvoked + " made");
        check(CursorGuard.lastGuardError().contains("it was not moved"), "and says what happened: " + CursorGuard.lastGuardError());
        check(CursorGuard.cursorRestores() == restores + 1, "and is no restore: " + CursorGuard.cursorRestores());
        check(!CursorGuard.putBackNotExact(), "and the put-backs go on: a refusal is no route that is wrong");
        FakeDesktop.moveCursor(2600, 1500);
        tick(game);
        grab(mouse);
        tick(game);
        check(FakeDesktop.cursorIsAt(2600, 1500), "and the cursor is put back again after a move that was refused");
        check(cursor.moves == 0, "through the mouse still: " + cursor.moves + " moves of the route");

        // The mouse cannot move the cursor: the route to the desktop cursor
        // puts it back instead, and that move is read back like any other.
        FakeDesktop.moveCursor(2700, 1600);
        tick(game);
        // One error for the mouse, one for the route.
        guardErrorsProvoked += 2;
        FakeDesktop.mouseNotCreated = true;
        try {
            grab(mouse);
            tick(game);
        } finally {
            FakeDesktop.mouseNotCreated = false;
        }
        check(!FakeDesktop.confined && !mouse.grabbed(), "the grab is undone all the same");
        check(cursor.moves == 1, "and the route to the desktop cursor was asked to put it back: " + cursor.moves + " moves");
        check(!FakeDesktop.cursorIsAt(2700, 1600), "and the cursor did not land where it was asked to go: " + FakeDesktop.cursorX + ", " + FakeDesktop.cursorY);
        check(CursorGuard.guardErrors() == guardErrorsProvoked, "and both are reported, the mouse's and the route's: " + CursorGuard.guardErrors() + " for " + guardErrorsProvoked + " made");
        check(CursorGuard.lastGuardError().contains("not exact"), "the last of them what became of the move: " + CursorGuard.lastGuardError());
        check(CursorGuard.cursorRestores() == restores + 2, "and a move that landed elsewhere is no restore: " + CursorGuard.cursorRestores());
        check(CursorGuard.putBackNotExact(), "and no put-back is tried again in this game");
        // The routes go on reading: the next grab is still undone, and the
        // cursor stays where the lift left it.
        int mouseMoves = FakeDesktop.mouseMoves;
        FakeDesktop.moveCursor(2800, 1700);
        tick(game);
        grab(mouse);
        tick(game);
        check(ControlModeHelper.getGrabsReleased() == undone + 5, "the next grab is still undone: " + ControlModeHelper.getGrabsReleased() + " for " + undone + " before");
        check(FakeDesktop.mouseMoves == mouseMoves + 1, "and the lift's own move is the mouse's only one: " + (FakeDesktop.mouseMoves - mouseMoves));
        check(FakeDesktop.cursorIsAt(FakeDesktop.WINDOW_X + FakeDesktop.inWindowX(), FakeDesktop.WINDOW_Y + FakeDesktop.HEIGHT - 1 - FakeDesktop.inWindowY()),
            "and the cursor stays where the lift left it");
        check(cursor.moves == 1, "with no second move of a route that is not exact");
        check(CursorGuard.guardErrors() == guardErrorsProvoked, "and the guard does not report it twice");
        exit(game);
    }

    /** An error the guard hits is still reported after the pass it happened
     *  in, and is counted once: the count says whether it keeps happening. */
    private static void anErrorStaysVisible(FakeGame game) {
        FakeMouse mouse = game.mouse();
        ControlModeHelper.enterMcpControlMode(game);
        tick(game);
        guardErrorsProvoked++;
        if (mouse.keepsFlag()) {
            // Vanilla's own release fails, as it does when its window is gone.
            mouse.failNextRelease();
            game.openScreen();
            game.closeScreen();
            vanillaGrabs++;
            check(FakeDesktop.confined, "a screen closing on the world grabs");
            tick(game);
            check(!FakeDesktop.confined && !mouse.grabbed(), "the grab is undone and vanilla is cleared all the same");
        } else {
            // The guard never asks the old helpers for a release: there a
            // reading of the desktop cursor fails.
            route.failReads = 1;
            tick(game);
        }
        check(CursorGuard.guardErrors() == guardErrorsProvoked, "the error of that pass is counted: " + CursorGuard.guardErrors());
        String reported = CursorGuard.lastGuardError();
        check(!reported.isEmpty(), "and is still reported once the pass is over: " + reported);
        tick(game);
        tick(game);
        check(CursorGuard.guardErrors() == guardErrorsProvoked, "and not counted again while nothing fails");
        check(CursorGuard.lastGuardError().equals(reported), "and still the one reported while nothing else fails");
        exit(game);
    }

    /** Vanilla's post-grab attack delay, by whichever name the run gives
     *  it: missTime, or the SRG id of the Forge builds of an SRG era. */
    private static int attackDelay(FakeGame game) {
        for (String name : new String[]{"missTime", "field_71429_W", "f_91078_"}) {
            try {
                return game.getClass().getField(name).getInt(game);
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("the fake game keeps no attack delay");
    }

    private static void setAttackDelay(FakeGame game, int value) {
        for (String name : new String[]{"missTime", "field_71429_W", "f_91078_"}) {
            try {
                game.getClass().getField(name).setInt(game, value);
                return;
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("the fake game keeps no attack delay");
    }

    /** How many threads read the desktop cursor at this moment. */
    private static int samplers() {
        int live = 0;
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if ("mcp-cursor-sampler".equals(thread.getName())) live++;
        }
        return live;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** A way out of control mode over the API. */
    private static String exit(FakeGame game) {
        exits++;
        return ControlModeHelper.exitMcpControlMode(game);
    }

    /** The player's own click on the overlay that hands control back. */
    private static void exitByHandover(FakeGame game) {
        exits++;
        ControlModeHelper.exitMcpControlMode(game, true);
    }

    /** Vanilla grabs: a screen closing, a click in a world. */
    private static void grab(FakeMouse mouse) {
        mouse.grab();
        vanillaGrabs++;
        check(FakeDesktop.confined, "the vanilla grab confined the cursor");
    }

    /** A client tick of the era entry, 50 ms on. */
    private static void tick(FakeGame game) {
        ControlModeHelper.tickMcpControlMode(game);
        now += 50;
        check(CursorGuard.guardErrors() == guardErrorsProvoked,
            "the guard hit no error it was not made to hit: " + CursorGuard.guardErrors() + " for "
            + guardErrorsProvoked + " made, the last " + CursorGuard.lastGuardError());
    }

    private static void check(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    /** The user's cursor of the fake desktop, as the guard reads and writes
     *  it where it has no route of its own. */
    private static final class FakeDesktopCursor implements CursorGuard.DesktopCursor {
        /** How many readings are to fail next, as a broken route's do. */
        int failReads;
        /** A route that writes somewhere else than it reads, as AWT's did
         *  on a display whose monitors are scaled differently: the move of a
         *  game on 1.12.2 that was asked for (922, 628) landed at (544, 416). */
        boolean landsFarOff;
        /** How many moves were asked for. */
        int moves;

        public boolean available() { return true; }

        public int[] position() {
            if (failReads > 0) {
                failReads--;
                throw new IllegalStateException("the desktop cursor cannot be read");
            }
            return new int[]{FakeDesktop.cursorX, FakeDesktop.cursorY};
        }

        public void move(int x, int y) {
            moves++;
            FakeDesktop.cursorX = landsFarOff ? x - 378 : x;
            FakeDesktop.cursorY = landsFarOff ? y - 212 : y;
        }
    }

}
