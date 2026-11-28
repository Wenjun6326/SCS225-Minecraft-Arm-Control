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

    /** 配置版本，用于把旧版 0–1023 满行程配置迁移到安全默认值。 */
    public int configVersion = 2;

    /** "AUTO" 表示自动扫描串口；也可以写 "COM5" / "/dev/ttyUSB0"。 */
    public String port = "AUTO";
    /** SCS225 默认 1,000,000。 */
    public int baudRate = 1_000_000;
    /** 机械臂最顶端的 6 号舵机。 */
    public int servoId = 6;

    /** true：必须按住 Ctrl 再按绑定的 G 键；false：单按 G 即可。 */
    public boolean requireCtrl = true;
    /** "yaw"（左右转头）或 "pitch"（上下看）。 */
    public String axis = "yaw";
    /** 灵敏度倍率；1.0 表示视角转 1°，舵机也按 countsPerDegree 转 1°。 */
    public double gain = 1.0;
    /** SCS225：1023 个计数 / 约 300° = 3.41 counts/度。 */
    public double countsPerDegree = 1023.0 / 300.0;
    /** 方向反了就把这里改成 true。 */
    public boolean invert = false;

    /** 软件限位（防止撞机械限位）。默认 200–823 约 ±90°，第一次使用请按实际行程改小。 */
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
    /** 一直朝限位方向硬转多少 tick 后自动停止（20 tick = 1 秒）。 */
    public int limitHoldStopTicks = 20;

    /** 连接时是否自动打开扭矩（舵机才能受控保持）。 */
    public boolean enableTorque = true;
    /** 是否在物品栏上方显示当前目标位置。 */
    public boolean showActionBar = true;

    // ---- 走路联动（W/S 前伸、A/D 左右转）----
    /** 总开关；关掉后仍保留 Ctrl+G 视角控制 6 号舵机。 */
    public boolean enableWalkControl = true;
    /** 1 号舵机：底座左右转。填 0 可禁用。 */
    public int baseServoId = 1;
    /** 2 号舵机：肩部前伸。填 0 可禁用。 */
    public int extendServoId = 2;
    /** 3 号舵机：肘部。默认 0（禁用）；如果你的机械臂肘部要配合前伸，改成 3。 */
    public int elbowServoId = 0;
    /** 走路联动关节的通用安全限位（会同时用于 1/2/3 号舵机）。 */
    public int motionMinPosition = 200;
    public int motionMaxPosition = 823;
    /** 每 tick 走多少 counts（20 tick = 1 秒）。默认 5，约 100 counts/秒。 */
    public int motionStepCounts = 5;
    /** 方向 ±1；装反了就改符号。 */
    public int baseDirection = 1;
    public int extendDirection = 1;
    public int elbowDirection = -1;

    public boolean isAutoPort() {
        return port == null || port.isBlank() || "AUTO".equalsIgnoreCase(port.trim());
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
        if (axis == null || !"pitch".equalsIgnoreCase(axis.trim())) {
            axis = "yaw";
        } else {
            axis = "pitch";
        }
        gain = clamp(gain, 0.05, 10.0);
        countsPerDegree = clamp(countsPerDegree, 0.05, 100.0);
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
        limitHoldStopTicks = clamp(limitHoldStopTicks, 10, 400);

        baseServoId = validMotionId(baseServoId);
        extendServoId = validMotionId(extendServoId);
        elbowServoId = validMotionId(elbowServoId);
        // 同一 ID 不能被两个角色同时写不同目标，否则会互相打架。
        if (baseServoId > 0 && baseServoId == servoId) {
            Scs225ArmMod.LOGGER.warn("[SCS225] baseServoId 与视角舵机 ID {} 重复，已禁用底座联动", servoId);
            baseServoId = 0;
        }
        if (extendServoId > 0 && (extendServoId == servoId || extendServoId == baseServoId)) {
            Scs225ArmMod.LOGGER.warn("[SCS225] extendServoId 与已有舵机重复，已禁用前伸联动");
            extendServoId = 0;
        }
        if (elbowServoId > 0 && (elbowServoId == servoId || elbowServoId == baseServoId || elbowServoId == extendServoId)) {
            Scs225ArmMod.LOGGER.warn("[SCS225] elbowServoId 与已有舵机重复，已禁用肘部联动");
            elbowServoId = 0;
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
