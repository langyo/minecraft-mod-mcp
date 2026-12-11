import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import xyz.langyo.minecraft.mcp.common.ControlModeHelper;
import xyz.langyo.minecraft.mcp.common.PlayerWorldHelper;
import xyz.langyo.minecraft.mcp.common.ReflectionHelper;
import xyz.langyo.minecraft.mcp.common.ScreenInteractionHelper;

/**
 * Checks of the common code that need no game.
 *
 * The stand-ins below carry the field and method names of a game in the
 * official mappings, in the Forge SRG names (those of 1.16 and those from
 * 1.17.1 on) and in a production Fabric game. scripts/test_common_offline.py
 * compiles them with the common code and runs this class.
 */
public class OfflineCheck {
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        // The debug log of the mod goes to the home folder; none is written here.
        Field debug = ReflectionHelper.class.getDeclaredField("dbgEnabled");
        debug.setAccessible(true);
        debug.setBoolean(null, false);

        // The second run has a stand-in for the class of the pause screen.
        if (args.length > 0 && args[0].equals("with-screen-class")) {
            pauseByScreen();
            System.exit(failed == 0 ? 0 : 1);
        }
        screens();
        ids();
        pause();
        mouse();

        System.out.println(failed == 0 ? "All checks passed." : failed + " check(s) failed.");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static void equal(String name, Object expected, Object actual) {
        if (expected.equals(actual)) {
            System.out.println("ok   " + name);
        } else {
            failed++;
            System.out.println("FAIL " + name);
            System.out.println("       expected " + expected);
            System.out.println("       actual   " + actual);
        }
    }

    /** What every press method of the stand-ins counts. */
    public static class Presses {
        static int count;
        public static void add() { count++; }
    }

    public static class Text {
        private final String text;
        public Text(String text) { this.text = text; }
        public String getString() { return text; }
    }

    /** A text of a production Fabric game, where getString has no mapping. */
    public static class FabricText {
        private final String text;
        public FabricText(String text) { this.text = text; }
        public String method_10851() { return text; }
    }

    /** The callback a button of 1.16 and later keeps; its method is called onPress in every naming. */
    public static class PressHandler {
        public void onPress(Object widget) { Presses.add(); }
    }

    public static class OfficialWidget {
        public int x, y, width, height;
        public OfficialWidget(int x, int y, int width, int height) { this.x = x; this.y = y; this.width = width; this.height = height; }
        public Text getMessage() { return new Text("label" + y); }
        public void onPress() { Presses.add(); }
    }

    /** A button as the Forge SRG names of 1.16 have it. */
    public static class Forge16Button {
        public int field_230690_l_, field_230691_m_, field_230688_j_, field_230689_k_;
        public Object field_230697_t_ = new PressHandler();
        public Forge16Button(int x, int y, int width, int height) { field_230690_l_ = x; field_230691_m_ = y; field_230688_j_ = width; field_230689_k_ = height; }
        public Text func_230458_i_() { return new Text("label" + field_230690_l_); }
    }

    /** A widget that takes a click but keeps no callback, in the Forge SRG names of 1.16. */
    public static class Forge16Pressable {
        public int field_230690_l_, field_230691_m_, field_230688_j_, field_230689_k_;
        public Forge16Pressable(int x, int y, int width, int height) { field_230690_l_ = x; field_230691_m_ = y; field_230688_j_ = width; field_230689_k_ = height; }
        public Text func_230458_i_() { return new Text("label" + field_230690_l_); }
        public void func_230930_b_() { Presses.add(); }
    }

    /** A button as a production Fabric game has it. */
    public static class FabricButton {
        public int field_22760, field_22761, field_22758, field_22759;
        public Object field_22767 = new PressHandler();
        public FabricButton(int x, int y, int width, int height) { field_22760 = x; field_22761 = y; field_22758 = width; field_22759 = height; }
        public FabricText method_25369() { return new FabricText("label" + field_22760); }
    }

    public static class FabricPressable {
        public int field_22760, field_22761, field_22758, field_22759;
        public FabricPressable(int x, int y, int width, int height) { field_22760 = x; field_22761 = y; field_22758 = width; field_22759 = height; }
        public FabricText method_25369() { return new FabricText("label" + field_22760); }
        public void method_25306() { Presses.add(); }
    }

