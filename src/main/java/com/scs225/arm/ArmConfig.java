package com.scs225.arm;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 配置文件：config/scs225_arm.json
 *
 * 所有字段都可以直接改；改完重启游戏（或重新按 Ctrl+G 前重启）生效。
 */
public final class ArmConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE_NAME = "scs225_arm.json";

    /** 配置版本，用于把旧版配置迁移到整臂/安全默认值。 */
    public int configVersion = 5;

    /** "AUTO" 表示自动扫描串口；也可以写 "COM5" / "/dev/ttyUSB0"。 */
    public String port = "AUTO";
    /** SCS225 默认 1,000,000。 */
    public int baudRate = 1_000_000;
    /** 6 号夹子 ID；夹子只做开合，不参与整臂姿态。 */
    public int servoId = 6;

    /** true：必须按住 Ctrl 再按绑定的 G 键；false：单按 G 即可。 */
    public boolean requireCtrl = true;
    /** 整臂姿态的灵敏度倍率；1.0 为默认。 */
    public double gain = 1.0;
    /** 视角左右方向反了就改成 true。 */
    public boolean invert = false;
    /** 视角上下方向反了就改成 true。 */
    public boolean pitchInvert = false;

    /** 6 号顶端舵机的软件限位。默认 200–823 约 ±90°，第一次使用请按实际行程改小。 */
    public int minPosition = 200;
    public int maxPosition = 823;
    /** 舵机速度 30-3000；越小越慢、越稳。默认 500，第一次建议 300–500。
     *  注意：SCS 协议里 0 往往表示“最大速度”，所以这里禁止 0，最小 30。 */
    public int speed = 500;
    /** 死区：目标变化小于该计数就不发指令。 */
    public int deadband = 2;
    /** 发送间隔（毫秒）。 */
    public int sendIntervalMs = 50;

    /** 单个 tick 视角变化超过该角度就认为是传送/重生等突变，立即停止控制。 */
    public int maxViewJumpDegrees = 45;

    /** 连接时是否自动打开扭矩（舵机才能受控保持）。 */
    public boolean enableTorque = true;
    /** 是否在物品栏上方显示当前目标位置。 */
    public boolean showActionBar = true;

    // ---- 整臂关节 ID（0 = 禁用）----
    /** 底座左右转。 */
    public int baseServoId = 1;
    /** 肩部俯仰/前伸。 */
    public int extendServoId = 2;
    /** 肘部俯仰。 */
    public int elbowServoId = 3;
    /** 腕部俯仰。 */
    public int wristPitchServoId = 4;
    /** 腕部旋转。 */
    public int wristRollServoId = 5;

    /** 1–5 号整臂关节的通用安全限位。 */
    public int motionMinPosition = 200;
    public int motionMaxPosition = 823;
    /** W/S/A/D 每个 tick 改变多少 counts 的伸展/转向偏移。 */
    public int motionStepCounts = 3;
    /** 方向 ±1；装反了就改符号。 */
    public int baseDirection = 1;
    public int extendDirection = 1;
    public int elbowDirection = 1;

    // ---- 整臂姿态（视角 -> 所有关节）----
    /** 视角左右最多累计多少度（超过后底座停在限位，不会无限转）。 */
    public int maxYawOffsetDegrees = 90;
    /** 视角上下最多累计多少度。 */
    public int maxPitchOffsetDegrees = 45;
    /** W/S 伸展偏移的最大 counts。 */
    public int maxReachOffset = 150;
    /** A/D 转向偏移的最大 counts。 */
    public int maxTurnOffset = 80;
    /** 每个 tick 所有关节向目标姿态最多移动多少 counts（限速，防甩）。 */
    public int poseStepCounts = 4;

    /** W/S 前伸时额外抬高的比例；0=纯前伸，0.6=明显抬高。 */
    public double reachLiftGain = 0.6;
    /** 4 号腕俯仰随上下视角的方向；反了改 -1。 */
    public int wristPitchDirection = 1;

    // ---- 初始角度 / 回位 ----
    /** 1–6 号舵机的初始角度，索引 0 = ID1，索引 5 = ID6（夹子不使用回位）。 */
    public int[] homePositions = {512, 512, 512, 512, 512, 512};
    /** 开始控制时是否先缓慢回到初始角度。 */
    public boolean homingEnabled = true;
    /** 回位时每个 tick 移动多少 counts。 */
    public int homingStepCounts = 2;
    /** 距离初始角度多少 counts 内算到位。 */
    public int homingTolerance = 10;
    /** 当前位置离初始角度超过多少 counts 就拒绝自动回位（先手动摆近）。 */
    public int homingMaxTravel = 260;
    /** 回位超时 tick（20 tick = 1 秒）。 */
    public int homingTimeoutTicks = 200;

    /** 总开关；关掉后 W/S/A/D 不再改变伸展/转向偏移。 */
    public boolean enableWalkControl = true;

    // ---- 6 号夹子 ----
    /** 6 号夹子：合上角度（实机 451）。 */
    public int gripperClosedPosition = 451;
    /** 6 号夹子：松开角度（实机 701）；未知时填 -1，不驱动夹子。 */
    public int gripperOpenPosition = 701;
    /** 夹子动作速度。 */
    public int gripperSpeed = 300;
    /** 夹子每 tick 最多移动多少 counts，避免瞬间夹合。 */
    public int gripperStepCounts = 8;
    /** 停止破坏后保持合上的 tick 数，避免方块刚破就弹开。 */
    public int gripperCloseLatchTicks = 3;
    /** 是否启用 6 号夹子控制。 */
    public boolean gripperEnabled = true;
    /** 破坏方块时合上夹子；关闭后夹子保持当前角度。 */
    public boolean gripperCloseOnBreak = true;

    public boolean isAutoPort() {
        return port == null || port.isBlank() || "AUTO".equalsIgnoreCase(port.trim());
    }

    /**
     * 用于连接/扫描的“主舵机”。1.3 起不再用 6 号夹子做连接验证，
     * 优先用底座，其次肩/肘/腕。
     */
    public int primaryServoId() {
        if (baseServoId > 0) {
            return baseServoId;
        }
        if (extendServoId > 0) {
            return extendServoId;
        }
        if (elbowServoId > 0) {
            return elbowServoId;
        }
        if (wristPitchServoId > 0) {
            return wristPitchServoId;
        }
        if (wristRollServoId > 0) {
            return wristRollServoId;
        }
        return 1;
    }

    /** 夹子是否已经配置了“合上 + 松开”两个不同角度。 */
    public boolean gripperReady() {
        return gripperEnabled && servoId > 0
                && gripperOpenPosition >= 0
                && gripperOpenPosition != gripperClosedPosition;
    }

    public static ArmConfig load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        ArmConfig config = new ArmConfig();
        if (Files.isRegularFile(path)) {
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                ArmConfig loaded = GSON.fromJson(json, ArmConfig.class);
                if (loaded != null) {
                    // 旧版配置没有 configVersion，强制按 v1 迁移：
                    // v1 默认 0–1023 满行程 + speed 800，对带旋转限位的机械臂不安全。
                    if (!json.has("configVersion")) {
                        loaded.configVersion = 1;
                    }
                    config = loaded;
                }
            } catch (Exception e) {
                Scs225ArmMod.LOGGER.warn("[SCS225] 配置读取失败，使用默认值: {}", e.toString());
            }
        }
        config.validate();
        config.save(path);
        return config;
    }

    public void save() {
        save(FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME));
    }

    private void save(Path path) {
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            Scs225ArmMod.LOGGER.warn("[SCS225] 配置保存失败: {}", e.toString());
        }
    }

    public void validate() {
        if (configVersion < 2) {
            if (minPosition == 0 && maxPosition == 1023) {
                minPosition = 200;
                maxPosition = 823;
            }
            if (speed == 800) {
                speed = 500;
            }
            configVersion = 2;
        }
        if (configVersion < 3) {
            // v2 的走路联动默认禁用肘部；整臂模式默认把 3/4/5 号都纳入。
            if (elbowServoId == 0) {
                elbowServoId = 3;
            }
            if (elbowDirection == -1) {
                elbowDirection = 1;
            }
            if (motionStepCounts == 5) {
                motionStepCounts = 3;
            }
            configVersion = 3;
        }
        if (configVersion < 4) {
            // v4：6 号夹子退出控制；4 号改成上下视角主控；W/S 增加抬升。
            configVersion = 4;
        }
        if (configVersion < 5) {
            // v5：6 号作为夹子重新接入；默认只读取/保持合上，松开角未知时不驱动。
            configVersion = 5;
        }
        if (port == null) {
            port = "AUTO";
        }
        port = port.trim();
        if (port.isEmpty()) {
            port = "AUTO";
        }
        if (servoId < 1 || servoId > 253) {
            servoId = 6;
        }
        if (baudRate < 9600 || baudRate > 4_000_000) {
            baudRate = 1_000_000;
        }

        gain = clamp(gain, 0.2, 3.0);
        minPosition = clamp(minPosition, 0, 1023);
        maxPosition = clamp(maxPosition, 0, 1023);
        if (minPosition > maxPosition) {
            int t = minPosition;
            minPosition = maxPosition;
            maxPosition = t;
        }
        if (maxPosition - minPosition < 20) {
            int center = (minPosition + maxPosition) / 2;
            minPosition = clamp(center - 10, 0, 1023);
            maxPosition = clamp(center + 10, 0, 1023);
        }
        speed = clamp(speed, 30, 3000);
        deadband = clamp(deadband, 0, 100);
        sendIntervalMs = clamp(sendIntervalMs, 10, 1000);
        maxViewJumpDegrees = clamp(maxViewJumpDegrees, 10, 180);

        baseServoId = validMotionId(baseServoId);
        extendServoId = validMotionId(extendServoId);
        elbowServoId = validMotionId(elbowServoId);
        wristPitchServoId = validMotionId(wristPitchServoId);
        wristRollServoId = validMotionId(wristRollServoId);

        // 同一 ID 不能被两个角色同时写不同目标，否则会互相打架。
        if (baseServoId > 0 && baseServoId == servoId) {
            Scs225ArmMod.LOGGER.warn("[SCS225] baseServoId 与顶端舵机 ID {} 重复，已禁用底座", servoId);
            baseServoId = 0;
        }
        if (extendServoId > 0 && (extendServoId == servoId || extendServoId == baseServoId)) {
            Scs225ArmMod.LOGGER.warn("[SCS225] extendServoId 与已有舵机重复，已禁用肩部");
            extendServoId = 0;
        }
        if (elbowServoId > 0 && (elbowServoId == servoId || elbowServoId == baseServoId || elbowServoId == extendServoId)) {
            Scs225ArmMod.LOGGER.warn("[SCS225] elbowServoId 与已有舵机重复，已禁用肘部");
            elbowServoId = 0;
        }
        if (wristPitchServoId > 0 && (wristPitchServoId == servoId || wristPitchServoId == baseServoId
                || wristPitchServoId == extendServoId || wristPitchServoId == elbowServoId)) {
            Scs225ArmMod.LOGGER.warn("[SCS225] wristPitchServoId 与已有舵机重复，已禁用腕部俯仰");
            wristPitchServoId = 0;
        }
        if (wristRollServoId > 0 && (wristRollServoId == servoId || wristRollServoId == baseServoId
                || wristRollServoId == extendServoId || wristRollServoId == elbowServoId
                || wristRollServoId == wristPitchServoId)) {
            Scs225ArmMod.LOGGER.warn("[SCS225] wristRollServoId 与已有舵机重复，已禁用腕部旋转");
            wristRollServoId = 0;
        }

        motionMinPosition = clamp(motionMinPosition, 0, 1023);
        motionMaxPosition = clamp(motionMaxPosition, 0, 1023);
        if (motionMinPosition > motionMaxPosition) {
            int t = motionMinPosition;
            motionMinPosition = motionMaxPosition;
            motionMaxPosition = t;
        }
        if (motionMaxPosition - motionMinPosition < 20) {
            int center = (motionMinPosition + motionMaxPosition) / 2;
            motionMinPosition = clamp(center - 10, 0, 1023);
            motionMaxPosition = clamp(center + 10, 0, 1023);
        }
        motionStepCounts = clamp(motionStepCounts, 1, 30);
        baseDirection = baseDirection >= 0 ? 1 : -1;
        extendDirection = extendDirection >= 0 ? 1 : -1;
        elbowDirection = elbowDirection >= 0 ? 1 : -1;

        maxYawOffsetDegrees = clamp(maxYawOffsetDegrees, 10, 150);
        maxPitchOffsetDegrees = clamp(maxPitchOffsetDegrees, 5, 80);
        maxReachOffset = clamp(maxReachOffset, 10, 400);
        maxTurnOffset = clamp(maxTurnOffset, 10, 300);
        poseStepCounts = clamp(poseStepCounts, 1, 20);
        reachLiftGain = clamp(reachLiftGain, 0.0, 1.5);
        wristPitchDirection = wristPitchDirection >= 0 ? 1 : -1;

        homingStepCounts = clamp(homingStepCounts, 1, 10);
        homingTolerance = clamp(homingTolerance, 2, 50);
        homingMaxTravel = clamp(homingMaxTravel, 20, 800);
        homingTimeoutTicks = clamp(homingTimeoutTicks, 40, 1000);
        if (!enableTorque) {
            // 扭矩关闭时舵机不会执行回位，回位只会超时；直接用当前姿态作为中心。
            homingEnabled = false;
        }

        if (homePositions == null || homePositions.length != 6) {
            int[] fixed = new int[]{512, 512, 512, 512, 512, 512};
            if (homePositions != null) {
                for (int i = 0; i < Math.min(6, homePositions.length); i++) {
                    fixed[i] = homePositions[i];
                }
            }
            homePositions = fixed;
        }
        for (int i = 0; i < 6; i++) {
            homePositions[i] = clamp(homePositions[i], 0, 1023);
        }

        gripperClosedPosition = clamp(gripperClosedPosition, 0, 1023);
        if (gripperOpenPosition >= 0) {
            gripperOpenPosition = clamp(gripperOpenPosition, 0, 1023);
        } else {
            gripperOpenPosition = -1;
        }
        gripperSpeed = clamp(gripperSpeed, 30, 3000);
        gripperStepCounts = clamp(gripperStepCounts, 1, 32);
        gripperCloseLatchTicks = clamp(gripperCloseLatchTicks, 0, 20);
        if (gripperClosedPosition == gripperOpenPosition) {
            // 两个角度相同无法区分开合；保持未知，避免抖动。
            gripperOpenPosition = -1;
        }
    }

    private static int validMotionId(int id) {
        return (id >= 0 && id <= 253) ? id : 0;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
