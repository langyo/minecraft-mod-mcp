"""Generate Java source files for ALL mod projects.

Architecture: Each mod has a thin ModDevMcpMod.java that handles FML lifecycle
and event registration, then delegates to ReflectedInputHandler from mcp-common
which uses reflection to handle ALL version differences at runtime.

All mod files use ReflectedInputHandler::executeOnRenderThread for MC thread
scheduling, so NO mod file needs to import any net.minecraft.* class directly.

Exception: the top-right overlay (resume / transfer buttons) needs real
render + input hooks. Those hooks are version-specific — every generated mod
carries a small overlay block that adapts its era's render API (GL11 /
MatrixStack / GuiGraphics / DrawContext / 26.x GuiGraphicsExtractor) to
mcp-common's McpOverlayLogic + ControlModeHelper. The 1.7.x reference
implementations live in packages/mods/1.7.x (see _read_ref_source).

All version/group data comes from version_config.py — nothing is hardcoded here.
"""
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from version_config import ALL_VERSIONS, MODS_DIR, get_api_group, get_loaders
from netsec import safe_join

PKG = "xyz/langyo/minecraft/mcp/mod"
MOD_ID = "mcpmod"
CLASS = "ModDevMcpMod"
PKG_DOTTED = "xyz.langyo.minecraft.mcp.mod"


def mc_key(mc):
    """Numeric sort/compare key for MC version strings ("1.21.2" -> (1,21,2))."""
    parts = []
    for chunk in mc.split("."):
        num = ""
        for ch in chunk:
            if ch.isdigit():
                num += ch
            else:
                break
        parts.append(int(num) if num else 0)
    while len(parts) < 3:
        parts.append(0)
    return tuple(parts)


def _left_button(mc):
    """The left mouse button as a Java expression, for a lane that compares a
    button number of a loader event with it. GLFW numbers the buttons from 0.
    26.3+ read the mouse through SDL, which numbers them from 1, and
    vanilla's own table of mouse keys follows (key.mouse.left is 0 on 26.2
    and 1 on 26.4): there the lane asks the common module, which knows the
    window system in use."""
    if mc_key(mc) >= (26, 3, 0):
        return "xyz.langyo.minecraft.mcp.common.ReflectionHelper.leftMouseButton()"
    return "0"


# ============================================================
# OVERLAY BLOCK — forge family (forge + neoforge, 1.13+)
# ============================================================
# Knobs pick the era's event/draw API; the logic mirrors the 1.7.2 reference:
#  - HUD (no screen open): in control mode draw the resume button and route
#    left-clicks to ControlModeHelper.handleOverlayClick.
#  - Screens: in control mode draw resume; otherwise (world loaded) draw the
#    transfer button and route clicks to handleTransferOverlayClick.
#  - PauseScreen gets an "MCP Take Over" button (where Button.builder exists).

def _overlay_renderer_java(draw):
    """McpRenderer adapter source for the era's draw flavor."""
    if draw == "gl":
        return """    private static McpRenderer makeRenderer() {
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                net.minecraft.client.gui.Gui.drawRect(x1, y1, x2, y2, color);
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) { return 0; }
            @Override public int getStringWidth(Object font, String text) { return 0; }
        };
    }"""
    if draw == "ms":
        # 1.17-1.19.2 official mappings: GuiComponent.fill(PoseStack, ...)
        return """    private static McpRenderer makeRenderer(final Object stack) {
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                net.minecraft.client.gui.GuiComponent.fill(
                        (com.mojang.blaze3d.vertex.PoseStack) stack, x1, y1, x2, y2, color);
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) { return 0; }
            @Override public int getStringWidth(Object font, String text) { return 0; }
        };
    }"""
    if draw == "ggx":
        # 26.x hands its draw context over as GuiGraphicsExtractor.
        return """    private static McpRenderer makeRenderer(final Object graphics) {
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                ((net.minecraft.client.gui.GuiGraphicsExtractor) graphics).fill(x1, y1, x2, y2, color);
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) { return 0; }
            @Override public int getStringWidth(Object font, String text) { return 0; }
        };
    }"""
    # "gg": GuiGraphics carries fill(int x1,y1,x2,y2,color)
    return """    private static McpRenderer makeRenderer(final Object graphics) {
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                ((net.minecraft.client.gui.GuiGraphics) graphics).fill(x1, y1, x2, y2, color);
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) { return 0; }
            @Override public int getStringWidth(Object font, String text) { return 0; }
        };
    }"""