    /** A button as the Forge SRG names from 1.17.1 on have it. */
    public static class Srg17Button {
        public int f_93620_, f_93621_, f_93618_, f_93619_;
        public Object f_93717_ = new PressHandler();
        public Srg17Button(int x, int y, int width, int height) { f_93620_ = x; f_93621_ = y; f_93618_ = width; f_93619_ = height; }
        public Text m_6035_() { return new Text("label" + f_93620_); }
    }

    /** A button of 1.13.2 and before: it has a numeric id. */
    public static class IdButton {
        public int id, x, y, width, height;
        public String displayString;
        public IdButton(int id, int x, int y, int width, int height, String label) {
            this.id = id; this.x = x; this.y = y; this.width = width; this.height = height; displayString = label;
        }
        public void onPress(double mouseX, double mouseY) { Presses.add(); }
    }

    public static class OfficialScreen {
        public List<Object> children = new ArrayList<Object>();
        public List<Object> renderables = new ArrayList<Object>();
    }

    public static class Forge16Screen {
        public List<Object> field_230705_e_ = new ArrayList<Object>();
        public List<Object> field_230710_m_ = new ArrayList<Object>();
    }

    public static class FabricScreen {
        public List<Object> field_22786 = new ArrayList<Object>();
        public List<Object> field_22791 = new ArrayList<Object>();
    }

    public static class Srg17Screen {
        public List<Object> f_96540_ = new ArrayList<Object>();
        public List<Object> f_169369_ = new ArrayList<Object>();
    }

    public static class IdScreen {
        public List<Object> buttonList = new ArrayList<Object>();
    }

    /** What the tools get as the game: the current screen, a way to set it, and a world when one is loaded. */
    public static class Mc {
        public Object screen;
        public Object level = new Object();
        public void setScreen(Object screen) { this.screen = screen; }
    }

    public static class PauseOfficial extends Mc {
        public boolean asked;
        public int calls;
        public void pauseGame(boolean pause) { asked = pause; calls++; }
    }

    public static class PauseForge16 extends Mc {
        public boolean asked;
        public int calls;
        public void func_71385_j(boolean pause) { asked = pause; calls++; }
    }

    public static class PauseSrg17 extends Mc {
        public boolean asked;
        public int calls;
        public void m_91358_(boolean pause) { asked = pause; calls++; }
    }

    public static class PauseFabric extends Mc {
        public boolean asked;
        public int calls;
        public void method_20539(boolean pause) { asked = pause; calls++; }
    }

    /** A game as a production Fabric game names it: the screen is field_1755 and the world field_1687. */
    public static class GameFabric {
        public Object field_1755;
        public Object field_1687 = new Object();
        public void setScreen(Object screen) { field_1755 = screen; }
        public void method_20539(boolean pause) { Presses.add(); }
    }

    /**
     * A game as the Forge SRG names from 1.17.1 on have it: the screen is f_91080_,
     * the level f_91073_ and the method that pauses m_91358_.
     */
    public static class GameSrg17 {
        public Object f_91080_;
        public Object f_91073_ = new Object();
        public void setScreen(Object screen) { f_91080_ = screen; }
        public void m_91358_(boolean pause) { Presses.add(); }
    }

    /**
     * A game as a production Fabric game names it, with the setter of that
     * naming too: the screen is field_1755 and the setter method_1507.
     */
    public static class GameFabricSetter {
        public Object field_1755;
        public void method_1507(Object screen) { field_1755 = screen; }
    }

    /** A game that names its screen setter with the user-visible names of a production game only. */
    public static class GameFabricOnlySetter {
        public Object screen;
        public boolean set;
        public void method_1507(Object screen) { this.screen = screen; set = true; }
    }

    // A second boolean in each: with a single one the code takes that for the flag.

    public static class MouseOfficial {
        public boolean mouseGrabbed = true, leftDown;
        public double accumulatedDX = 1.5, accumulatedDY = 2.5;
    }

    public static class MouseForge16 {
        public boolean field_198051_p = true, leftDown;
        public double field_198048_m = 1.5, field_198049_n = 2.5;
    }

    public static class MouseSrg17 {
        public boolean f_91520_ = true, leftDown;
        public double f_91516_ = 1.5, f_91517_ = 2.5;
    }

    public static class MouseFabric {
        public boolean field_1783 = true, leftDown;
        public double field_1789 = 1.5, field_1787 = 2.5;
    }

