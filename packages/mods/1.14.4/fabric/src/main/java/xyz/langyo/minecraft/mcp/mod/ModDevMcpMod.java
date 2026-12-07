package xyz.langyo.minecraft.mcp.mod;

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

    // ===== top-right overlay (resume / transfer buttons) =====
        private McpRenderer makeRenderer(Object ctx) {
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
    }

    private static double[] scaledMouse(Object mcObj) {
        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        double mx = mc.mouse.getX() * mc.window.getScaledWidth() / mc.window.getWidth();
        double my = mc.mouse.getY() * mc.window.getScaledHeight() / mc.window.getHeight();
        int w = mc.window.getScaledWidth();
        int h = mc.window.getScaledHeight();
        return new double[]{mx, my, w, h};
    }

    private void renderHudOverlay(Object ctx) {
        try {
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) return;
            net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
            if (mc.currentScreen != null || !xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) return;
            double[] m = scaledMouse(mc);
            xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderResumeButton(
                    makeRenderer(ctx), null, "", (int) m[2], (int) m[3], (int) m[0], (int) m[1]);
        } catch (Exception ignored) {}
    }

    private void renderScreenOverlay(Object ctx, Object screen, int mx, int my) {
        try {
            if (screen == null || xyz.langyo.minecraft.mcp.common.ReflectionHelper.isScreenshotInProgress()) return;
            net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
            int sw = ((net.minecraft.client.gui.screen.Screen) screen).width;
            int sh = ((net.minecraft.client.gui.screen.Screen) screen).height;
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderResumeButton(
                        makeRenderer(ctx), null, "", sw, sh, mx, my);
            } else if (mc.world != null) {
                xyz.langyo.minecraft.mcp.common.McpOverlayLogic.renderTransferButton(
                        makeRenderer(ctx), null, "", sw, sh, mx, my);
            }
        } catch (Exception ignored) {}
    }

    private boolean clickOverlay(Object mcObj, double mx, double my, int button) {
        try {
            if (button != 0) return false;
            net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
            if (xyz.langyo.minecraft.mcp.common.ReflectionHelper.isMcpControlMode()) {
                String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleOverlayClick((int) mx, (int) my, mc);
                return !"blocked".equals(r) && !"cooldown".equals(r) && !"not_in_control_mode".equals(r);
            }
            if (mc.world != null && mc.currentScreen != null) {
                String r = xyz.langyo.minecraft.mcp.common.ReflectionHelper.handleTransferOverlayClick((int) mx, (int) my, mc);
                if ("transfer_to_mcp".equals(r)
                        && mc.currentScreen instanceof net.minecraft.client.gui.screen.GameMenuScreen) {
                    mc.openScreen(null);
                }
                return "transfer_to_mcp".equals(r);
            }
        } catch (Exception ignored) {}
        return false;
    }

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
}