def overlay_block_forge(ns, hud, screen, tick, draw, take_over, stack_acc="getMatrixStack",
                        mouse="glfw", hud_click="poll", screen_expr="mc.screen", close_pause="",
                        bus="annotated", event_mouse=True, left_button="0"):
    """Build the overlay block for forge/neoforge 1.13+.

    ns:        "mf" (net.minecraftforge) or "neo" (net.neoforged.neoforge)
    hud:       "rgo" RenderGameOverlayEvent.Post | "gui" RenderGuiEvent.Post
               | "hud" RenderHudEvent.Post (the RenderGuiEvent name up to
               NeoForge 26.4.0.5-beta; 26.4.0.6-beta renamed it)
               | "gui_overlay" RenderGuiOverlayEvent.Post
               | "chat" CustomizeGuiOverlayEvent.Chat (Forge 1.20.6+)
    screen:    "screen" ScreenEvent.Render.Post/MouseButtonPressed/Init.Post
               | "guiscreen" legacy GuiScreenEvent names
    tick:      "forge_tick" TickEvent.ClientTickEvent | "neo_post" ClientTickEvent.Post
               | "forge_post" ClientTickEvent.Post (Forge 1.21.6+)
    draw:      "gl" | "ms" (GuiComponent.fill + PoseStack) | "gg" (GuiGraphics.fill)
               | "gge" / "ggx": draw into the context the event hands over
               (GuiGraphics on NeoForge 1.21.11, GuiGraphicsExtractor on 26.x)
    take_over: add the PauseScreen button via ScreenEvent.Init.Post
    mouse:     "glfw" (cursor query through GLFW) | "handler" (the mouse
               handler's scaled position)
    hud_click: "poll" (GLFW button state, once per HUD frame) | "input_event"
               (InputEvent.MouseButton.Pre on the loader's own event class)
    screen_expr: the open screen (mc.screen, or mc.gui.screen() from 26.2)
    close_pause: statements that close the pause menu after a transfer click,
                 carrying their own indentation and a trailing newline; they
                 land right before the return of the transfer branch. Empty
                 leaves the template untouched.
    bus:       "annotated": @SubscribeEvent handlers, the mod object registered
               on the game bus | "static": Forge 1.21.6+, one addListener call
               per handler on the event's own BUS field; the two cancellable
               handlers return a boolean instead of calling setCanceled
    left_button: the left mouse button as a Java expression. 0 where the
                 window system is GLFW; where it is SDL (26.3 on) the common
                 module's word, since SDL numbers the buttons from 1
    """
    if bus == "static":
        # The listener list below names the Forge 1.21.6+ events one by one,
        # so it only matches this one combination.
        if (ns != "mf" or hud != "chat" or screen != "screen" or tick != "forge_post"
                or hud_click != "input_event" or take_over):
            raise ValueError("bus='static' supports only the Forge 1.21.6+ overlay:"
                             " hud='chat', screen='screen', tick='forge_post',"
                             " hud_click='input_event', take_over=False")
    if tick == "forge_post" and bus != "static":
        raise ValueError("tick='forge_post' needs bus='static'")
    subscribe = ("net.minecraftforge.eventbus.api.SubscribeEvent" if ns == "mf"
                 else "net.neoforged.bus.api.SubscribeEvent")

    flush_comment = ("            // The GuiGraphics handed to ScreenEvent.Render may not be flushed\n"
                     "            // into the final frame on some NeoForge builds — gg eras draw with\n"
                     "            // their own graphics over the shared buffer source and flush\n"
                     "            // explicitly; ms eras draw immediately via a fresh PoseStack.\n")

    if draw in ("gge", "ggx"):
        # The event hands over the frame's own draw context and vanilla
        # submits it afterwards: no second graphics, nothing to flush.
        draw_pre = ""
        draw_ctx = "graphics"
        draw_post = ""
        draw_comment = ("            // The event hands over the frame's own draw context and vanilla\n"
                        "            // submits it afterwards: no second graphics, nothing to flush.\n")
    elif draw == "gg":
        draw_pre = ("            net.minecraft.client.gui.GuiGraphics g = "
                    "new net.minecraft.client.gui.GuiGraphics(\n"
                    "                    mc, mc.renderBuffers().bufferSource());\n")
        draw_ctx = "g"
        draw_post = "            g.flush();\n"
        draw_comment = flush_comment
    else:
        draw_pre = ("            com.mojang.blaze3d.vertex.PoseStack g = "
                    "new com.mojang.blaze3d.vertex.PoseStack();\n")
        draw_ctx = "g"
        draw_post = ""
        draw_comment = flush_comment

    if draw == "gl":
        renderer = _overlay_renderer_java("gl")
        render_ctx = "makeRenderer()"
        hud_arg = "Object stack"
        screen_arg = "makeRenderer()"
    elif draw == "ms":
        renderer = _overlay_renderer_java("ms")
        render_ctx = "makeRenderer(stack)"
        hud_arg = "Object stack"
        screen_arg = "makeRenderer(event.%s())" % ("getMatrixStack" if hud == "rgo" else "getPoseStack")
    elif draw in ("gge", "ggx"):
        renderer = _overlay_renderer_java("ggx" if draw == "ggx" else "gg")
        render_ctx = "makeRenderer(graphics)"
        hud_arg = "Object graphics"
        screen_arg = "event.getGuiGraphics()"
    else:
        renderer = _overlay_renderer_java("gg")
        render_ctx = "makeRenderer(graphics)"
        hud_arg = "Object graphics"
        screen_arg = "makeRenderer(event.getGuiGraphics())"

    if mouse == "handler":
        mouse_code = """    private static int[] scaledMouse(net.minecraft.client.Minecraft mc) {
        return new int[]{(int) mc.mouseHandler.getScaledXPos(mc.getWindow()),
                (int) mc.mouseHandler.getScaledYPos(mc.getWindow())};
    }"""
    else:
        mouse_code = """    private static int[] scaledMouse(net.minecraft.client.Minecraft mc) {
        long win = mc.getWindow().getWindow();
        double[] px = new double[1], py = new double[1];
        org.lwjgl.glfw.GLFW.glfwGetCursorPos(win, px, py);
        int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        int mx = (int) (px[0] * w / (double) mc.getWindow().getWidth());
        int my = (int) (py[0] * h / (double) mc.getWindow().getHeight());
        return new int[]{mx, my};
    }"""

    if hud_click == "input_event":
        poll_state = ""
        hud_poll = ""
        hud_click_code = """
    // The resume click is taken from the input event instead of being polled
    // from the GLFW button state: 26.3 reads its input through SDL, so there
    // is nothing to poll there, and one path serves every INPUT_EVENT_SCOPE build.
    private boolean hudClick() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (SCREEN_EXPR != null || !xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) return false;
            int[] m = scaledMouse(mc);
            String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleOverlayClick(m[0], m[1], mc);
            return "resume_manual".equals(r) || "system_menu".equals(r);
        } catch (Exception ignored) {}
        return false;
    }
""".replace("INPUT_EVENT_SCOPE", "1.21.5+" if ns == "neo" else "1.20.6+")
        event_pkg = "net.neoforged.neoforge" if ns == "neo" else "net.minecraftforge"
        if bus == "static":
            input_sub = """
    public boolean onInputMouseButton(EVENT_PKG.client.event.InputEvent.MouseButton.Pre event) {
        return event.getButton() == LEFT_BUTTON && event.getAction() == 1 && hudClick();
    }
""".replace("EVENT_PKG", event_pkg).replace("LEFT_BUTTON", left_button)
        else:
            input_sub = """
    @SUBSCRIBE
    public void onInputMouseButton(EVENT_PKG.client.event.InputEvent.MouseButton.Pre event) {
        if (event.getButton() == LEFT_BUTTON && event.getAction() == 1 && hudClick()) {
            event.setCanceled(true);
        }
    }
""".replace("SUBSCRIBE", subscribe).replace("EVENT_PKG", event_pkg).replace("LEFT_BUTTON", left_button)
    else:
        poll_state = "    private static boolean prevLeftDown = false;\n"
        hud_poll = """            long win = org.lwjgl.glfw.GLFW.glfwGetCurrentContext();
            boolean left = org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, 0) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
            if (left && !prevLeftDown) {
                xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleOverlayClick(m[0], m[1], mc);
            }
            prevLeftDown = left;
"""
        hud_click_code = ""
        input_sub = ""

    if tick == "neo_tick":
        tick_code = """    @SUBSCRIBE
    public void onClientTick(net.neoforged.neoforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase == net.neoforged.neoforge.event.TickEvent.Phase.END) tickOverlay();
    }""".replace("SUBSCRIBE", subscribe)
    if tick == "neo_post":

        tick_code = """    @SUBSCRIBE
    public void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        tickOverlay();
    }""".replace("SUBSCRIBE", subscribe)
    elif tick == "forge_post":
        tick_code = """    public void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent.Post event) {
        tickOverlay();
    }"""
    else:
        tick_code = """    @SUBSCRIBE
    public void onClientTick(%PKG%.event.TickEvent.ClientTickEvent event) {
        if (event.phase == %PKG%.event.TickEvent.Phase.END) tickOverlay();
    }""".replace("SUBSCRIBE", subscribe).replace("%PKG%", "net.minecraftforge" if ns == "mf" else "net.neoforged.neoforge")

    take_over_code = ""
    if take_over:
        take_over_code = """
    @SUBSCRIBE
    public void onScreenInit(ScreenEventCls.Init.Post event) {
        if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) return;
        net.minecraft.client.gui.screens.Screen s = event.getScreen();
        if (!(s instanceof net.minecraft.client.gui.screens.PauseScreen)) return;
        try {
            net.minecraft.client.gui.components.Button button = net.minecraft.client.gui.components.Button.builder(
                    net.minecraft.network.chat.Component.literal("MCP Take Over"),
                    btn -> xyz.langyo.minecraft.mcp.common.ControlModeHelper.enterMcpControlMode(
                            net.minecraft.client.Minecraft.getInstance()))
                    .bounds(s.width - 104, 44, 100, 20).build();
            for (Class<?> c = s.getClass(); c != null; c = c.getSuperclass()) {
                for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals("addRenderableWidget") && m.getParameterCount() == 1) {
                        m.setAccessible(true);
                        m.invoke(s, button);
                        return;
                    }
                }
            }
        } catch (Exception ignored) {}
    }""".replace("SUBSCRIBE", subscribe).replace("ScreenEventCls", "net.minecraftforge.client.event.ScreenEvent" if ns == "mf" else "net.neoforged.neoforge.client.event.ScreenEvent")

    screen_block = ""
    if screen == "none":
        screen_block = ""
    else:
        screen_event = "net.minecraftforge.client.event.ScreenEvent" if ns == "mf" else "net.neoforged.neoforge.client.event.ScreenEvent"
        if bus == "static":
            screen_click = """    public boolean onScreenClick(ScreenEventCls.MouseButtonPressed.Pre event) {
        return event.getButton() == LEFT_BUTTON && clickOverlay((int) event.getMouseX(), (int) event.getMouseY());
    }"""
        else:
            screen_click = """    @SUBSCRIBE
    public void onScreenClick(ScreenEventCls.MouseButtonPressed.Pre event) {
        if (event.getButton() == LEFT_BUTTON && clickOverlay((int) event.getMouseX(), (int) event.getMouseY())) {
            event.setCanceled(true);
        }
    }"""
        screen_block = """
    @SUBSCRIBE
    public void onScreenRender(ScreenEventCls.Render.Pre event) {
        RENDER_MOUSE_SRC
    }

SCREEN_CLICKTAKE_OVER""".replace("SUBSCRIBE", subscribe) \
        .replace("RENDER_MOUSE_SRC",
                 # the template line above already carries the 8-space indent
                 "renderScreenOverlay(SCREEN_ARG, event.getScreen(), (int) event.getMouseX(), (int) event.getMouseY());"
                 if event_mouse else
                 "// 26.4 dropped getMouseX/getMouseY from the render event\n"
                 "        // (alongside vanilla's extractRenderState rework); the\n"
                 "        // cursor comes off the mouse handler like everywhere else.\n"
                 "        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();\n"
                 "        renderScreenOverlay(SCREEN_ARG, event.getScreen(),\n"
                 "                (int) mc.mouseHandler.getScaledXPos(mc.getWindow()),\n"
                 "                (int) mc.mouseHandler.getScaledYPos(mc.getWindow()));") \
        .replace("ScreenEventCls", screen_event) \
        .replace("SCREEN_ARG", screen_arg) \
        .replace("SCREEN_CLICK", screen_click.replace("SUBSCRIBE", subscribe).replace("ScreenEventCls", screen_event)
                                     .replace("LEFT_BUTTON", left_button)) \
        .replace("TAKE_OVER", take_over_code)

    core = """
    // ===== top-right overlay (resume / transfer buttons) =====
POLL_STATE
    RENDERER

MOUSE_CODE

    private void tickOverlay() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            xyz.langyo.minecraft.mcp.common.ReflectionHelper.tickMouseRelease(mc);
            xyz.langyo.minecraft.mcp.common.ReflectionHelper.tickMcpControlMode(mc);
        } catch (Exception ignored) {}
    }

    private void renderHudOverlay(HUD_ARG) {
        try {
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) return;
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (SCREEN_EXPR != null || !xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) return;
            int[] m = scaledMouse(mc);
HUD_POLL            if (!xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderResumeButton(
                        RENDER_ARG, null, "",
                        mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), m[0], m[1]);
            }
        } catch (Exception ignored) {}
    }

    private void renderScreenOverlay(Object graphics, net.minecraft.client.gui.screens.Screen screen, int mx, int my) {
        try {
            if (screen == null || xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) return;
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
DRAW_COMMENT            DRAW_PRE
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderResumeButton(
                        makeRenderer(DRAW_CTX), null, "", screen.width, screen.height, mx, my);
            } else if (mc.level != null) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderTransferButton(
                        makeRenderer(DRAW_CTX), null, "", screen.width, screen.height, mx, my);
            }
            DRAW_POST
        } catch (Exception ignored) {}
    }

    private boolean clickOverlay(int mx, int my) {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) {
                String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleOverlayClick(mx, my, mc);
                return !"blocked".equals(r) && !"cooldown".equals(r) && !"not_in_control_mode".equals(r);
            }
            if (mc.level != null && SCREEN_EXPR != null) {
                String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleTransferOverlayClick(mx, my, mc);
CLOSE_PAUSE                return "transfer_to_mcp".equals(r);
            }
        } catch (Exception ignored) {}
        return false;
    }
HUD_CLICK_CODE""".replace("RENDERER", renderer).replace("HUD_ARG", hud_arg).replace("RENDER_ARG", render_ctx) \
   .replace("DRAW_COMMENT", draw_comment).replace("DRAW_PRE", draw_pre).replace("DRAW_CTX", draw_ctx).replace("DRAW_POST", draw_post) \
   .replace("POLL_STATE", poll_state).replace("MOUSE_CODE", mouse_code).replace("HUD_POLL", hud_poll) \
   .replace("HUD_CLICK_CODE", hud_click_code).replace("SCREEN_EXPR", screen_expr) \
   .replace("CLOSE_PAUSE", close_pause)
    # HUD_CLICK_CODE must be substituted before SCREEN_EXPR: the hudClick()
    # body it pastes in carries SCREEN_EXPR tokens of its own.
    if draw in ("gge", "ggx"):
        # DRAW_PRE and DRAW_POST are empty here: drop the lines that held
        # nothing but the indentation in front of those placeholders.
        core = "".join(line for line in core.splitlines(keepends=True)
                       if line.strip() or line == "\n")

    hud_cls = ("net.minecraftforge" if ns == "mf" else "net.neoforged.neoforge") + ".client.event."
    if hud == "gui_overlay":
        ev_cls = hud_cls + "RenderGuiOverlayEvent"
        hud_sub = """    @SUBSCRIBE
    public void onHudOverlay(EV_CLS.Post event) {
        renderHudOverlay(event.STACK_ACC());
    }""".replace("SUBSCRIBE", subscribe).replace("EV_CLS", ev_cls).replace("STACK_ACC", stack_acc)
    elif hud == "rgo":
        ev_cls = hud_cls + "RenderGameOverlayEvent"
        hud_sub = """    @SUBSCRIBE
    public void onHudOverlay(EV_CLS.Post event) {
        if (event.getType() != EV_CLS.ElementType.CHAT) return;
        renderHudOverlay(event.STACK_ACC());
    }""".replace("SUBSCRIBE", subscribe).replace("EV_CLS", ev_cls).replace("STACK_ACC", stack_acc)
    elif hud == "chat":
        hud_sub = """    @SUBSCRIBE
    public void onHudOverlay(net.minecraftforge.client.event.CustomizeGuiOverlayEvent.Chat event) {
        renderHudOverlay(event.getGuiGraphics());
    }""".replace("SUBSCRIBE", subscribe)
    else:
        # NeoForge 26.4 renamed its HUD events (RenderGuiEvent,
        # RenderGuiLayerEvent, CustomizeGuiOverlayEvent and
        # RegisterGuiLayersEvent all became *Hud* / *HudOverlay* names)
        # without changing their shape.
        ev_cls = hud_cls + ("RenderHudEvent" if hud == "hud" else "RenderGuiEvent")
        hud_sub = """    @SUBSCRIBE
    public void onHudOverlay(EV_CLS.Post event) {
        renderHudOverlay(event.getGuiGraphics());
    }""".replace("SUBSCRIBE", subscribe).replace("EV_CLS", ev_cls)

    subscribers = hud_sub + "\n" + screen_block + "\n" + tick_code + input_sub

    game_bus = ("net.minecraftforge.common.MinecraftForge.EVENT_BUS"
                if ns == "mf" else "net.neoforged.neoforge.common.NeoForge.EVENT_BUS")
    if bus == "static":
        # Every handler is registered on its event's own BUS field, so the
        # handler methods carry no annotation.
        subscribers = re.sub(r"(?m)^ +@\S*SubscribeEvent\n", "", subscribers)
        client_events = "net.minecraftforge.client.event."
        listeners = [(client_events + "CustomizeGuiOverlayEvent.Chat", "onHudOverlay")]
        if screen != "none":
            listeners.append((client_events + "ScreenEvent.Render.Pre", "onScreenRender"))
            listeners.append((client_events + "ScreenEvent.MouseButtonPressed.Pre", "onScreenClick"))
        listeners.append(("net.minecraftforge.event.TickEvent.ClientTickEvent.Post", "onClientTick"))
        if hud_click == "input_event":
            listeners.append((client_events + "InputEvent.MouseButton.Pre", "onInputMouseButton"))
        register_code = ("\n" + " " * 8).join(
            "        %s.BUS.addListener(this::%s);" % (event, handler) for event, handler in listeners)
    else:
        register_code = "        %s.register(this);" % game_bus

    return core + "\n" + subscribers + "\n", register_code


