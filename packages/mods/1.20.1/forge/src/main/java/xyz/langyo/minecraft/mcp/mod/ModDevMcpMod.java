package xyz.langyo.minecraft.mcp.mod;

import xyz.langyo.minecraft.mcp.common.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * Minecraft Mod MCP —— Forge 1.20.1 入口（DeepCraft 定制版）。
 *
 * 本版在官方 0.4.47 基础上做了以下定制（详见 common 里的 [DeepCraft 定制] 注释）：
 *   1) 始终允许 AI 控制：不再要求先 enter_control_mode 才能用命令/输入类工具；
 *   2) 移除控制鼠标的功能：不再用 CursorGuard 抢占/锁定/还原玩家光标；
 *   3) 移除屏幕右上角的悬浮按钮（以及 Esc 菜单里的 “MCP Take Over” 按钮）；
 *   4) 修复 execute_command 在 Forge 1.20.1 上因 SRG 名称找不到方法而报
 *      “no command method found” 的问题（PlayerWorldHelper.sendCommand）。
 *
 * 因此这里只剩两件事：启动本地 HTTP 服务 + 每个客户端 tick 记录游戏线程。
 */
@Mod("mcpmod")
public class ModDevMcpMod {
    public static ModDevMcpMod INSTANCE;
    private McpHttpServer httpServer;

    public ModDevMcpMod() {
        INSTANCE = this;
        net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus().addListener(this::setup);
        // 注册事件总线：只为了仍能收到客户端 tick 事件（用于 noteGameThread）
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(this);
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

    /** 客户端 tick：只用来把当前线程登记为游戏线程（MC 主线程）；
     *  鼠标相关的 tick 处理和右上角悬浮按钮已经按要求删掉。 */
    private void tickOverlay() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            xyz.langyo.minecraft.mcp.common.ReflectionHelper.tickMcpControlMode(mc);
        } catch (Exception ignored) {}
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END) tickOverlay();
    }
}
