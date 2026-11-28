package com.scs225.arm;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Ctrl+G 开始/停止。
 *
 * 控制期间：
 *  - 视角（默认 yaw）增量控制 6 号舵机；
 *  - W/S 让肩部（2 号）前伸/后收，可选 3 号肘部配合；
 *  - A/D 让底座（1 号）左右转。
 *
 * 安全：
 *  - 所有关节都有软件限位，到限位只夹住，不会继续累计；
 *  - 视角舵机到限位后继续硬转 1 秒自动停止；
 *  - 每秒读一次实际位置，连续 2 秒“目标差很大但实际不动”判定堵转并停止；
 *  - 视角单 tick 突变超过阈值立即停止。
 */
public final class ArmController {
    private static final int MAX_WRITE_FAILURES = 10;
    private static final int HUD_INTERVAL_TICKS = 10;
    private static final int STALL_PROBE_INTERVAL_MS = 1000;
    private static final int STALL_DELTA_COUNTS = 15;
    private static final int STALL_MOVE_COUNTS = 8;

    private final ArmConfig config;
    private final Scs225Bus bus = new Scs225Bus();
    private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "SCS225-Arm-IO");
        thread.setDaemon(true);
        return thread;
    });

    private final Joint viewJoint;
    private final Joint baseJoint;
    private final Joint extendJoint;
    private final Joint elbowJoint;
    private final List<Joint> joints;

    private KeyMapping toggleKey;

    private volatile boolean active;
    private volatile boolean connecting;
    private volatile int session;

    private long lastFlushTime;
    private int writeFailures;
    private int ticks;
    private long lastProbeTime;
    private float lastYaw;
    private LocalPlayer lastPlayer;
    private ClientLevel lastLevel;

    public ArmController() {
        this.config = ArmConfig.load();
        this.viewJoint = new Joint("视角", "V", config.servoId, config.minPosition, config.maxPosition);
        if (config.enableWalkControl) {
            this.baseJoint = new Joint("底座", "B", config.baseServoId,
                    config.motionMinPosition, config.motionMaxPosition);
            this.extendJoint = new Joint("肩部", "S", config.extendServoId,
                    config.motionMinPosition, config.motionMaxPosition);
            this.elbowJoint = new Joint("肘部", "E", config.elbowServoId,
                    config.motionMinPosition, config.motionMaxPosition);
        } else {
            this.baseJoint = null;
            this.extendJoint = null;
            this.elbowJoint = null;
        }

        List<Joint> list = new ArrayList<>();
        list.add(viewJoint);
        if (baseJoint != null && baseJoint.enabled()) {
            list.add(baseJoint);
        }
        if (extendJoint != null && extendJoint.enabled()) {
            list.add(extendJoint);
        }
        if (elbowJoint != null && elbowJoint.enabled()) {
            list.add(elbowJoint);
        }
        this.joints = List.copyOf(list);
    }

    public void init() {
        toggleKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.scs225_arm.toggle", InputConstants.KEY_G, KeyMapping.Category.MISC));
        io.scheduleWithFixedDelay(this::flushTarget, 0, 20, TimeUnit.MILLISECONDS);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> shutdown());
        Scs225ArmMod.LOGGER.info("[SCS225] 已加载，Ctrl+G 开始/停止；走路联动={}，关节={}",
                config.enableWalkControl, joints.size());
    }

    public void tick(Minecraft mc) {
        if (mc.player == null) {
            if (active || connecting) {
                stop(false, mc);
            }
            lastPlayer = null;
            lastLevel = null;
            return;
        }

        if ((active || connecting) && (mc.player != lastPlayer || mc.level != lastLevel)) {
            // 死亡重生/换维度后视角会重置，继续控制可能突然甩舵机，直接停止更安全。
            stop(true, mc);
            postChat("[已停止] 玩家或世界发生变化，请重新按 Ctrl+G", ChatFormatting.YELLOW);
        }

        boolean ctrlDown = isCtrlDown(mc);
        while (toggleKey.consumeClick()) {
            if (config.requireCtrl && !ctrlDown) {
                continue;
            }
            if (active || connecting) {
                stop(true, mc);
            } else {
                start(mc);
            }
        }

        if (!active) {
            return;
        }

        // 1) 视角增量 -> 6 号舵机
        float current = axisValue(mc.player);
        float delta = ControlMath.wrapDegrees(current - lastYaw);
        lastYaw = current;

        if (Math.abs(delta) > config.maxViewJumpDegrees) {
            stop(true, mc);
            postChat("[已停止] 视角突变 " + Math.round(delta) + "°，为防止舵机甩动已停止控制", ChatFormatting.RED);
            return;
        }

        double step = ControlMath.positionStep(delta, config.countsPerDegree, config.gain, config.invert);
        if (!updateViewTarget(step, mc)) {
            return;
        }

        // 2) 走路联动：W/S 前伸/后收，A/D 左右转
        if (config.enableWalkControl && mc.screen == null) {
            boolean forward = mc.options.keyUp.isDown();
            boolean backward = mc.options.keyDown.isDown();
            int frontBack = (forward ? 1 : 0) - (backward ? 1 : 0);
            if (frontBack != 0) {
                addMotion(extendJoint, frontBack * config.motionStepCounts * config.extendDirection);
                addMotion(elbowJoint, frontBack * config.motionStepCounts * config.elbowDirection);
            }

            boolean left = mc.options.keyLeft.isDown();
            boolean right = mc.options.keyRight.isDown();
            int leftRight = (right ? 1 : 0) - (left ? 1 : 0);
            if (leftRight != 0) {
                addMotion(baseJoint, leftRight * config.motionStepCounts * config.baseDirection);
            }
        }

        if (config.showActionBar && ++ticks % HUD_INTERVAL_TICKS == 0) {
            postOverlay(hudText());
        }
    }

    /**
     * 视角舵机的增量更新 + 限位保护。
     *
     * @return false 表示已经停止控制
     */
    private boolean updateViewTarget(double step, Minecraft mc) {
        double desired = viewJoint.targetExact + step;
        boolean pushingHigh = desired > viewJoint.max;
        boolean pushingLow = desired < viewJoint.min;

        // 保留小数累计，避免每 tick rounding 造成“视角转 100°，舵机只走 83°”的漂移。
        // 同时把 targetExact 夹在限位内，防止越界量累积后反向要空转一段才响应。
        viewJoint.targetExact = Math.max(viewJoint.min, Math.min(viewJoint.max, desired));
        viewJoint.target = (int) Math.round(viewJoint.targetExact);

        // 已经到软件限位还继续朝同方向转：累计到 limitHoldStopTicks（默认 20 tick = 1 秒）
        // 就自动断开，避免舵机长期顶住机械限位堵转发热。
        if (pushingHigh || pushingLow) {
            viewJoint.limitHoldTicks++;
            if (viewJoint.limitHoldTicks > config.limitHoldStopTicks) {
                viewJoint.limitHoldTicks = 0;
                stop(true, mc);
                String limit = pushingHigh ? ("上限位 " + viewJoint.max) : ("下限位 " + viewJoint.min);
                postChat("[已停止] 视角舵机已顶到" + limit + "，继续硬转会堵转损坏舵机，已自动停止控制",
                        ChatFormatting.RED);
                return false;
            }
        } else {
            viewJoint.limitHoldTicks = 0;
        }
        return true;
    }

    private static void addMotion(Joint joint, double delta) {
        if (joint == null || !joint.enabled() || joint.targetExact < 0) {
            return;
        }
        joint.targetExact = Math.max(joint.min, Math.min(joint.max, joint.targetExact + delta));
        joint.target = (int) Math.round(joint.targetExact);
    }

    private void start(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }

        int token = ++session;
        connecting = true;
        active = false;
        lastPlayer = player;
        lastLevel = mc.level;
        lastYaw = axisValue(player);
        lastFlushTime = 0;
        writeFailures = 0;
        ticks = 0;
        lastProbeTime = 0;
        for (Joint joint : joints) {
            joint.reset();
        }

        postChat("[开始控制]", ChatFormatting.GREEN);
        postOverlay(config.isAutoPort() ? "SCS225: 正在自动扫描串口..." : "SCS225: 正在连接 " + config.port + " ...");

        submitIo(() -> {
            StartupData data = connectAndPrepare();
            mc.execute(() -> onConnectResult(token, data));
        });
    }

    /**
     * 后台线程：连接总线，读取所有受控关节的当前位置。
     */
    private StartupData connectAndPrepare() {
        Scs225Bus.ConnectResult primary = bus.connect(config);
        if (!primary.ok()) {
            return new StartupData(primary, Map.of(), null);
        }

        Map<Integer, Integer> positions = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        for (Joint joint : joints) {
            int position = bus.readPosition(joint.id);
            if (position < 0 || position > Scs225Bus.MAX_POSITION) {
                bus.close();
                return new StartupData(primary, Map.of(),
                        "读取" + joint.name + "（ID " + joint.id + "）位置失败；检查该舵机是否上电/ID 是否正确");
            }
            if (position < joint.min || position > joint.max) {
                problems.add(joint.name + "(" + position + ") 不在 [" + joint.min + "," + joint.max + "]");
            }
            positions.put(joint.id, position);
        }
        if (!problems.isEmpty()) {
            bus.close();
            return new StartupData(primary, Map.of(),
                    "以下关节当前位置超出安全限位，已拒绝使能扭矩: " + String.join("；", problems));
        }

        // 先把目标位置预置成“当前位置”，再使能扭矩。
        // 否则舵机里可能还留着旧的 goal，使能扭矩瞬间会往旧目标冲。
        for (Joint joint : joints) {
            int position = positions.get(joint.id);
            if (!bus.writePosition(joint.id, position, config.speed)) {
                bus.close();
                return new StartupData(primary, Map.of(),
                        "预置" + joint.name + "（ID " + joint.id + "）当前位置失败");
            }
        }

        // 所有位置都确认安全后，才统一打开扭矩。
        if (config.enableTorque) {
            for (Joint joint : joints) {
                if (!bus.writeTorqueEnable(joint.id, true)) {
                    bus.close();
                    return new StartupData(primary, Map.of(),
                            "给" + joint.name + "（ID " + joint.id + "）使能扭矩失败");
                }
            }
        }
        return new StartupData(primary, positions, null);
    }

    private void onConnectResult(int token, StartupData data) {
        Minecraft mc = Minecraft.getInstance();
        if (token != session) {
            // 连接过程中用户已经按 Ctrl+G 停止，关闭刚打开的串口。
            submitIo(bus::close);
            return;
        }
        if (mc.player == null || mc.level == null) {
            connecting = false;
            active = false;
            submitIo(bus::close);
            return;
        }

        Scs225Bus.ConnectResult primary = data.primary();
        if (!primary.ok()) {
            connecting = false;
            active = false;
            postChat("[连接失败] " + primary.detail(), ChatFormatting.RED);
            postOverlay("SCS225: 连接失败");
            return;
        }
        if (data.error() != null) {
            connecting = false;
            active = false;
            submitIo(bus::close);
            postChat("[连接失败] " + data.error(), ChatFormatting.RED);
            return;
        }

        List<String> problems = new ArrayList<>();
        for (Joint joint : joints) {
            Integer position = data.positions().get(joint.id);
            if (position == null) {
                problems.add(joint.name + "无位置");
            } else if (position < joint.min || position > joint.max) {
                problems.add(joint.name + "(" + position + ") 不在 [" + joint.min + "," + joint.max + "]");
            }
        }
        if (!problems.isEmpty()) {
            connecting = false;
            active = false;
            submitIo(bus::close);
            postChat("[连接失败] 以下关节当前位置超出安全限位，已拒绝启动: "
                    + String.join("；", problems), ChatFormatting.RED);
            return;
        }

        for (Joint joint : joints) {
            int position = data.positions().get(joint.id);
            joint.target = position;
            joint.targetExact = position;
            joint.lastSent = position;
            joint.lastActual = position;
            joint.stallProbes = 0;
            joint.readFailures = 0;
            joint.limitHoldTicks = 0;
        }

        // 以“连接成功这一刻”的视角为增量基准，避免扫描串口期间转动视角造成上电跳位。
        lastYaw = axisValue(mc.player);
        lastFlushTime = System.currentTimeMillis();
        lastProbeTime = lastFlushTime;
        lastPlayer = mc.player;
        lastLevel = mc.level;
        active = true;
        connecting = false;

        String model = primary.model() > 0 ? " · model " + primary.model() : "";
        String summary = jointSummary();
        postChat("[已连接] " + primary.port() + " @ " + primary.baud() + model + " · " + summary,
                ChatFormatting.GRAY);
        postOverlay("SCS225 " + summary);
    }

    private void stop(boolean announce, Minecraft mc) {
        boolean wasActive = active || connecting;
        session++;
        active = false;
        connecting = false;
        for (Joint joint : joints) {
            joint.stallProbes = 0;
            joint.limitHoldTicks = 0;
        }
        if (announce && wasActive) {
            postChat("[停止控制]", ChatFormatting.YELLOW);
        }
        submitIo(bus::close);
    }

    private void submitIo(Runnable task) {
        try {
            io.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // 游戏正在退出，后台线程已经关闭；串口会随进程释放。
        }
    }

    /**
     * 后台线程：按 sendIntervalMs 把所有变化的目标位置写到对应舵机。
     */
    private void flushTarget() {
        if (!active) {
            return;
        }
        long now = System.currentTimeMillis();
        probeStall(now);
        if (!active) {
            return;
        }
        if (now - lastFlushTime < config.sendIntervalMs) {
            return;
        }
        lastFlushTime = now;

        boolean wrote = false;
        boolean failed = false;
        for (Joint joint : joints) {
            int target = joint.target;
            if (target < 0 || target == joint.lastSent) {
                continue;
            }
            if (joint.lastSent >= 0 && Math.abs(target - joint.lastSent) < config.deadband) {
                continue;
            }
            wrote = true;
            if (bus.writePosition(joint.id, target, config.speed)) {
                joint.lastSent = target;
            } else {
                failed = true;
            }
        }

        if (!wrote) {
            return;
        }
        if (failed) {
            if (++writeFailures >= MAX_WRITE_FAILURES) {
                writeFailures = 0;
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> {
                    if (!active) {
                        return;
                    }
                    stop(false, mc);
                    postChat("[连接中断] 连续写入失败，已停止控制；请检查串口/供电后重试", ChatFormatting.RED);
                });
            }
        } else {
            writeFailures = 0;
        }
    }

    /**
     * 堵转检测：每秒读一次所有受控关节的实际位置。
     * 如果某个关节连续 2 秒实际位置几乎不动，但目标位置还差 15 counts 以上，
     * 基本可以确定是顶到机械限位、被卡住或舵机没真正接上，立即停止。
     */
    private void probeStall(long now) {
        if (now - lastProbeTime < STALL_PROBE_INTERVAL_MS) {
            return;
        }
        lastProbeTime = now;

        for (Joint joint : joints) {
            int actual = bus.readPosition(joint.id);
            if (actual < 0 || actual > Scs225Bus.MAX_POSITION) {
                if (++joint.readFailures >= 2) {
                    joint.readFailures = 0;
                    Minecraft mc = Minecraft.getInstance();
                    mc.execute(() -> {
                        if (!active) {
                            return;
                        }
                        stop(false, mc);
                        postChat("[已停止] " + joint.name + "（ID " + joint.id
                                + "）连续 2 秒读不到位置，可能断线/掉电，已停止控制", ChatFormatting.RED);
                    });
                    return;
                }
                continue;
            }
            joint.readFailures = 0;

            int diff = Math.abs(joint.target - actual);
            if (joint.lastActual >= 0
                    && Math.abs(actual - joint.lastActual) <= STALL_MOVE_COUNTS
                    && diff > STALL_DELTA_COUNTS) {
                joint.stallProbes++;
            } else {
                joint.stallProbes = 0;
            }
            joint.lastActual = actual;

            if (joint.stallProbes >= 2) {
                joint.stallProbes = 0;
                Minecraft mc = Minecraft.getInstance();
                int diffSnapshot = diff;
                mc.execute(() -> {
                    if (!active) {
                        return;
                    }
                    stop(false, mc);
                    postChat("[已停止] " + joint.name + "（ID " + joint.id + "）连续 2 秒几乎没动，但目标还差 "
                            + diffSnapshot + " counts，疑似顶到机械限位/堵转，已停止控制", ChatFormatting.RED);
                });
                return;
            }
        }
    }

    private String jointSummary() {
        StringBuilder builder = new StringBuilder();
        for (Joint joint : joints) {
            if (builder.length() > 0) {
                builder.append("  ");
            }
            builder.append(joint.name).append(":").append(joint.target);
        }
        return builder.toString();
    }

    private String hudText() {
        StringBuilder builder = new StringBuilder("SCS225");
        boolean atLimit = false;
        for (Joint joint : joints) {
            builder.append(' ').append(joint.shortName).append(':').append(joint.target);
            if (joint.target >= 0 && (joint.target <= joint.min || joint.target >= joint.max)) {
                atLimit = true;
            }
        }
        if (atLimit) {
            builder.append(" [限位]");
        }
        if (config.invert) {
            builder.append(" [反向]");
        }
        return builder.toString();
    }

    private void shutdown() {
        stop(false, Minecraft.getInstance());
        io.shutdownNow();
        bus.close();
    }

    private static boolean isCtrlDown(Minecraft mc) {
        return InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_LEFT_CONTROL)
                || InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    private float axisValue(LocalPlayer player) {
        return "pitch".equals(config.axis) ? player.getXRot() : player.getYRot();
    }

    private static void postChat(String message, ChatFormatting color) {
        Scs225ArmMod.LOGGER.info("[SCS225] {}", message);
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.gui != null) {
                mc.gui.getChat().addClientSystemMessage(Component.literal(message).withStyle(color));
            }
        });
    }

    private static void postOverlay(String message) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.gui != null) {
                mc.gui.setOverlayMessage(Component.literal(message), false);
            }
        });
    }

    private record StartupData(Scs225Bus.ConnectResult primary, Map<Integer, Integer> positions, String error) {
    }

    private static final class Joint {
        final String name;
        final String shortName;
        final int id;
        final int min;
        final int max;
        volatile int target = -1;
        double targetExact = -1;
        int lastSent = -1;
        int lastActual = -1;
        int stallProbes;
        int readFailures;
        int limitHoldTicks;

        Joint(String name, String shortName, int id, int min, int max) {
            this.name = name;
            this.shortName = shortName;
            this.id = id;
            this.min = min;
            this.max = max;
        }

        boolean enabled() {
            return id > 0;
        }

        void reset() {
            target = -1;
            targetExact = -1;
            lastSent = -1;
            lastActual = -1;
            stallProbes = 0;
            readFailures = 0;
            limitHoldTicks = 0;
        }
    }
}