# ============================================================
# FORGE MOD TEMPLATES (event registration only)
# ============================================================

def forge_mod_legacy(mc):
    k = mc_key(mc)
    # The pinned MCP snapshots renamed theWorld -> world at 1.11
    # (snapshot_20170111) and fontRendererObj -> fontRenderer at 1.12;
    # both boundaries confirmed by the CI JDK 8 build lane.
    font = "fontRenderer" if k >= (1, 12, 0) else "fontRendererObj"
    world = "world" if k >= (1, 11, 0) else "theWorld"
    # Forge's client events exposed plain public fields up to the 1.8.x
    # branches; accessors (getType()/getGui()/getButton()/isButtonstate())
    # first appear in the 1.9.4-era branches (verified on GitHub).
    ev_type = "getType()" if k >= (1, 9, 4) else "type"
    ev_gui = "getGui()" if k >= (1, 9, 4) else "gui"
    ev_button = "getButton()" if k >= (1, 9, 4) else "button"
    ev_bstate = "isButtonstate()" if k >= (1, 9, 4) else "buttonstate"
    # ScaledResolution took (mc, w, h) in 1.8 exactly; from 1.8.8 on it is
    # ScaledResolution(mc) (verified against GuiIngameForge per branch).
    sr_ctor = ("new ScaledResolution(mc)" if k >= (1, 8, 8)
               else "new ScaledResolution(mc, mc.displayWidth, mc.displayHeight)")
    t = """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.MouseHelper;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

@Mod(modid = "mcpmod", name = "ModDev MCP")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;
    volatile String debugUrl = null;
    private static boolean prevMouseButton0 = false;
    private static boolean waitingForRelease = false;

    @Mod.Instance("mcpmod")
    public static ModDevMcpMod instance;

    private static McpRenderer wrapRenderer(final Minecraft mc) {
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                net.minecraft.client.gui.Gui.drawRect(x1, y1, x2, y2, color);
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) {
                if (shadow) {
                    return mc.__FONT__.drawStringWithShadow(text, x, y, color);
                } else {
                    return mc.__FONT__.drawString(text, x, y, color);
                }
            }
            @Override public int getStringWidth(Object font, String text) {
                return mc.__FONT__.getStringWidth(text);
            }
        };
    }

    private static int getMouseX(Minecraft mc) {
        ScaledResolution sr = __SRCTOR__;
        return Mouse.getX() * sr.getScaledWidth() / mc.displayWidth;
    }

    private static int getMouseY(Minecraft mc) {
        ScaledResolution sr = __SRCTOR__;
        return sr.getScaledHeight() - Mouse.getY() * sr.getScaledHeight() / mc.displayHeight - 1;
    }

    private static boolean isPauseMenu(GuiScreen screen) {
        return screen instanceof GuiIngameMenu;
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        INSTANCE = this;
        // While control mode lasts, NoGrabMouseHelper below stands in for
        // vanilla's mouse helper. The common code puts vanilla's own back on
        // the way out of control mode, before it hands the mouse to the
        // player: the handover goes through vanilla's helper.
        ReflectionHelper.setVanillaMouseRestore(ModDevMcpMod::restoreOriginalMouseHelper);

        new Thread(() -> {
            try {
                Thread.sleep(5000);
                try { Object mc = ReflectionHelper.getMinecraftInstance(); if (mc != null) ReflectionHelper.setMinecraftInstance(mc); } catch (Exception ignored) {}
                ReflectedInputHandler handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
                int port = McpConfig.getServerPort();
                httpServer = new McpHttpServer(handler, port);
                httpServer.start();
                debugUrl = "http://127.0.0.1:" + port + "/debug";
                System.out.println("[MCP-MOD] Debug page: " + debugUrl);
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            } catch (Error e) {
                System.err.println("[MCP-MOD] HTTP server error: " + e.getMessage());
            }
        }, "MCP-HTTP").start();

        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onGuiInitPre(GuiScreenEvent.InitGuiEvent.Pre event) {
        if (ReflectionHelper.isMcpControlMode() && McpConfig.isPauseMenuSuppressionEnabled() && isPauseMenu(event.__EVGUI__)) {
            event.setCanceled(true);
            ReflectionHelper.notePauseMenuSuppressed();
            try { Minecraft.getMinecraft().currentScreen = null; } catch (Exception ignored) {}
        }
    }

    private static MouseHelper originalMouseHelper;
    private static NoGrabMouseHelper noGrabMouseHelper;
    private static boolean noGrabInstalled = false;

    private static class NoGrabMouseHelper extends MouseHelper {
        @Override
        public void grabMouseCursor() {}
        @Override
        public void ungrabMouseCursor() {}
        @Override
        public void mouseXYChange() {
            deltaX = 0;
            deltaY = 0;
        }
    }

    private static void installNoGrabMouseHelper() {
        if (noGrabInstalled) return;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.mouseHelper != null && !(mc.mouseHelper instanceof NoGrabMouseHelper)) {
                originalMouseHelper = mc.mouseHelper;
                if (noGrabMouseHelper == null) noGrabMouseHelper = new NoGrabMouseHelper();
                mc.mouseHelper = noGrabMouseHelper;
            }
            if (Mouse.isGrabbed()) {
                Mouse.setGrabbed(false);
            }
            noGrabInstalled = true;
        } catch (Exception e) {
            System.err.println("[MCP-MOD] installNoGrab error: " + e.getMessage());
        }
    }

    private static void restoreOriginalMouseHelper() {
        if (!noGrabInstalled) return;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (originalMouseHelper != null) {
                mc.mouseHelper = originalMouseHelper;
                originalMouseHelper = null;
            }
            noGrabInstalled = false;
            prevMouseButton0 = true;
            waitingForRelease = true;
        } catch (Exception e) {
            System.err.println("[MCP-MOD] restoreMouse error: " + e.getMessage());
        }
    }

    @SubscribeEvent
    public void onRenderOverlay(RenderGameOverlayEvent.Post event) {
        if (event.__EVTYPE__ != RenderGameOverlayEvent.ElementType.CHAT) return;
        if (debugUrl == null && !ReflectionHelper.isMouseReleaseActive() && !ReflectionHelper.isMcpControlMode()) return;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            ReflectionHelper.tickMouseRelease(mc);
            ReflectionHelper.tickMcpControlMode(mc);

            if (mc.currentScreen == null) {
                if (!ReflectionHelper.isScreenshotInProgress()) {
                    ReflectionHelper.cacheFrameFromRenderThread(mc);
                }

                if (ReflectionHelper.isMcpControlMode() && !ReflectionHelper.isScreenshotInProgress()) {
                    ScaledResolution sr = __SRCTOR__;
                    int w = sr.getScaledWidth();
                    int h = sr.getScaledHeight();
                    int mx = getMouseX(mc);
                    int my = getMouseY(mc);
                    boolean mouse0 = Mouse.isButtonDown(0);
                    if (mouse0 && !prevMouseButton0) {
                        ReflectionHelper.handleOverlayClick(mx, my, mc);
                    }
                    prevMouseButton0 = mouse0;
                    McpOverlayLogic.renderResumeButton(wrapRenderer(mc), mc.__FONT__, net.minecraft.client.resources.I18n.format("mcpmod.control.resume"), w, h, mx, my);
                    // Restore GL state: leaving GL_SCISSOR_TEST enabled leaks into the rest of the frame (issue #76 B8)
                    GL11.glDisable(GL11.GL_SCISSOR_TEST);
                }
            }
        } catch (Exception ignored) {}
    }

    @SubscribeEvent
    public void onDrawScreen(GuiScreenEvent.DrawScreenEvent.Post event) {
        if (ReflectionHelper.isScreenshotInProgress()) return;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            GuiScreen screen = event.__EVGUI__;
            ScaledResolution sr = __SRCTOR__;
            int w = sr.getScaledWidth();
            int h = sr.getScaledHeight();
            if (httpServer != null) {
                int port = httpServer.getPort();
                String portText = "MCP Port at " + port;
                int y = h - 12 - mc.__FONT__.FONT_HEIGHT * 2;
                mc.__FONT__.drawStringWithShadow(portText, 2, y, 0xFFCCCCCC);
            }
            int mx = getMouseX(mc);
            int my = getMouseY(mc);

            if (ReflectionHelper.isMcpControlMode()) {
                GL11.glScissor(0, 0, mc.displayWidth, mc.displayHeight);
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
                ReflectionHelper.cacheFrameFromRenderThread(mc);
                McpOverlayLogic.renderResumeButton(wrapRenderer(mc), mc.__FONT__, net.minecraft.client.resources.I18n.format("mcpmod.control.resume"), w, h, mx, my);
            } else if (mc.__WORLD__ != null && screen != null) {
                GL11.glScissor(0, 0, mc.displayWidth, mc.displayHeight);
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
                McpOverlayLogic.renderTransferButton(wrapRenderer(mc), mc.__FONT__, "", w, h, mx, my);
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
            }
        } catch (Exception ignored) {}
    }

    @SubscribeEvent
    public void onMouseInput(MouseEvent event) {
        if (event.__EVBUTTON__ != 0 || !event.__EVBSTATE__) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen == null) return;
        int mx = getMouseX(mc);
        int my = getMouseY(mc);
        if (ReflectionHelper.isMcpControlMode()) {
            String result = ReflectionHelper.handleOverlayClick(mx, my, mc);
            if (!"blocked".equals(result) && !"cooldown".equals(result) && !"not_in_control_mode".equals(result)) {
                event.setCanceled(true);
            }
        } else if (mc.__WORLD__ != null) {
            String result = ReflectionHelper.handleTransferOverlayClick(mx, my, mc);
            if ("transfer_to_mcp".equals(result)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (INSTANCE == null) return;

        if (ReflectionHelper.isMcpControlMode()) {
            if (event.phase == TickEvent.Phase.START) {
                installNoGrabMouseHelper();
            } else {
                Minecraft mc = Minecraft.getMinecraft();
                ReflectionHelper.tickMouseRelease(mc);
                ReflectionHelper.tickMcpControlMode(mc);
                ReflectionHelper.tickVideoCapture(mc);
            }
            return;
        }

        if (event.phase == TickEvent.Phase.START) {
            restoreOriginalMouseHelper();
            if (waitingForRelease) {
                // The click that ended control mode must not reach the game
                // behind the overlay: its events are dropped until the button
                // is up. The cursor is left alone. The game holds it only by
                // the player's own doing - the handover an exit made when the
                // player asked for it on the overlay, or the player's next
                // click in the game window - and never because an exit
                // grabbed it: that warped the cursor of someone working in
                // another window into the game and confined it there.
                while (Mouse.next()) {}
                if (!Mouse.isButtonDown(0)) waitingForRelease = false;
            }
        }

        if (event.phase != TickEvent.Phase.END) return;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            ReflectionHelper.tickMouseRelease(mc);
            ReflectionHelper.tickMcpControlMode(mc);
            ReflectionHelper.tickVideoCapture(mc);
        } catch (Exception ignored) {}
    }
}
"""
    return (t
            .replace("__FONT__", font)
            .replace("__WORLD__", world)
            .replace("__EVTYPE__", ev_type)
            .replace("__EVGUI__", ev_gui)
            .replace("__EVBUTTON__", ev_button)
            .replace("__EVBSTATE__", ev_bstate)
            .replace("__SRCTOR__", sr_ctor))



