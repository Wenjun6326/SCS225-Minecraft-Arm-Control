package com.scs225.arm;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * 客户端调试命令：
 *   /scs225 debug com       列出所有串口信息
 *   /scs225 com &lt;数字&gt;     选择 COM&lt;数字&gt; 并写入配置
 */
final class Scs225Commands {
    private Scs225Commands() {
    }

    static void register(CommandDispatcher<FabricClientCommandSource> dispatcher, ArmController controller) {
        dispatcher.register(ClientCommands.literal("scs225")
                .then(ClientCommands.literal("debug")
                        .then(ClientCommands.literal("com")
                                .executes(context -> listPorts(context.getSource(), controller))))
                .then(ClientCommands.literal("com")
                        .then(ClientCommands.argument("number", IntegerArgumentType.integer(1, 256))
                                .executes(context -> selectPort(context.getSource(), controller,
                                        IntegerArgumentType.getInteger(context, "number"))))));
    }

    private static int listPorts(FabricClientCommandSource source, ArmController controller) {
        List<Scs225Bus.PortInfo> ports;
        try {
            ports = controller.listSerialPorts();
        } catch (Throwable t) {
            source.sendError(Component.literal("[SCS225] 枚举串口失败: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage()));
            return 0;
        }

        String selected = controller.selectedPort();
        String active = controller.activePort();
        source.sendFeedback(Component.literal("[SCS225] 串口 " + ports.size() + " 个"
                + " · 配置=" + selected
                + (active == null || active.isBlank() ? "" : " · 已连接=" + active))
                .withStyle(ChatFormatting.GOLD));

        if (ports.isEmpty()) {
            source.sendFeedback(Component.literal("  没有可用串口；检查 USB 转 TTL / 驱动 / 舵机电源")
                    .withStyle(ChatFormatting.RED));
            return 1;
        }

        for (Scs225Bus.PortInfo p : ports) {
            boolean isSelected = p.name().equalsIgnoreCase(selected);
            String vidPid = String.format(Locale.ROOT, "%04X:%04X", p.vendorId(), p.productId());
            StringBuilder line = new StringBuilder();
            line.append(isSelected ? "* " : "  ")
                    .append(p.name());
            if (p.description() != null && !p.description().isBlank()) {
                line.append(" | ").append(p.description());
            }
            if (p.manufacturer() != null && !p.manufacturer().isBlank()) {
                line.append(" | ").append(p.manufacturer());
            }
            if (p.serialNumber() != null && !p.serialNumber().isBlank()) {
                line.append(" | SN ").append(p.serialNumber());
            }
            line.append(" | ").append(vidPid);
            if (p.open()) {
                line.append(" | [已打开]");
            }
            source.sendFeedback(Component.literal(line.toString())
                    .withStyle(isSelected ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        }
        source.sendFeedback(Component.literal("用法: /scs225 com <数字>，例如 /scs225 com 5 选择 COM5")
                .withStyle(ChatFormatting.DARK_GRAY));
        return 1;
    }

    private static int selectPort(FabricClientCommandSource source, ArmController controller, int number) {
        if (!controller.selectPort(number)) {
            source.sendError(Component.literal("[SCS225] 找不到 COM" + number
                    + "；先执行 /scs225 debug com 查看当前端口"));
            return 0;
        }
        // selectPort 内部已经发了聊天提示。
        return 1;
    }
}