    private static String button(int id, int x, int y, int w, int h, String label) {
        return "{\"id\":" + id + ",\"x\":" + x + ",\"y\":" + y + ",\"w\":" + w + ",\"h\":" + h + ",\"label\":\"" + label + "\"}";
    }

    private static String buttons(String screen, boolean ids, String... buttons) {
        return "{\"screen\":\"" + screen + "\",\"ids\":" + ids + ",\"buttons\":[" + String.join(",", buttons) + "]}";
    }

    private static void screens() {
        Mc mc = new Mc();

        OfficialScreen official = new OfficialScreen();
        OfficialWidget play = new OfficialWidget(10, 20, 100, 20), quit = new OfficialWidget(10, 50, 100, 20);
        official.children.addAll(Arrays.asList(play, quit));
        // Every widget is in both lists; it is listed once.
        official.renderables.addAll(Arrays.asList(play, quit));
        mc.screen = official;
        equal("official names: the buttons, each once",
                buttons("OfficialScreen", false, button(0, 10, 20, 100, 20, "label20"), button(0, 10, 50, 100, 20, "label50")),
                ScreenInteractionHelper.getScreenButtons(mc));

        Forge16Screen forge16 = new Forge16Screen();
        Forge16Button forgeButton = new Forge16Button(10, 20, 100, 20);
        Forge16Pressable forgePressable = new Forge16Pressable(10, 60, 80, 20);
        forge16.field_230705_e_.addAll(Arrays.asList(forgeButton, forgePressable));
        forge16.field_230710_m_.addAll(Arrays.asList(forgeButton, forgePressable));
        mc.screen = forge16;
        equal("Forge SRG names of 1.16: the buttons with their place and size",
                buttons("Forge16Screen", false, button(0, 10, 20, 100, 20, "label10"), button(0, 10, 60, 80, 20, "label10")),
                ScreenInteractionHelper.getScreenButtons(mc));
        equal("Forge SRG names of 1.16: the widgets by index",
                "{\"screen\":\"Forge16Screen\",\"widgets\":["
                        + "{\"i\":0,\"c\":\"Forge16Button\",\"x\":10,\"y\":20,\"w\":100,\"h\":20,\"press\":true},"
                        + "{\"i\":1,\"c\":\"Forge16Pressable\",\"x\":10,\"y\":60,\"w\":80,\"h\":20,\"press\":true}],\"total\":2}",
                ScreenInteractionHelper.enumerateWidgets(mc));
        int before = Presses.count;
        equal("Forge SRG names of 1.16: a click by index through the callback",
                "{\"clicked\":true,\"index\":0,\"via\":\"onPress.onPress\",\"class\":\"Forge16Button\"}",
                ScreenInteractionHelper.clickButtonByIndex(mc, 0));
        equal("Forge SRG names of 1.16: the button was pressed once", 1, Presses.count - before);
        before = Presses.count;
        equal("Forge SRG names of 1.16: a click by index through the press method",
                "{\"clicked\":true,\"index\":1,\"method\":\"func_230930_b_\",\"class\":\"Forge16Pressable\"}",
                ScreenInteractionHelper.clickButtonByIndex(mc, 1));
        equal("Forge SRG names of 1.16: the widget was pressed once", 1, Presses.count - before);

        FabricScreen fabric = new FabricScreen();
        FabricButton fabricButton = new FabricButton(10, 20, 100, 20);
        FabricPressable fabricPressable = new FabricPressable(10, 60, 80, 20);
        fabric.field_22786.addAll(Arrays.asList(fabricButton, fabricPressable));
        fabric.field_22791.addAll(Arrays.asList(fabricButton, fabricPressable));
        mc.screen = fabric;
        equal("production Fabric: the buttons with their place and size",
                buttons("FabricScreen", false, button(0, 10, 20, 100, 20, "label10"), button(0, 10, 60, 80, 20, "label10")),
                ScreenInteractionHelper.getScreenButtons(mc));
        before = Presses.count;
        equal("production Fabric: a click by index through the press method",
                "{\"clicked\":true,\"index\":1,\"method\":\"method_25306\",\"class\":\"FabricPressable\"}",
                ScreenInteractionHelper.clickButtonByIndex(mc, 1));
        equal("production Fabric: the widget was pressed once", 1, Presses.count - before);

        Srg17Screen srg17 = new Srg17Screen();
        Srg17Button srgButton = new Srg17Button(10, 20, 100, 20);
        srg17.f_96540_.add(srgButton);
        srg17.f_169369_.add(srgButton);
        mc.screen = srg17;
        equal("Forge SRG names from 1.17.1 on: the button",
                buttons("Srg17Screen", false, button(0, 10, 20, 100, 20, "label10")),
                ScreenInteractionHelper.getScreenButtons(mc));

        // The same screens, in a game that names its screen field as a production game does.
        GameFabric gameFabric = new GameFabric();
        gameFabric.field_1755 = fabric;
        equal("production Fabric: the screen is found by its name",
                buttons("FabricScreen", false, button(0, 10, 20, 100, 20, "label10"), button(0, 10, 60, 80, 20, "label10")),
                ScreenInteractionHelper.getScreenButtons(gameFabric));
        GameSrg17 gameSrg17 = new GameSrg17();
        gameSrg17.f_91080_ = srg17;
        equal("Forge SRG names from 1.17.1 on: the screen is found by its name",
                buttons("Srg17Screen", false, button(0, 10, 20, 100, 20, "label10")),
                ScreenInteractionHelper.getScreenButtons(gameSrg17));
    }