def _close_pause_block():
    """Close the pause menu after a transfer click on 26.2+, where the common
    transfer helper cannot reach the screen setter that moved to the gui."""
    return """                if ("transfer_to_mcp".equals(r)
                        && mc.gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
                    mc.gui.setScreen(null);
                }
"""


def _forge_modern_body(mc, loader):
    """Overlay block + register statement for forge/neoforge 1.17+ templates.

    1.13.2-1.16.5 keep the plain lifecycle templates for now: their Forge
    event surface (GuiScreenEvent/AbstractGui mappings) needs its own verified
    pass — emitting official-mappings code there would not compile.
    """
    k = mc_key(mc)
    nf = loader == "neoforge"
    if nf:
        ns = "mf" if mc == "1.20.1" else "neo"
    else:
        ns = "mf"

    if nf and k >= (1, 21, 5):
        # NeoForge 21.5+ renamed the Window accessors, 1.21.6 reworked
        # GuiGraphics (no buffer source to flush) and 26.1 replaced it with
        # GuiGraphicsExtractor; 26.2 moved the screen into the gui and 26.3
        # reads input through SDL. The overlay takes the mouse from the
        # handler and draws into the context the event hands over.
        draw = "ggx" if k >= (26, 1, 0) else "gge"
        screen_expr = "mc.gui.screen()" if k >= (26, 2, 0) else "mc.screen"
        # 26.4 renamed RenderGuiEvent to RenderHudEvent.
        hud = "hud" if k >= (26, 4, 0) else "gui"
        block, register = overlay_block_forge("neo", hud, "screen", "neo_post", draw, False,
                                              mouse="handler",
                                              hud_click="input_event", screen_expr=screen_expr,
                                              close_pause=_close_pause_block() if k >= (26, 2, 0) else "",
                                              # 26.4: ScreenEvent.Render.Pre no longer
                                              # carries getMouseX/getMouseY.
                                              event_mouse=k < (26, 4, 0),
                                              left_button=_left_button(mc))
        return block, register

    if not nf and k >= (1, 20, 6):
        # Forge dropped RenderGuiEvent in 1.20.5 for CustomizeGuiOverlayEvent
        # and moved to per-event BUS fields in 1.21.6; the 26.x draw context
        # and gui-held screen are the same as on NeoForge.
        bus = "static" if k >= (1, 21, 6) else "annotated"
        block, register = overlay_block_forge("mf", "chat", "screen",
                                              "forge_post" if bus == "static" else "forge_tick",
                                              "ggx" if k >= (26, 1, 0) else "gge", False,
                                              mouse="glfw" if k < (1, 21, 5) else "handler",
                                              hud_click="input_event",
                                              screen_expr="mc.gui.screen()" if k >= (26, 2, 0) else "mc.screen",
                                              close_pause=_close_pause_block() if k >= (26, 2, 0) else "",
                                              bus=bus,
                                              event_mouse=k < (26, 4, 0),
                                              left_button=_left_button(mc))
        return block, register

    # Era selection for the HUD event + draw flavor. GuiGraphics only exists
    # from forge 1.20.1 / neoforge 1.20.4 — older eras draw with
    # GuiComponent.fill over a PoseStack taken from the event.
    if k <= (1, 16, 99):
        return "", ""   # legacy mappings eras: overlay block not emitted yet
    if k <= (1, 19, 99):
        # 1.17.1-1.19.4: 1.17.x is HUD-only (no ScreenEvent.Render yet);
        # 1.19.x carries the full screen hooks over a PoseStack.
        hud, draw, take_over = "gui_overlay" if k >= (1, 19, 0) else "rgo", "ms", False
        screen = "none" if k <= (1, 18, 99) else "screen"
        stack_acc = "getPoseStack" if k >= (1, 19, 0) else "getMatrixStack"
    else:
        hud, draw, take_over = "gui", "gg", True
        screen = "screen"
        stack_acc = "getGuiGraphics"
    if k <= (1, 16, 99):
        stack_acc = "getMatrixStack"

    if nf and mc == "1.20.1":
        tick = "forge_tick"
    elif nf and mc == "1.20.4":
        tick = "neo_tick"
    elif nf:
        tick = "neo_post"
    else:
        tick = "forge_tick"

    block, register = overlay_block_forge(ns, hud, screen, tick, draw, take_over, stack_acc)
    return block, register


