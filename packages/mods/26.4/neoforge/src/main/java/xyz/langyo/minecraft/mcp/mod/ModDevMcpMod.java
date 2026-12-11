package xyz.langyo.minecraft.mcp.mod;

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
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(this);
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

    // ===== top-right overlay (resume / transfer buttons) =====

        private static McpRenderer makeRenderer(final Object graphics) {
        return new McpRenderer() {
            @Override public void fill(int x1, int y1, int x2, int y2, int color) {
                ((net.minecraft.client.gui.GuiGraphicsExtractor) graphics).fill(x1, y1, x2, y2, color);
            }
            @Override public int drawString(Object font, String text, int x, int y, int color, boolean shadow) { return 0; }
            @Override public int getStringWidth(Object font, String text) { return 0; }
        };
    }

    private static int[] scaledMouse(net.minecraft.client.Minecraft mc) {
        return new int[]{(int) mc.mouseHandler.getScaledXPos(mc.getWindow()),
                (int) mc.mouseHandler.getScaledYPos(mc.getWindow())};
    }

    private void tickOverlay() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            xyz.langyo.minecraft.mcp.common.ReflectionHelper.tickMouseRelease(mc);
            xyz.langyo.minecraft.mcp.common.ReflectionHelper.tickMcpControlMode(mc);
        } catch (Exception ignored) {}
    }

    private void renderHudOverlay(Object graphics) {
        try {
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) return;
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.gui.screen() != null || !xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) return;
            int[] m = scaledMouse(mc);
            if (!xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderResumeButton(
                        makeRenderer(graphics), null, "",
                        mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(), m[0], m[1]);
            }
        } catch (Exception ignored) {}
    }

    private void renderScreenOverlay(Object graphics, net.minecraft.client.gui.screens.Screen screen, int mx, int my) {
        try {
            if (screen == null || xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) return;
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            // The event hands over the frame's own draw context and vanilla
            // submits it afterwards: no second graphics, nothing to flush.
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderResumeButton(
                        makeRenderer(graphics), null, "", screen.width, screen.height, mx, my);
            } else if (mc.level != null) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderTransferButton(
                        makeRenderer(graphics), null, "", screen.width, screen.height, mx, my);
            }
        } catch (Exception ignored) {}
    }

    private boolean clickOverlay(int mx, int my) {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) {
                String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleOverlayClick(mx, my, mc);
                return !"blocked".equals(r) && !"cooldown".equals(r) && !"not_in_control_mode".equals(r);
            }
            if (mc.level != null && mc.gui.screen() != null) {
                String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleTransferOverlayClick(mx, my, mc);
                if ("transfer_to_mcp".equals(r)
                        && mc.gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
                    mc.gui.setScreen(null);
                }
                return "transfer_to_mcp".equals(r);
            }
        } catch (Exception ignored) {}
        return false;
    }

    // The resume click is taken from the input event instead of being polled
    // from the GLFW button state: 26.3 reads its input through SDL, so there
    // is nothing to poll there, and one path serves every 1.21.5+ build.
    private boolean hudClick() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.gui.screen() != null || !xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) return false;
            int[] m = scaledMouse(mc);
            String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleOverlayClick(m[0], m[1], mc);
            return "resume_manual".equals(r) || "system_menu".equals(r);
        } catch (Exception ignored) {}
        return false;
    }

    @net.neoforged.bus.api.SubscribeEvent
    public void onHudOverlay(net.neoforged.neoforge.client.event.RenderHudEvent.Post event) {
        renderHudOverlay(event.getGuiGraphics());
    }

    @net.neoforged.bus.api.SubscribeEvent
    public void onScreenRender(net.neoforged.neoforge.client.event.ScreenEvent.Render.Pre event) {
        // 26.4 dropped getMouseX/getMouseY from the render event
        // (alongside vanilla's extractRenderState rework); the
        // cursor comes off the mouse handler like everywhere else.
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        renderScreenOverlay(event.getGuiGraphics(), event.getScreen(),
                (int) mc.mouseHandler.getScaledXPos(mc.getWindow()),
                (int) mc.mouseHandler.getScaledYPos(mc.getWindow()));
    }

    @net.neoforged.bus.api.SubscribeEvent
    public void onScreenClick(net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() == xyz.langyo.minecraft.mcp.common.ReflectionHelper.leftMouseButton() && clickOverlay((int) event.getMouseX(), (int) event.getMouseY())) {
            event.setCanceled(true);
        }
    }
    @net.neoforged.bus.api.SubscribeEvent
    public void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        tickOverlay();
    }
    @net.neoforged.bus.api.SubscribeEvent
    public void onInputMouseButton(net.neoforged.neoforge.client.event.InputEvent.MouseButton.Pre event) {
        if (event.getButton() == xyz.langyo.minecraft.mcp.common.ReflectionHelper.leftMouseButton() && event.getAction() == 1 && hudClick()) {
            event.setCanceled(true);
        }
    }

}