    private static void ids() {
        Mc mc = new Mc();
        int before;

        OfficialScreen official = new OfficialScreen();
        official.children.add(new OfficialWidget(10, 20, 100, 20));
        mc.screen = official;
        before = Presses.count;
        equal("no ids: a click by id is refused",
                "{\"error\":\"the widgets of this screen have no ids; use enumerate_widgets and click_button_index\"}",
                ScreenInteractionHelper.clickButtonById(mc, 0));
        equal("no ids: nothing is pressed", 0, Presses.count - before);

        IdScreen old = new IdScreen();
        old.buttonList.addAll(Arrays.asList(
                new IdButton(1, 10, 20, 100, 20, "One"), new IdButton(2, 10, 50, 100, 20, "Two")));
        mc.screen = old;
        equal("ids: the buttons keep their ids",
                buttons("IdScreen", true, button(1, 10, 20, 100, 20, "One"), button(2, 10, 50, 100, 20, "Two")),
                ScreenInteractionHelper.getScreenButtons(mc));
        before = Presses.count;
        equal("ids: a click by id", "{\"clicked\":true,\"button_id\":2,\"btn_method\":\"onPress\"}",
                ScreenInteractionHelper.clickButtonById(mc, 2));
        equal("ids: the button was pressed once", 1, Presses.count - before);
        before = Presses.count;
        equal("ids: an id that is not on the screen", "{\"error\":\"button 7 not found\"}",
                ScreenInteractionHelper.clickButtonById(mc, 7));
        equal("ids: id 0 is not the first button", "{\"error\":\"button 0 not found\"}",
                ScreenInteractionHelper.clickButtonById(mc, 0));
        equal("ids: nothing is pressed for either", 0, Presses.count - before);
    }