def _forge_lifecycle_body(mc, setup_method_name, event_type, event_bus_line):
    return ""


def forge_mod_fg3(mc, loader="forge"):
    if mc == "1.13.2":
        block, register = _forge_modern_body(mc, loader)
        return """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.minecraftforge.fml.common.Mod;

@Mod("mcpmod")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;

    public ModDevMcpMod() {
        INSTANCE = this;
        ReflectedInputHandler handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
        int port = McpConfig.getServerPort();
        httpServer = new McpHttpServer(handler, port);
        new Thread(() -> {
            try {
                Thread.sleep(5000);
                httpServer.start();
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            }
        }, "MCP-HTTP").start();
        %s
    }
%s}
""" % (register, block)
    block, register = _forge_modern_body(mc, loader)
    return """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod("mcpmod")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;

    public ModDevMcpMod() {
        INSTANCE = this;
        net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus().addListener(this::setup);
%s
    }

    private void setup(final FMLCommonSetupEvent event) {
        ReflectedInputHandler handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
        int port = McpConfig.getServerPort();
        httpServer = new McpHttpServer(handler, port);
        new Thread(() -> {
            try {
                Thread.sleep(5000);
                httpServer.start();
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            }
        }, "MCP-HTTP").start();
    }
%s}
""" % (("        " + register), block)


def forge_mod_fg4(mc, loader="forge"):
    block, register = _forge_modern_body(mc, loader)
    return """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod("mcpmod")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;

    public ModDevMcpMod() {
        INSTANCE = this;
        net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus().addListener(this::setup);
%s
    }

    private void setup(final FMLCommonSetupEvent event) {
        ReflectedInputHandler handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
        int port = McpConfig.getServerPort();
        httpServer = new McpHttpServer(handler, port);
        new Thread(() -> {
            try {
                Thread.sleep(5000);
                httpServer.start();
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            }
        }, "MCP-HTTP").start();
    }
%s}
""" % (("        " + register), block)


def forge_mod_fg5(mc, loader="forge"):
    return forge_mod_fg4(mc, loader)


def forge_mod_fg6(mc, loader="forge"):
    return forge_mod_fg4(mc, loader)


def forge_mod_fg7(mc, loader="forge"):
    block, register = _forge_modern_body(mc, loader)
    return """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod("mcpmod")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;

    public ModDevMcpMod(FMLJavaModLoadingContext context) {
        INSTANCE = this;
        context.getModEventBus().addListener(this::commonSetup);
%s
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        ReflectedInputHandler handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
        int port = McpConfig.getServerPort();
        httpServer = new McpHttpServer(handler, port);
        new Thread(() -> {
            try {
                Thread.sleep(5000);
                httpServer.start();
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            }
        }, "MCP-HTTP").start();
    }
%s}
""" % (("        " + register), block)


def forge_mod_mc26(mc, loader="forge"):
    block, register = _forge_modern_body(mc, loader)
    return """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.minecraftforge.fml.common.Mod;

@Mod("mcpmod")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;

    public ModDevMcpMod() {
        INSTANCE = this;
        new Thread(() -> {
            try {
                Thread.sleep(5000);
                try { Object mc = ReflectionHelper.getMinecraftInstance(); if (mc != null) ReflectionHelper.setMinecraftInstance(mc); } catch (Exception ignored) {}
                ReflectedInputHandler handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
                int port = McpConfig.getServerPort();
                httpServer = new McpHttpServer(handler, port);
                httpServer.start();
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            }
        }, "MCP-HTTP").start();
%s
    }
%s}
""" % (("        " + register), block)


# ============================================================
# NEOFORGE MOD TEMPLATES
# ============================================================

def neoforge_mod_1201(mc):
    block, register = _forge_modern_body(mc, "neoforge")
    return """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod("mcpmod")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;

    public ModDevMcpMod(IEventBus modBus) {
        INSTANCE = this;
        modBus.addListener(this::commonSetup);
%s
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        ReflectedInputHandler handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
        int port = McpConfig.getServerPort();
        httpServer = new McpHttpServer(handler, port);
        new Thread(() -> {
            try {
                Thread.sleep(5000);
                httpServer.start();
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            }
        }, "MCP-HTTP").start();
    }
%s}
""" % (("        " + register), block)


def neoforge_mod_1204(mc):
    block, register = _forge_modern_body(mc, "neoforge")
    return """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod("mcpmod")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;

    public ModDevMcpMod(IEventBus modBus) {
        INSTANCE = this;
        modBus.addListener(this::commonSetup);
%s
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        ReflectedInputHandler handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
        int port = McpConfig.getServerPort();
        httpServer = new McpHttpServer(handler, port);
        new Thread(() -> {
            try {
                Thread.sleep(5000);
                httpServer.start();
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            }
        }, "MCP-HTTP").start();
    }
%s}
""" % (("        " + register), block)


def neoforge_mod(mc):
    block, register = _forge_modern_body(mc, "neoforge")
    return """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod("mcpmod")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;

    public ModDevMcpMod(IEventBus modBus) {
        INSTANCE = this;
        modBus.addListener(this::commonSetup);
%s
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        ReflectedInputHandler handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
        int port = McpConfig.getServerPort();
        httpServer = new McpHttpServer(handler, port);
        new Thread(() -> {
            try {
                Thread.sleep(5000);
                try { Object mc = ReflectionHelper.getMinecraftInstance(); if (mc != null) ReflectionHelper.setMinecraftInstance(mc); } catch (Exception ignored) {}
                httpServer.start();
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            }
        }, "MCP-HTTP").start();
    }
%s}
""" % (("        " + register), block)


# ============================================================
# FABRIC MOD TEMPLATE
# ============================================================
# Every era declares the full callback surface (all historical mixin shapes
# coexist via overloads), while only the era's drawing core differs:
#   gl14  — 1.14.x fixed-function GL11 quads
#   ms15  — 1.15.x DrawableHelper.fill(Matrix4f, ...)
#   ms    — 1.16-1.19.4 DrawableHelper.fill(MatrixStack, ...) (static)
#   dc    — 1.20-1.21.x + 26.1 DrawContext.fill(...)
#   ggx   — 26.2 GuiGraphicsExtractor (official names, unobfuscated era)

