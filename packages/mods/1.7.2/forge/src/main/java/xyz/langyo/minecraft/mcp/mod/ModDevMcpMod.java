package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MouseHelper;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

@Mod(modid = "mcpmod", name = "ModDev MCP", version="0.4.47")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;
    volatile String debugUrl = null;
    volatile boolean chatSent = false;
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
                    return mc.fontRenderer.drawStringWithShadow(text, x, y, color);
                } else {
                    return mc.fontRenderer.drawString(text, x, y, color);
                }
            }
            @Override public int getStringWidth(Object font, String text) {
                return mc.fontRenderer.getStringWidth(text);
            }
        };
    }

    private static int getMouseX(Minecraft mc) {
        ScaledResolution sr = new ScaledResolution(mc.gameSettings, mc.displayWidth, mc.displayHeight);
        return Mouse.getX() * sr.getScaledWidth() / mc.displayWidth;
    }

    private static int getMouseY(Minecraft mc) {
        ScaledResolution sr = new ScaledResolution(mc.gameSettings, mc.displayWidth, mc.displayHeight);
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
        if (ReflectionHelper.isMcpControlMode() && McpConfig.isPauseMenuSuppressionEnabled() && isPauseMenu(event.gui)) {
            event.setCanceled(true);
            ReflectionHelper.notePauseMenuSuppressed();
            try { Minecraft.getMinecraft().currentScreen = null; } catch (Exception ignored) {}
        }
    }

    private static MouseHelper originalMouseHelper;
    private static NoGrabMouseHelper noGrabMouseHelper;
    private static boolean noGrabInstalled = false;

    private static class NoGrabMouseHelper extends net.minecraft.util.MouseHelper {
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
        if (event.type != RenderGameOverlayEvent.ElementType.CHAT) return;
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
                    ScaledResolution sr = new ScaledResolution(mc.gameSettings, mc.displayWidth, mc.displayHeight);
                    int w = sr.getScaledWidth();
                    int h = sr.getScaledHeight();
                    int mx = getMouseX(mc);
                    int my = getMouseY(mc);
                    boolean mouse0 = Mouse.isButtonDown(0);
                    if (mouse0 && !prevMouseButton0) {
                        ReflectionHelper.handleOverlayClick(mx, my, mc);
                    }
                    prevMouseButton0 = mouse0;
                    McpOverlayLogic.renderResumeButton(wrapRenderer(mc), mc.fontRenderer, net.minecraft.client.resources.I18n.format("mcpmod.control.resume"), w, h, mx, my);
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
            GuiScreen screen = event.gui;
            ScaledResolution sr = new ScaledResolution(mc.gameSettings, mc.displayWidth, mc.displayHeight);
            int w = sr.getScaledWidth();
            int h = sr.getScaledHeight();
            if (httpServer != null) {
                int port = httpServer.getPort();
                String portText = "MCP Port at " + port;
                int y = h - 12 - mc.fontRenderer.FONT_HEIGHT * 2;
                mc.fontRenderer.drawStringWithShadow(portText, 2, y, 0xFFCCCCCC);
            }
            int mx = getMouseX(mc);
            int my = getMouseY(mc);

            if (ReflectionHelper.isMcpControlMode()) {
                GL11.glScissor(0, 0, mc.displayWidth, mc.displayHeight);
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
                ReflectionHelper.cacheFrameFromRenderThread(mc);
                McpOverlayLogic.renderResumeButton(wrapRenderer(mc), mc.fontRenderer, net.minecraft.client.resources.I18n.format("mcpmod.control.resume"), w, h, mx, my);
            } else if (mc.theWorld != null && screen != null) {
                GL11.glScissor(0, 0, mc.displayWidth, mc.displayHeight);
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
                McpOverlayLogic.renderTransferButton(wrapRenderer(mc), mc.fontRenderer, "", w, h, mx, my);
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
            }
        } catch (Exception ignored) {}
    }

    @SubscribeEvent
    public void onMouseInput(MouseEvent event) {
        if (event.button != 0 || !event.buttonstate) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen == null) return;
        int mx = getMouseX(mc);
        int my = getMouseY(mc);
        if (ReflectionHelper.isMcpControlMode()) {
            String result = ReflectionHelper.handleOverlayClick(mx, my, mc);
            System.out.println("[MCP-DBG] guiMcpClick mx=" + mx + " my=" + my + " result=" + result);
            if (!"blocked".equals(result) && !"cooldown".equals(result) && !"not_in_control_mode".equals(result)) {
                event.setCanceled(true);
            }
        } else if (mc.theWorld != null) {
            String result = ReflectionHelper.handleTransferOverlayClick(mx, my, mc);
            System.out.println("[MCP-DBG] guiTransferClick mx=" + mx + " my=" + my + " result=" + result);
            if ("transfer_to_mcp".equals(result)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (INSTANCE == null || INSTANCE.debugUrl == null) return;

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
        if (INSTANCE.chatSent) return;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.ingameGUI == null) return;
            INSTANCE.chatSent = true;
            String url = INSTANCE.debugUrl;
            mc.ingameGUI.getChatGUI().printChatMessage(
                new ChatComponentText(EnumChatFormatting.WHITE + "[MCP] Debug page: " + url));
        } catch (Exception ignored) {}
    }
}
