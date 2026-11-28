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
 * 整臂姿态控制：
 *  - 启动时先缓慢回到 homePositions 配置的初始角度；
 *  - 视角左右 -> 底座/腕旋转/顶端；
 *  - 视角上下 -> 肩部/肘部/腕俯仰；
 *  - W/S -> 肩、肘、腕的伸展偏移；
 *  - A/D -> 底座和顶端的转向偏移；
 *  - 所有关节共用同一个限速函数，一起平滑移动。
 *
 * 安全：每个关节独立限位、整臂偏移上限、堵转检测、读位置失败检测。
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

    private final Joint baseJoint;
    private final Joint shoulderJoint;
    private final Joint elbowJoint;
    private final Joint wristPitchJoint;
    private final Joint wristRollJoint;
    private final Joint gripperJoint;
    private final List<Joint> joints;
    private final List<Joint> allJoints;

    private KeyMapping toggleKey;

    private volatile boolean active;
    private volatile boolean connecting;
    private volatile int session;

    private boolean homing;
    private int homingTicks;
    private int gripperLatch;
    private double yawOffset;
    private double pitchOffset;
    private double reachOffset;
    private double turnOffset;

    private long lastFlushTime;
    private int writeFailures;
    private int ticks;
    private long lastProbeTime;
    private float lastYaw;
    private float lastPitch;
    private LocalPlayer lastPlayer;
    private ClientLevel lastLevel;

    public ArmController() {
        this.config = ArmConfig.load();
        this.baseJoint = new Joint("底座", "B", config.baseServoId,
                config.motionMinPosition, config.motionMaxPosition, home(1));
        this.shoulderJoint = new Joint("肩部", "S", config.extendServoId,
                config.motionMinPosition, config.motionMaxPosition, home(2));
        this.elbowJoint = new Joint("肘部", "E", config.elbowServoId,
                config.motionMinPosition, config.motionMaxPosition, home(3));
        this.wristPitchJoint = new Joint("腕俯仰", "P", config.wristPitchServoId,
                config.motionMinPosition, config.motionMaxPosition, home(4));
        this.wristRollJoint = new Joint("腕旋转", "R", config.wristRollServoId,
                config.motionMinPosition, config.motionMaxPosition, home(5));
        this.gripperJoint = new Joint("夹子", "G", config.servoId,
                0, 1023, config.gripperClosedPosition);

        List<Joint> list = new ArrayList<>();
        addJoint(list, baseJoint);
        addJoint(list, shoulderJoint);
        addJoint(list, elbowJoint);
        addJoint(list, wristPitchJoint);
        addJoint(list, wristRollJoint);
        this.joints = List.copyOf(list);

        List<Joint> all = new ArrayList<>(list);
        if (config.gripperEnabled && gripperJoint.enabled()) {
            all.add(gripperJoint);
        }
        this.allJoints = List.copyOf(all);
    }

    private int home(int id) {
        if (id >= 1 && id <= 6 && config.homePositions != null && config.homePositions.length == 6) {
            return config.homePositions[id - 1];
        }
        return 512;
    }

    private static void addJoint(List<Joint> list, Joint joint) {
        if (joint != null && joint.enabled()) {
            list.add(joint);
        }
    }

    public void init() {
        toggleKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.scs225_arm.toggle", InputConstants.KEY_G, KeyMapping.Category.MISC));
        io.scheduleWithFixedDelay(this::flushTarget, 0, 20, TimeUnit.MILLISECONDS);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> shutdown());
        Scs225ArmMod.LOGGER.info("[SCS225] 整臂模式已加载，Ctrl+G 开始/停止；关节={}，初始角度={}",
                joints.size(), java.util.Arrays.toString(config.homePositions));
    }

    /** 调试命令：当前系统串口列表。 */
    public List<Scs225Bus.PortInfo> listSerialPorts() {
        return Scs225Bus.listPortInfos();
    }

    /** 调试命令：配置里当前选择的端口。 */
    public String selectedPort() {
        return config.port;
    }

    /** 调试命令：实际已连接的端口，未连接时为空。 */
    public String activePort() {
        return bus.portName();
    }

    /**
     * 选择 COM 端口号（例如 5 -> COM5）。正在控制时先停止，避免热切换串口。
     * 端口必须当前存在。
     */
    public boolean selectPort(int comNumber) {
        String target = "COM" + comNumber;
        Scs225Bus.PortInfo match = null;
        for (Scs225Bus.PortInfo info : Scs225Bus.listPortInfos()) {
            if (info.name().equalsIgnoreCase(target)) {
                match = info;
                break;
            }
        }
        if (match == null) {
            return false;
        }

        boolean wasActive = active || connecting;
        if (wasActive) {
            stop(false, Minecraft.getInstance());
        }

        String old = config.port;
        config.port = match.name();
        try {
            config.save();
        } catch (RuntimeException e) {
            config.port = old;
            postChat("[端口] 保存配置失败: " + e.getMessage(), ChatFormatting.RED);
            return false;
        }
        postChat("[端口] 已选择 " + match.name()
                + (wasActive ? "，控制已停止；重新按 Ctrl+G 连接" : "；按 Ctrl+G 连接"),
                ChatFormatting.GREEN);
        return true;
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

        if (homing) {
            updateHoming(mc);
            return;
        }

        if (!updateViewOffsets(mc)) {
            return;
        }
        updateWalkOffsets(mc);
        updatePose();
        updateGripper(mc);

        if (config.showActionBar && ++ticks % HUD_INTERVAL_TICKS == 0) {
            postOverlay(hudText());
        }
    }

    /**
     * 视角增量先累计成有上限的 yaw/pitch 偏移，再映射到整臂。
     * 偏移到上限后就停住，不会因为玩家一直转视角而让底座/腕部无限转。
     */
    private boolean updateViewOffsets(Minecraft mc) {
        float yaw = mc.player.getYRot();
        float pitch = mc.player.getXRot();
        float deltaYaw = ControlMath.wrapDegrees(yaw - lastYaw);
        float deltaPitch = pitch - lastPitch;
        lastYaw = yaw;
        lastPitch = pitch;

        if (Math.abs(deltaYaw) > config.maxViewJumpDegrees || Math.abs(deltaPitch) > config.maxViewJumpDegrees) {
            stop(true, mc);
            postChat("[已停止] 视角突变 " + Math.round(Math.abs(deltaYaw) > Math.abs(deltaPitch) ? deltaYaw : deltaPitch)
                    + "°，为防止整臂甩动已停止控制", ChatFormatting.RED);
            return false;
        }

        yawOffset = clamp(yawOffset + deltaYaw, -config.maxYawOffsetDegrees, config.maxYawOffsetDegrees);
        pitchOffset = clamp(pitchOffset + deltaPitch, -config.maxPitchOffsetDegrees, config.maxPitchOffsetDegrees);
        return true;
    }

    /**
     * W/S 改变伸展偏移，A/D 改变转向偏移；两者都有上限，到上限后不再累计。
     */
    private void updateWalkOffsets(Minecraft mc) {
        if (!config.enableWalkControl || mc.screen != null) {
            return;
        }

        boolean forward = mc.options.keyUp.isDown();
        boolean backward = mc.options.keyDown.isDown();
        int frontBack = (forward ? 1 : 0) - (backward ? 1 : 0);
        if (frontBack != 0) {
            reachOffset = clamp(reachOffset + frontBack * config.motionStepCounts * config.extendDirection,
                    -config.maxReachOffset, config.maxReachOffset);
        }

        boolean left = mc.options.keyLeft.isDown();
        boolean right = mc.options.keyRight.isDown();
        int leftRight = (right ? 1 : 0) - (left ? 1 : 0);
        if (leftRight != 0) {
            turnOffset = clamp(turnOffset + leftRight * config.motionStepCounts * config.baseDirection,
                    -config.maxTurnOffset, config.maxTurnOffset);
        }
    }

    /**
     * 整臂姿态映射：4 号腕俯仰跟随上下视角，2/3 少量抬升；
     * W/S 在伸展的同时增加抬升量；6 号夹子不参与。
     */
    private void updatePose() {
        double yawCounts = yawOffset * 2.5 * config.gain * (config.invert ? -1 : 1);
        double pitchCounts = pitchOffset * 2.0 * config.gain * (config.pitchInvert ? -1 : 1);
        double elbowSign = config.elbowDirection >= 0 ? 1 : -1;
        double lift = reachOffset * config.reachLiftGain;

        aim(baseJoint, baseJoint.home + yawCounts + turnOffset);
        aim(shoulderJoint, shoulderJoint.home + pitchCounts * 0.35
                + reachOffset + lift * 0.5);
        aim(elbowJoint, elbowJoint.home + (pitchCounts * 0.25 + lift * 0.8) * elbowSign);
        aim(wristPitchJoint, wristPitchJoint.home
                + pitchCounts * config.wristPitchDirection
                + reachOffset * 0.2 + lift * 0.2);
        aim(wristRollJoint, wristRollJoint.home + yawCounts * 0.2);
    }

    /**
     * 6 号夹子：挖掘/破坏方块时合上，停止后延时松开。
     * 只有配置了“合上 + 松开”两个不同角度才驱动；否则保持当前角度。
     */
    private void updateGripper(Minecraft mc) {
        if (!gripperJoint.enabled() || !config.gripperReady()) {
            return;
        }

        boolean breaking = config.gripperCloseOnBreak
                && mc.gameMode != null
                && (mc.gameMode.isDestroying()
                || (mc.screen == null && mc.options.keyAttack.isDown()
                && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult));
        if (breaking) {
            gripperLatch = config.gripperCloseLatchTicks;
        } else if (gripperLatch > 0) {
            gripperLatch--;
        }
        boolean close = breaking || gripperLatch > 0;
        int desired = close ? config.gripperClosedPosition : config.gripperOpenPosition;

        gripperJoint.targetExact = ControlMath.approach(gripperJoint.targetExact, desired,
                config.gripperStepCounts, 0, 1023);
        gripperJoint.target = (int) Math.round(gripperJoint.targetExact);
    }

    private void aim(Joint joint, double desired) {
        if (joint == null || !joint.enabled() || joint.targetExact < 0) {
            return;
        }
        joint.targetExact = ControlMath.approach(joint.targetExact, desired, config.poseStepCounts,
                joint.min, joint.max);
        joint.target = (int) Math.round(joint.targetExact);
    }

    private void updateHoming(Minecraft mc) {
        boolean allHome = true;
        for (Joint joint : joints) {
            double diff = joint.home - joint.targetExact;
            if (Math.abs(diff) <= config.homingTolerance) {
                joint.targetExact = joint.home;
                joint.target = joint.home;
            } else {
                joint.targetExact = ControlMath.approach(joint.targetExact, joint.home,
                        config.homingStepCounts, joint.min, joint.max);
                joint.target = (int) Math.round(joint.targetExact);
                allHome = false;
            }
        }

        if (allHome) {
            homing = false;
            homingTicks = 0;
            yawOffset = 0;
            pitchOffset = 0;
            reachOffset = 0;
            turnOffset = 0;
            lastYaw = mc.player.getYRot();
            lastPitch = mc.player.getXRot();
            postChat("[已就位] 初始角度完成，可以开始用视角控制整臂", ChatFormatting.GREEN);
            postOverlay("SCS225 就位");
            return;
        }

        if (++homingTicks > config.homingTimeoutTicks) {
            stop(true, mc);
            postChat("[已停止] 回到初始角度超时，可能被卡住；请检查机械臂后重试", ChatFormatting.RED);
            return;
        }
        if (homingTicks % 10 == 1) {
            postOverlay("SCS225 正在回到初始角度...");
        }
    }

    private void start(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }

        int token = ++session;
        connecting = true;
        active = false;
        homing = false;
        homingTicks = 0;
        lastPlayer = player;
        lastLevel = mc.level;
        lastYaw = player.getYRot();
        lastPitch = player.getXRot();
        yawOffset = 0;
        pitchOffset = 0;
        reachOffset = 0;
        turnOffset = 0;
        lastFlushTime = 0;
        writeFailures = 0;
        ticks = 0;
        lastProbeTime = 0;
        gripperLatch = 0;
        for (Joint joint : allJoints) {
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
     * 后台线程：连接、读取所有关节位置、检查初始角度可达范围，再预置目标/使能扭矩。
     */
    private StartupData connectAndPrepare() {
        Scs225Bus.ConnectResult primary = bus.connect(config);
        if (!primary.ok()) {
            return new StartupData(primary, Map.of(), null);
        }

        Map<Integer, Integer> positions = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        for (Joint joint : allJoints) {
            int position = bus.readPosition(joint.id);
            if (position < 0 || position > Scs225Bus.MAX_POSITION) {
                bus.close();
                return new StartupData(primary, Map.of(),
                        "读取" + joint.name + "（ID " + joint.id + "）位置失败；检查该舵机是否上电/ID 是否正确");
            }
            if (joint != gripperJoint) {
                if (position < joint.min || position > joint.max) {
                    problems.add(joint.name + "(" + position + ") 不在 [" + joint.min + "," + joint.max + "]");
                }
                if (config.homingEnabled && (joint.home < joint.min || joint.home > joint.max)) {
                    problems.add(joint.name + "初始角度 " + joint.home + " 不在 [" + joint.min + "," + joint.max + "]");
                }
                if (config.homingEnabled && Math.abs(position - joint.home) > config.homingMaxTravel) {
                    problems.add(joint.name + "当前位置 " + position + " 距初始角度 " + joint.home
                            + " 超过 " + config.homingMaxTravel + "，请先手动摆近");
                }
            }
            positions.put(joint.id, position);
        }
        if (!problems.isEmpty()) {
            bus.close();
            return new StartupData(primary, Map.of(),
                    "整臂初始化检查失败: " + String.join("；", problems));
        }

        // 不使用自动回位时，把“当前姿态”作为整臂姿态中心，避免第一次动视角就跳。
        if (!config.homingEnabled) {
            for (Joint joint : joints) {
                joint.home = positions.get(joint.id);
            }
        }

        // 先把目标预置成当前位置，再使能扭矩，避免旧 goal 造成冲位。
        for (Joint joint : allJoints) {
            int position = positions.get(joint.id);
            int speed = joint == gripperJoint ? config.gripperSpeed : config.speed;
            if (!bus.writePosition(joint.id, position, speed)) {
                bus.close();
                return new StartupData(primary, Map.of(),
                        "预置" + joint.name + "（ID " + joint.id + "）当前位置失败");
            }
        }
        if (config.enableTorque) {
            for (Joint joint : allJoints) {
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
        for (Joint joint : allJoints) {
            Integer position = data.positions().get(joint.id);
            if (position == null) {
                problems.add(joint.name + "无位置");
            } else if (joint != gripperJoint && (position < joint.min || position > joint.max)) {
                problems.add(joint.name + "(" + position + ") 不在 [" + joint.min + "," + joint.max + "]");
            }
        }
        if (!problems.isEmpty()) {
            connecting = false;
            active = false;
            submitIo(bus::close);
            postChat("[连接失败] " + String.join("；", problems), ChatFormatting.RED);
            return;
        }

        for (Joint joint : allJoints) {
            int position = data.positions().get(joint.id);
            joint.target = position;
            joint.targetExact = position;
            joint.lastSent = position;
            joint.lastActual = position;
            joint.stallProbes = 0;
            joint.readFailures = 0;
        }

        homing = config.homingEnabled;
        homingTicks = 0;
        gripperLatch = 0;
        yawOffset = 0;
        pitchOffset = 0;
        reachOffset = 0;
        turnOffset = 0;
        lastYaw = mc.player.getYRot();
        lastPitch = mc.player.getXRot();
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
        if (homing) {
            postChat("[初始化] 正在缓慢回到配置的初始角度...", ChatFormatting.YELLOW);
            postOverlay("SCS225 正在回初始角度...");
        } else {
            postChat("[已就位] 已使用当前姿态作为整臂初始角度", ChatFormatting.GREEN);
            postOverlay("SCS225 就位");
        }
    }

    private void stop(boolean announce, Minecraft mc) {
        boolean wasActive = active || connecting;
        session++;
        active = false;
        connecting = false;
        homing = false;
        homingTicks = 0;
        gripperLatch = 0;
        for (Joint joint : allJoints) {
            joint.stallProbes = 0;
            joint.readFailures = 0;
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
        for (Joint joint : allJoints) {
            int target = joint.target;
            if (target < 0 || target == joint.lastSent) {
                continue;
            }
            if (joint.lastSent >= 0 && Math.abs(target - joint.lastSent) < config.deadband) {
                continue;
            }
            wrote = true;
            int speed = joint == gripperJoint ? config.gripperSpeed : config.speed;
            if (bus.writePosition(joint.id, target, speed)) {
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
        for (Joint joint : allJoints) {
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
        for (Joint joint : allJoints) {
            builder.append(' ').append(joint.shortName).append(':').append(joint.target);
            if (joint != gripperJoint && joint.target >= 0
                    && (joint.target <= joint.min || joint.target >= joint.max)) {
                atLimit = true;
            }
        }
        if (atLimit) {
            builder.append(" [限位]");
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

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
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
        volatile int home;
        volatile int target = -1;
        double targetExact = -1;
        int lastSent = -1;
        int lastActual = -1;
        int stallProbes;
        int readFailures;

        Joint(String name, String shortName, int id, int min, int max, int home) {
            this.name = name;
            this.shortName = shortName;
            this.id = id;
            this.min = min;
            this.max = max;
            this.home = home;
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
        }
    }
}