def _fabric_draw_core(mc):
    k = mc_key(mc)
    if k <= (1, 14, 99):
        return "gl14"
    if k <= (1, 15, 99):
        return "ms15"
    if k < (1, 20, 0):
        return "ms"
    if k < (26, 2, 0):
        return "dc"
    return "ggx"


def _fabric_renderer_java(mc, core):
    if core == "gl14":
        return """    private McpRenderer makeRenderer(Object ctx) {
        // The icon has anti-aliased edges: blend for the draw (the way
        // DrawableHelper.fill does) and hand the frame back the blend and
        // texture state it had. The color goes through GlStateManager so its
        // color cache keeps matching the GL state: vanilla skips a color4f
        // call that equals the cached one.
        final boolean blend = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        final boolean texture = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                float a = ((color >> 24) & 0xFF) / 255f, r = ((color >> 16) & 0xFF) / 255f,
                      g = ((color >> 8) & 0xFF) / 255f, b = (color & 0xFF) / 255f;
                com.mojang.blaze3d.platform.GlStateManager.enableBlend();
                com.mojang.blaze3d.platform.GlStateManager.blendFuncSeparate(
                        com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                        com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                        com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                        com.mojang.blaze3d.platform.GlStateManager.DestFactor.ZERO);
                org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
                org.lwjgl.opengl.GL11.glBegin(org.lwjgl.opengl.GL11.GL_QUADS);
                com.mojang.blaze3d.platform.GlStateManager.color4f(r, g, b, a);
                org.lwjgl.opengl.GL11.glVertex2f(x1, y1);
                org.lwjgl.opengl.GL11.glVertex2f(x1, y2);
                org.lwjgl.opengl.GL11.glVertex2f(x2, y2);
                org.lwjgl.opengl.GL11.glVertex2f(x2, y1);
                org.lwjgl.opengl.GL11.glEnd();
                if (texture) org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
                if (!blend) com.mojang.blaze3d.platform.GlStateManager.disableBlend();
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) { return 0; }
            @Override public int getStringWidth(Object font, String text) { return 0; }
        };
    }"""
    if core == "ms15":
        # 1.15 fill takes the matrix itself; yarn names the entry's matrix
        # accessor getModel (getPositionMatrix from 1.16 on).
        return """    private McpRenderer makeRenderer(Object ctx) {
        final net.minecraft.client.util.math.MatrixStack stack =
                (ctx instanceof net.minecraft.client.util.math.MatrixStack)
                        ? (net.minecraft.client.util.math.MatrixStack) ctx
                        : new net.minecraft.client.util.math.MatrixStack();
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                net.minecraft.client.gui.DrawableHelper.fill(
                        stack.peek().getModel(), x1, y1, x2, y2, color);
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) { return 0; }
            @Override public int getStringWidth(Object font, String text) { return 0; }
        };
    }"""
    if core == "ms":
        return """    private McpRenderer makeRenderer(Object ctx) {
        final net.minecraft.client.util.math.MatrixStack stack =
                (ctx instanceof net.minecraft.client.util.math.MatrixStack)
                        ? (net.minecraft.client.util.math.MatrixStack) ctx
                        : new net.minecraft.client.util.math.MatrixStack();
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                net.minecraft.client.gui.DrawableHelper.fill(stack, x1, y1, x2, y2, color);
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) { return 0; }
            @Override public int getStringWidth(Object font, String text) { return 0; }
        };
    }"""
    # dc / ggx: the context carries fill(int,int,int,int,int)
    ctx_type = ("net.minecraft.client.gui.GuiGraphicsExtractor" if core == "ggx"
                else "net.minecraft.client.gui.DrawContext")
    return """    private McpRenderer makeRenderer(Object ctx) {
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                if (ctx instanceof CTX_TYPE) {
                    ((CTX_TYPE) ctx).fill(x1, y1, x2, y2, color);
                }
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) { return 0; }
            @Override public int getStringWidth(Object font, String text) { return 0; }
        };
    }""".replace("CTX_TYPE", ctx_type)


def fabric_mod(mc):
    core = _fabric_draw_core(mc)
    k = mc_key(mc)
    # MC 26.x ships unobfuscated: official names at runtime for every loader.
    official = k >= (26, 2, 0)
    renderer = _fabric_renderer_java(mc, core)

    mc_inst = "net.minecraft.client.Minecraft.getInstance()" if official \
        else "net.minecraft.client.MinecraftClient.getInstance()"
    # MC 26.2 renamed the accessors this block needs (official mappings):
    # world->level, currentScreen->screen, mouse->mouseHandler (scaled accessors),
    # Window.getScaledWidth->getGuiScaledWidth.
    if official:
        mouse_x = "mc.mouseHandler.getScaledXPos(mc.getWindow())"
        mouse_y = "mc.mouseHandler.getScaledYPos(mc.getWindow())"
        scaled_w = "mc.getWindow().getGuiScaledWidth()"
        scaled_h = "mc.getWindow().getGuiScaledHeight()"
        world_field = "mc.level"
        screen_field = "mc.gui.screen()"
    elif k <= (1, 14, 99):
        # 1.14.x yarn has no MinecraftClient.getWindow(): the window is the
        # public field.
        mouse_x = "mc.mouse.getX() * mc.window.getScaledWidth() / mc.window.getWidth()"
        mouse_y = "mc.mouse.getY() * mc.window.getScaledHeight() / mc.window.getHeight()"
        scaled_w = "mc.window.getScaledWidth()"
        scaled_h = "mc.window.getScaledHeight()"
        world_field = "mc.world"
        screen_field = "mc.currentScreen"
    else:
        # yarn's Mouse.getX()/getY() are window pixels on every era up to
        # 1.21.x: scale them the way the era's click mixin does.
        mouse_x = "mc.mouse.getX() * mc.getWindow().getScaledWidth() / (double) mc.getWindow().getWidth()"
        mouse_y = "mc.mouse.getY() * mc.getWindow().getScaledHeight() / (double) mc.getWindow().getHeight()"
        scaled_w = "mc.getWindow().getScaledWidth()"
        scaled_h = "mc.getWindow().getScaledHeight()"
        world_field = "mc.world"
        screen_field = "mc.currentScreen"

    # gl14 and ms15 build their own transform, so the 1.14.x-1.15.x mixins may
    # hand over the screen without a context object.
    ctx_guard = "screen == null" if core in ("gl14", "ms15") else "ctx == null || screen == null"

    # The common transfer helper closes the pause menu only through the
    # displayGuiScreen / setScreen / func_147108_a names. Before 26.2 production
    # Fabric runs intermediary names, where none of them resolves and the bridge
    # cannot find a screen reflectively to close later, so the entry closes the
    # menu it was clicked on itself, on every era. yarn names the pause menu
    # PauseScreen in 1.14.2 and GameMenuScreen from 1.14.3 to 1.21.x (the class
    # each version's mixin cancels); 26.2+ runs official names.
    if k <= (1, 14, 2):
        pause_screen = "net.minecraft.client.gui.screen.PauseScreen"
    elif official:
        pause_screen = "net.minecraft.client.gui.screens.PauseScreen"
    else:
        pause_screen = "net.minecraft.client.gui.screen.GameMenuScreen"
    # MinecraftClient.openScreen(Screen) is setScreen(Screen) from 1.17 on, and
    # 26.2 moved it from Minecraft to Minecraft.gui.
    if official:
        close_call = "mc.gui.setScreen(null)"
    elif k >= (1, 17, 0):
        close_call = "mc.setScreen(null)"
    else:
        close_call = "mc.openScreen(null)"
    close_pause = """                if ("transfer_to_mcp".equals(r)
                        && SCREEN_FIELD instanceof PAUSE_SCREEN) {
                    CLOSE_CALL;
                }
""".replace("PAUSE_SCREEN", pause_screen).replace("CLOSE_CALL", close_call)

    overlay = """
    // ===== top-right overlay (resume / transfer buttons) =====
    RENDERER

    private static double[] scaledMouse(Object mcObj) {
        MC_TYPE mc = MC_INST;
        double mx = MOUSE_X;
        double my = MOUSE_Y;
        int w = SCALED_W;
        int h = SCALED_H;
        return new double[]{mx, my, w, h};
    }

    private void renderHudOverlay(Object ctx) {
        try {
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) return;
            MC_TYPE mc = MC_INST;
            if (SCREEN_FIELD != null || !xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) return;
            double[] m = scaledMouse(mc);
            xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderResumeButton(
                    makeRenderer(ctx), null, "", (int) m[2], (int) m[3], (int) m[0], (int) m[1]);
        } catch (Exception ignored) {}
    }

    private void renderScreenOverlay(Object ctx, Object screen, int mx, int my) {
        try {
            if (CTX_GUARD || xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) return;
            MC_TYPE mc = MC_INST;
            int sw = ((SCREEN_FQCN) screen).width;
            int sh = ((SCREEN_FQCN) screen).height;
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderResumeButton(
                        makeRenderer(ctx), null, "", sw, sh, mx, my);
            } else if (WORLD_FIELD != null) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderTransferButton(
                        makeRenderer(ctx), null, "", sw, sh, mx, my);
            }
        } catch (Exception ignored) {}
    }

    private boolean clickOverlay(Object mcObj, double mx, double my, int button) {
        try {
            if (button != LEFT_BUTTON) return false;
            MC_TYPE mc = MC_INST;
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) {
                String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleOverlayClick((int) mx, (int) my, mc);
                return !"blocked".equals(r) && !"cooldown".equals(r) && !"not_in_control_mode".equals(r);
            }
            if (WORLD_FIELD != null && SCREEN_FIELD != null) {
                String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleTransferOverlayClick((int) mx, (int) my, mc);
CLOSE_PAUSE                return "transfer_to_mcp".equals(r);
            }
        } catch (Exception ignored) {}
        return false;
    }
""".replace("MC_TYPE", "net.minecraft.client.Minecraft" if official else "net.minecraft.client.MinecraftClient") \
   .replace("SCREEN_FQCN", "net.minecraft.client.gui.screens.Screen" if official else "net.minecraft.client.gui.screen.Screen") \
   .replace("MC_INST", mc_inst).replace("RENDERER", renderer).replace("CTX_GUARD", ctx_guard) \
   .replace("CLOSE_PAUSE", close_pause) \
   .replace("MOUSE_X", mouse_x).replace("MOUSE_Y", mouse_y) \
   .replace("SCALED_W", scaled_w).replace("SCALED_H", scaled_h) \
   .replace("WORLD_FIELD", world_field).replace("SCREEN_FIELD", screen_field) \
   .replace("LEFT_BUTTON", _left_button(mc))

    hooks = """
    // ---- render hooks called by the version mixins / events ----
    public void onInGameHudRender(Object ctx, float tickDelta) {
        renderHudOverlay(ctx);
    }

    public void onScreenRender(Object ctx, Object screen, int mouseX, int mouseY, float tickDelta) {
        renderScreenOverlay(ctx, screen, mouseX, mouseY);
    }

    public void onScreenRender(Object screen, int mouseX, int mouseY, float tickDelta) {
        renderScreenOverlay(null, screen, mouseX, mouseY);
    }

    public boolean onMouseButtonEvent(Object mc, double mx, double my, int button) {
        return clickOverlay(mc, mx, my, button);
    }

    public boolean onMouseClicked(double mx, double my, int button) {
        return clickOverlay(null, mx, my, button);
    }
"""

    return """package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.fabricmc.api.ClientModInitializer;

public class ModDevMcpMod implements ClientModInitializer {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;
    private ReflectedInputHandler handler;

    @Override
    public void onInitializeClient() {
        INSTANCE = this;
        // CurseForge / hand-installed instances launch without
        // -Dmcp.mod.version; fall back to the version fabric.mod.json
        // carries so /api/status stops reporting "unknown" (issue #75).
        if (System.getProperty("mcp.mod.version") == null) {
            try {
                net.fabricmc.loader.api.FabricLoader.getInstance()
                    .getModContainer("mcpmod")
                    .ifPresent(c -> System.setProperty("mcp.mod.version",
                        c.getMetadata().getVersion().getFriendlyString()));
            } catch (Throwable ignored) {}
        }
        handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
        int port = McpConfig.getServerPort();
        httpServer = new McpHttpServer(handler, port);
        new Thread(() -> {
            try {
                Thread.sleep(5000);
                try { Object mc = ReflectionHelper.getMinecraftInstance(); if (mc != null) ReflectionHelper.setMinecraftInstance(mc); } catch (Exception ignored) {}
                httpServer.start();
            } catch (Exception e) {
                System.err.println("[MCP-MOD] HTTP server failed: " + e.getMessage());
            }
        }, "MCP-HTTP").start();
    }

    public void onClientTick(Object minecraft) {
        try {
            // Production Fabric runs intermediary class names, so the string
            // based Class.forName bootstrap in ReflectionCache cannot find
            // MinecraftClient there. The mixin hands us the live client
            // instance every tick; register it first (issue #75).
            if (minecraft != null) ReflectionHelper.setMinecraftInstance(minecraft);
            Object mc = ReflectionHelper.getMinecraftInstance();
            ReflectionHelper.tickMouseRelease(mc);
            ReflectionHelper.tickMcpControlMode(mc);
        } catch (Exception ignored) {}
    }
""" + overlay + hooks + "}\n"