    private static void pause() {
        int before;
        PauseOfficial official = new PauseOfficial();
        equal("pause, official name: the method is called",
                "{\"paused\":true,\"method\":\"pauseGame\"}", PlayerWorldHelper.openPauseMenu(official));
        equal("pause, official name: false is asked for", false, official.asked);

        PauseForge16 forge16 = new PauseForge16();
        equal("pause, Forge SRG names up to 1.16.5: the method is called",
                "{\"paused\":true,\"method\":\"func_71385_j\"}", PlayerWorldHelper.openPauseMenu(forge16));
        equal("pause, Forge SRG names up to 1.16.5: false is asked for", false, forge16.asked);

        PauseSrg17 srg17 = new PauseSrg17();
        equal("pause, Forge SRG names from 1.17.1 on: the method is called",
                "{\"paused\":true,\"method\":\"m_91358_\"}", PlayerWorldHelper.openPauseMenu(srg17));
        equal("pause, Forge SRG names from 1.17.1 on: false is asked for", false, srg17.asked);

        PauseFabric fabric = new PauseFabric();
        equal("pause, production Fabric: the method is called",
                "{\"paused\":true,\"method\":\"method_20539\"}", PlayerWorldHelper.openPauseMenu(fabric));
        equal("pause, production Fabric: false is asked for", false, fabric.asked);

        GameFabric gameFabric = new GameFabric();
        before = Presses.count;
        equal("pause, production Fabric: the world is found by its name",
                "{\"paused\":true,\"method\":\"method_20539\"}", PlayerWorldHelper.openPauseMenu(gameFabric));
        equal("pause, production Fabric: it was pressed once", 1, Presses.count - before);

        GameSrg17 gameSrg17 = new GameSrg17();
        before = Presses.count;
        equal("pause, Forge SRG names from 1.17.1 on: the world is found by its name",
                "{\"paused\":true,\"method\":\"m_91358_\"}", PlayerWorldHelper.openPauseMenu(gameSrg17));
        equal("pause, Forge SRG names from 1.17.1 on: it was pressed once", 1, Presses.count - before);

        // close_screen with the setter of a production Fabric game. The stand-in
        // has no keyPressed, so the screen is closed through the setter only;
        // the field it writes proves that the setter with that name was found.
        GameFabricSetter setter = new GameFabricSetter();
        setter.field_1755 = new Object();
        equal("close_screen, production Fabric: the setter is found by its name",
                "{\"screen_closed\":true,\"method\":\"method_1507(null)\",\"was\":\"Object\"}",
                PlayerWorldHelper.closeScreen(setter));
        equal("close_screen, production Fabric: the screen is null after the call", true, setter.field_1755 == null);

        GameFabricOnlySetter only = new GameFabricOnlySetter();
        only.screen = new Object();
        equal("close_screen, production Fabric: the setter is called with null",
                "{\"screen_closed\":true,\"method\":\"method_1507(null)\",\"was\":\"Object\"}",
                PlayerWorldHelper.closeScreen(only));
        equal("close_screen, production Fabric: the setter was called", true, only.set);
        equal("close_screen, production Fabric: the screen field holds null now", true, only.screen == null);

        PauseOfficial outside = new PauseOfficial();
        outside.level = null;
        equal("pause without a world: the method is left alone",
                "{\"error\":\"no pause method found\"}", PlayerWorldHelper.openPauseMenu(outside));
        equal("pause without a world: it was not called", 0, outside.calls);
    }

    /**
     * The second run: the stand-in for the class of the pause screen is on the
     * class path, so the screen is set the way it was before the method existed.
     */
    private static void pauseByScreen() throws Exception {
        PauseOfficial official = new PauseOfficial();
        equal("with the pause screen class: the screen is set, as before",
                "{\"paused\":true,\"method\":\"setScreen(PauseScreen)\"}", PlayerWorldHelper.openPauseMenu(official));
        equal("with the pause screen class: pauseGame is not called", 0, official.calls);
        Field menu = official.screen.getClass().getField("showPauseMenu");
        equal("with the pause screen class: the menu with its buttons is asked for", true, menu.get(official.screen));

        System.out.println(failed == 0 ? "All checks passed." : failed + " check(s) failed.");
    }

    private static Object fieldOf(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static void mouse(String naming, Object mouse) throws Exception {
        for (String name : new String[]{"mouseFieldsInit", "mouseGrabbedField", "accumulatedDXField", "accumulatedDYField"}) {
            Field field = ControlModeHelper.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(null, name.equals("mouseFieldsInit") ? Boolean.FALSE : null);
        }
        Method init = ControlModeHelper.class.getDeclaredMethod("initMouseFields", Object.class);
        init.setAccessible(true);
        init.invoke(null, mouse);

        Object grabbed = fieldOf(ControlModeHelper.class, "mouseGrabbedField");
        Object dx = fieldOf(ControlModeHelper.class, "accumulatedDXField");
        Object dy = fieldOf(ControlModeHelper.class, "accumulatedDYField");
        equal(naming + ": the grabbed flag is found by its name", true,
                grabbed != null && ((Field) grabbed).getBoolean(mouse));
        equal(naming + ": the x movement is found by its name", 1.5, dx == null ? null : ((Field) dx).getDouble(mouse));
        equal(naming + ": the y movement is found by its name", 2.5, dy == null ? null : ((Field) dy).getDouble(mouse));
    }

    private static void mouse() throws Exception {
        mouse("mouse, official names", new MouseOfficial());
        mouse("mouse, Forge SRG names up to 1.16.5", new MouseForge16());
        mouse("mouse, Forge SRG names from 1.17.1 on", new MouseSrg17());
        mouse("mouse, production Fabric", new MouseFabric());
    }
}