# ============================================================
# WRITE TO PROJECTS
# ============================================================

# The description must stay a plain string: the locale-keyed object form used
# earlier is not a valid text component, so vanilla logs "Couldn't load pack
# metadata" on every version and Forge 26.1.x fails resource reload outright
# (#36, #40). pack_format must match the target version or the mod pack is
# flagged as incompatible; values from minecraft.wiki/w/w/Pack_format.
PACK_MCMETA = """{
  "pack": {
    "description": "ModDev MCP resources",
    "pack_format": __PACK_FORMAT__
  }
}
"""

# MC 26.x rejects a plain pack_format once the format exceeds 64: the mod
# pack needs min_format/max_format instead (PR #108; without them the
# failing metadata poisons the pack repository at world open). The values
# are the game's own pack_version read off each release's embedded
# version.json: min_format = pack_version.resource_major (what our pack
# declares) and max_format = pack_version.data_major (the newest format the
# game reads). Verified against the 26.1.2/26.2/26.3/26.4/26.4.1 client jars.
PACK_MCMETA_26X = """{
  "pack": {
    "description": "ModDev MCP resources",
    "min_format": __MIN_FORMAT__,
    "max_format": __MAX_FORMAT__
  }
}
"""

# mc version -> (min_format, max_format), from each client jar's embedded
# version.json ("pack_version": resource_major / data_major).
PACK_FORMAT_RANGES = {
    "26.1.2": (84, 101),
    "26.2": (88, 107),
    "26.3": (97, 121),
    "26.4": (104, 129),
    # 26.4.1 kept the formats of 26.4.
    "26.4.1": (104, 129),
}

# (min_version, max_version, resource pack_format) — inclusive ranges, in
# ascending order. mc_key("26.1.2") == (26, 1, 2), so 26.x needs its own rows.
RESOURCE_PACK_FORMATS = [
    ((1, 7, 0), (1, 8, 9), 1),
    ((1, 9, 0), (1, 10, 2), 2),
    ((1, 11, 0), (1, 12, 2), 3),
    ((1, 13, 0), (1, 14, 4), 4),
    ((1, 15, 0), (1, 16, 1), 5),
    ((1, 16, 2), (1, 16, 5), 6),
    ((1, 17, 0), (1, 17, 1), 7),
    ((1, 18, 0), (1, 18, 2), 8),
    ((1, 19, 0), (1, 19, 2), 9),
    ((1, 19, 3), (1, 19, 3), 12),
    ((1, 19, 4), (1, 19, 4), 13),
    ((1, 20, 0), (1, 20, 1), 15),
    ((1, 20, 2), (1, 20, 2), 18),
    ((1, 20, 3), (1, 20, 4), 22),
    ((1, 20, 5), (1, 20, 6), 32),
    ((1, 21, 0), (1, 21, 1), 34),
    ((1, 21, 2), (1, 21, 3), 42),
    ((1, 21, 4), (1, 21, 4), 46),
    ((1, 21, 5), (1, 21, 5), 55),
    ((1, 21, 6), (1, 21, 6), 63),
    ((1, 21, 7), (1, 21, 8), 64),
    ((1, 21, 9), (1, 21, 10), 69),
    ((1, 21, 11), (1, 21, 11), 75),
    ((26, 1, 0), (26, 1, 255), 84),
    ((26, 2, 0), (26, 2, 255), 88),
    ((26, 3, 0), (26, 3, 255), 97),
    ((26, 4, 0), (26, 4, 255), 104),
]


def _resource_pack_format(mc):
    key = mc_key(mc)
    for lo, hi, fmt in RESOURCE_PACK_FORMATS:
        if lo <= key <= hi:
            return fmt
    raise SystemExit(
        f"Unknown resource pack_format for MC {mc}; add it to RESOURCE_PACK_FORMATS "
        "in scripts/generate_sources.py (see minecraft.wiki/w/w/Pack_format)."
    )


def _pack_mcmeta(mc):
    if mc in PACK_FORMAT_RANGES:
        lo, hi = PACK_FORMAT_RANGES[mc]
        return (PACK_MCMETA_26X
                .replace("__MIN_FORMAT__", str(lo))
                .replace("__MAX_FORMAT__", str(hi)))
    return PACK_MCMETA.replace("__PACK_FORMAT__", str(_resource_pack_format(mc)))

MODS_TOML = """modLoader="javafml"
loaderVersion="[4,)"
license="MIT"

[[mods]]
modId="mcpmod"
version="0.3.0"
displayName="ModDev MCP"
description="WebSocket bridge for AI agent interaction"
authors="langyo"

[mods.description_localized]
en_us = "WebSocket bridge for AI agent interaction"
zh_cn = "\\u7528\\u4e8e AI \\u4ee3\\u7406\\u4ea4\\u4e92\\u7684 Minecraft WebSocket \\u6865\\u63a5\\u6a21\\u7ec4"
zh_tw = "\\u7528\\u65bc AI \\u4ee3\\u7406\\u4ea4\\u4e92\\u7684 Minecraft WebSocket \\u6865\\u63a5\\u6a21\\u7d44"
ja_jp = "AI\\u30a8\\u30fc\\u30b8\\u30a7\\u30f3\\u30c8\\u9023\\u643a\\u306e\\u305f\\u3081\\u306eMinecraft WebSocket\\u30d6\\u30ea\\u30c3\\u30b8MOD"
ko_kr = "AI \\uc5d0\\uc774\\uc804\\ud2b8 \\uc0c1\\ud638\\uc791\\uc6a9\\uc744 \\uc704\\ud55c Minecraft WebSocket \\ube0c\\ub9ac\\uc9c0 \\ubaa8\\ub4dc"
fr_fr = "Pont WebSocket pour l'interaction d'agents IA avec Minecraft"
es_es = "Puente WebSocket para la interacci\\u00f3n de agentes IA con Minecraft"
ru_ru = "WebSocket-\\u043c\\u043e\\u0441\\u0442 \\u0434\\u043b\\u044f \\u0432\\u0437\\u0430\\u0438\\u043c\\u043e\\u0434\\u0435\\u0439\\u0441\\u0442\\u0432\\u0438\\u044f AI-\\u0430\\u0433\\u0435\\u043d\\u0442\\u043e\\u0432 \\u0441 Minecraft"
"""

MCMOD_INFO = """[
  {
    "modid": "mcpmod",
    "name": "ModDev MCP",
    "description": "WebSocket bridge for AI agent interaction",
    "description_localized": {
      "en_us": "WebSocket bridge for AI agent interaction",
      "zh_cn": "\\u7528\\u4e8e AI \\u4ee3\\u7406\\u4ea4\\u4e92\\u7684 Minecraft WebSocket \\u6865\\u63a5\\u6a21\\u7ec4",
      "zh_tw": "\\u7528\\u65bc AI \\u4ee3\\u7406\\u4ea4\\u4e92\\u7684 Minecraft WebSocket \\u6865\\u63a5\\u6a21\\u7d44",
      "ja_jp": "AI\\u30a8\\u30fc\\u30b8\\u30a7\\u30f3\\u30c8\\u9023\\u643a\\u306e\\u305f\\u3081\\u306eMinecraft WebSocket\\u30d6\\u30ea\\u30c3\\u30b8MOD",
      "ko_kr": "AI \\uc5d0\\uc774\\uc804\\ud2b8 \\uc0c1\\ud638\\uc791\\uc6a9\\uc744 \\uc704\\ud55c Minecraft WebSocket \\ube0c\\ub9ac\\uc9c0 \\ubaa8\\ub4dc",
      "fr_fr": "Pont WebSocket pour l'interaction d'agents IA avec Minecraft",
      "es_es": "Puente WebSocket para la interacci\\u00f3n de agentes IA con Minecraft",
      "ru_ru": "WebSocket-\\u043c\\u043e\\u0441\\u0442 \\u0434\\u043b\\u044f \\u0432\\u0437\\u0430\\u0438\\u043c\\u043e\\u0434\\u0435\\u0439\\u0441\\u0442\\u0432\\u0438\\u044f AI-\\u0430\\u0433\\u0435\\u043d\\u0442\\u043e\\u0432 \\u0441 Minecraft"
    },
    "version": "0.1.1",
    "authorList": ["langyo"],
    "credits": ""
  }
]
"""

NEOFORGE_MODS_TOML = """modLoader = "javafml"
loaderVersion = "[4,)"
license = "MIT"

[[mods]]
modId = "mcpmod"
version="0.3.0"
displayName = "ModDev MCP"
description = "WebSocket bridge for AI agent interaction"
authors = "langyo"

[mods.description_localized]
en_us = "WebSocket bridge for AI agent interaction"
zh_cn = "\\u7528\\u4e8e AI \\u4ee3\\u7406\\u4ea4\\u4e92\\u7684 Minecraft WebSocket \\u6865\\u63a5\\u6a21\\u7ec4"
zh_tw = "\\u7528\\u65bc AI \\u4ee3\\u7406\\u4ea4\\u4e92\\u7684 Minecraft WebSocket \\u6865\\u63a5\\u6a21\\u7d44"
ja_jp = "AI\\u30a8\\u30fc\\u30b8\\u30a7\\u30f3\\u30c8\\u9023\\u643a\\u306e\\u305f\\u3081\\u306eMinecraft WebSocket\\u30d6\\u30ea\\u30c3\\u30b8MOD"
ko_kr = "AI \\uc5d0\\uc774\\uc804\\ud2b8 \\uc0c1\\ud638\\uc791\\uc6a9\\uc744 \\uc704\\ud55c Minecraft WebSocket \\ube0c\\ub9ac\\uc9c0 \\ubaa8\\ub4dc"
fr_fr = "Pont WebSocket pour l'interaction d'agents IA avec Minecraft"
es_es = "Puente WebSocket para la interacci\\u00f3n de agentes IA con Minecraft"
ru_ru = "WebSocket-\\u043c\\u043e\\u0441\\u0442 \\u0434\\u043b\\u044f \\u0432\\u0437\\u0430\\u0438\\u043c\\u043e\\u0434\\u0435\\u0439\\u0441\\u0442\\u0432\\u0438\\u044f AI-\\u0430\\u0433\\u0435\\u043d\\u0442\\u043e\\u0432 \\u0441 Minecraft"
"""

def write_java(path, filename, content):
    pkg_dir = safe_join(path, "src", "main", "java", PKG)
    os.makedirs(pkg_dir, exist_ok=True)
    with open(safe_join(pkg_dir, filename), "w", encoding="utf-8") as f:
        f.write(content)

def _read_ref_source(mc):
    ref = safe_join(MODS_DIR, mc, "forge", "src", "main", "java", PKG, "ModDevMcpMod.java")
    if os.path.isfile(ref):
        with open(ref, encoding="utf-8") as f:
            return f.read()
    return None


def get_forge_mod_template(mc):
    g = get_api_group(mc)
    if g == "legacy17":
        src = _read_ref_source(mc)
        if src:
            return src
    return {
        "legacy": forge_mod_legacy,
        "legacy17": forge_mod_legacy,
        "fg3": forge_mod_fg3,
        "fg4": forge_mod_fg4,
        "fg5": forge_mod_fg5,
        "fg6": forge_mod_fg6,
        "fg7": forge_mod_fg7,
        "mc26": forge_mod_mc26,
    }.get(g, forge_mod_fg6)(mc)


if __name__ == "__main__":
    total = 0
    for mc, info in ALL_VERSIONS.items():
        for loader in get_loaders(mc):
            path = safe_join(MODS_DIR, mc, loader)
            if not os.path.isdir(path):
                print(f"  SKIP (no project): {mc}/{loader}")
                continue

            if loader == "forge":
                write_java(path, "ModDevMcpMod.java", get_forge_mod_template(mc))
                g = get_api_group(mc)
                res_dir = safe_join(path, "src", "main", "resources")
                os.makedirs(res_dir, exist_ok=True)
                if g in ("fg3","fg4","fg5","fg6","fg7","mc26"):
                    meta_dir = safe_join(res_dir, "META-INF")
                    os.makedirs(meta_dir, exist_ok=True)
                    with open(safe_join(meta_dir, "mods.toml"), "w") as f:
                        f.write(MODS_TOML)
                elif g in ("legacy", "legacy17"):
                    with open(safe_join(res_dir, "mcmod.info"), "w") as f:
                        f.write(MCMOD_INFO)
                with open(safe_join(res_dir, "pack.mcmeta"), "w") as f:
                    f.write(_pack_mcmeta(mc))
                total += 1
            elif loader == "neoforge":
                nf_style = info.get("neoforge_style", "mdg")
                if nf_style == "fg6":
                    write_java(path, "ModDevMcpMod.java", neoforge_mod_1201(mc))
                elif mc == "1.20.4":
                    write_java(path, "ModDevMcpMod.java", neoforge_mod_1204(mc))
                else:
                    write_java(path, "ModDevMcpMod.java", neoforge_mod(mc))
                res_dir = safe_join(path, "src", "main", "resources")
                meta_dir = safe_join(res_dir, "META-INF")
                os.makedirs(meta_dir, exist_ok=True)
                with open(safe_join(meta_dir, "neoforge.mods.toml"), "w") as f:
                    f.write(NEOFORGE_MODS_TOML)
                with open(safe_join(res_dir, "pack.mcmeta"), "w") as f:
                    f.write(_pack_mcmeta(mc))
                total += 1
            elif loader == "fabric":
                write_java(path, "ModDevMcpMod.java", fabric_mod(mc))
                total += 1

    print(f"Java source files written to {total} projects")
