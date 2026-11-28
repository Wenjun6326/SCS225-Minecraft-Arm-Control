package com.scs225.arm;

import java.util.HexFormat;

/**
 * 无依赖的离线自检：协议帧、视角映射。
 * 运行：java -cp build/test-classes;build/classes com.scs225.arm.ProtocolTest
 */
public final class ProtocolTest {
    private static int passed;

    public static void main(String[] args) {
        testFrames();
        testMapping();
        testWrap();
        testApproach();
        testHomingConvergence();
        testConfigSafety();
        System.out.println("ProtocolTest: " + passed + " checks passed.");
    }

    private static void testFrames() {
        // PING 6
        assertHex("FF FF 06 02 01 F6", Scs225Bus.buildFrame(6, Scs225Bus.INST_PING));
        // READ 56, length 2
        assertHex("FF FF 06 04 02 38 02 B9",
                Scs225Bus.buildFrame(6, Scs225Bus.INST_READ, Scs225Bus.ADDR_PRESENT_POSITION, 2));
        // WRITE goal position 512, time 0, speed 800
        assertHex("FF FF 06 09 03 2A 02 00 00 00 03 20 9E",
                Scs225Bus.buildFrame(6, Scs225Bus.INST_WRITE,
                        Scs225Bus.ADDR_GOAL_POSITION, 2, 0, 0, 0, 3, 32));
        // Torque enable
        assertHex("FF FF 06 04 03 28 01 C9",
                Scs225Bus.buildFrame(6, Scs225Bus.INST_WRITE, Scs225Bus.ADDR_TORQUE_ENABLE, 1));
    }

    private static void testMapping() {
        // 90° 视角，1:1 灵敏度，SCS225 约 3.41 counts/度 → 512 + 307 = 819
        check(819, ControlMath.targetPosition(512, 90.0f, 1023.0 / 300.0, 1.0, false, 0, 1023));
        // 反向
        check(205, ControlMath.targetPosition(512, 90.0f, 1023.0 / 300.0, 1.0, true, 0, 1023));
        // 限位
        check(716, ControlMath.targetPosition(1023, -90.0f, 1023.0 / 300.0, 1.0, false, 0, 1023));
        check(307, ControlMath.targetPosition(0, 90.0f, 1023.0 / 300.0, 1.0, false, 0, 1023));
        // 2 倍灵敏度
        check(1023, ControlMath.targetPosition(512, 90.0f, 1023.0 / 300.0, 2.0, false, 0, 1023));

        // 增量式：一次 +2° 只走约 6.82 counts，不会因为 yaw 过 ±180° 而甩满行程。
        checkDouble(6.82, ControlMath.positionStep(2.0f, 1023.0 / 300.0, 1.0, false));
        checkDouble(-6.82, ControlMath.positionStep(2.0f, 1023.0 / 300.0, 1.0, true));
        // 增量累计到上限后停住
        int incremental = 1010;
        incremental = ControlMath.targetPosition(incremental, 10.0f, 1023.0 / 300.0, 1.0, false, 200, 1023);
        check(1023, incremental);
    }

    private static void testWrap() {
        checkFloat(180.0f, ControlMath.wrapDegrees(180.0f));
        checkFloat(-170.0f, ControlMath.wrapDegrees(190.0f));
        checkFloat(170.0f, ControlMath.wrapDegrees(-190.0f));
        checkFloat(0.0f, ControlMath.wrapDegrees(360.0f));
    }

    private static void testApproach() {
        // 限速靠近，并夹在限位内。
        checkDouble(4.0, ControlMath.approach(0, 10, 4, 0, 100));
        checkDouble(10.0, ControlMath.approach(9, 10, 4, 0, 100));
        checkDouble(100.0, ControlMath.approach(95, 200, 10, 0, 100));
        checkDouble(20.0, ControlMath.approach(30, -50, 10, 20, 100));
    }

    private static void testHomingConvergence() {
        // 最大允许回位距离 260 counts，按 2 counts/tick 必须在默认 200 tick 内到位。
        double value = 512 - 260;
        for (int i = 0; i < 200; i++) {
            value = ControlMath.approach(value, 512, 2, 200, 823);
        }
        checkDouble(512.0, value);
    }

    private static void testConfigSafety() {
        // 旧版 0-1023 / speed 800 的配置必须迁移到安全默认值。
        ArmConfig old = new ArmConfig();
        old.configVersion = 1;
        old.minPosition = 0;
        old.maxPosition = 1023;
        old.speed = 800;
        old.validate();
        check(200, old.minPosition);
        check(823, old.maxPosition);
        check(500, old.speed);
        check(5, old.configVersion);

        // 限位跨度太小时，围绕中心扩到至少 20 counts，而不是重置成满行程。
        ArmConfig narrow = new ArmConfig();
        narrow.minPosition = 500;
        narrow.maxPosition = 510;
        narrow.validate();
        check(495, narrow.minPosition);
        check(515, narrow.maxPosition);

        // speed=0 在 SCS 协议里可能是“最大速度”，必须兜底到 30。
        ArmConfig zeroSpeed = new ArmConfig();
        zeroSpeed.speed = 0;
        zeroSpeed.validate();
        check(30, zeroSpeed.speed);

        // 整臂：默认 1/2/3/4/5/6 全部启用；与顶端 ID 冲突时自动禁用。
        ArmConfig motion = new ArmConfig();
        check(1, motion.baseServoId);
        check(2, motion.extendServoId);
        check(3, motion.elbowServoId);
        check(4, motion.wristPitchServoId);
        check(5, motion.wristRollServoId);
        check(6, motion.servoId);
        check(6, motion.homePositions.length);
        check(512, motion.homePositions[0]);
        motion.baseServoId = 6; // 与顶端舵机冲突
        motion.motionStepCounts = 0;
        motion.validate();
        check(0, motion.baseServoId);
        check(1, motion.motionStepCounts);

        // 1.0Beta 的 v2 配置：肘部禁用、旧方向/步长，升级到 v3 后应纳入整臂。
        ArmConfig v2 = new ArmConfig();
        v2.configVersion = 2;
        v2.elbowServoId = 0;
        v2.elbowDirection = -1;
        v2.motionStepCounts = 5;
        v2.validate();
        check(3, v2.elbowServoId);
        check(1, v2.elbowDirection);
        check(3, v2.motionStepCounts);
        check(5, v2.configVersion);

        // 1.3：6 号夹子退出控制，连接用 1 号底座；4 号有独立方向。
        ArmConfig arm13 = new ArmConfig();
        check(1, arm13.primaryServoId());
        checkDouble(0.6, arm13.reachLiftGain);
        check(1, arm13.wristPitchDirection);
        arm13.wristPitchDirection = 0;
        arm13.validate();
        check(1, arm13.wristPitchDirection);

        // 6 号夹子：合上角 451，松开角未知时不驱动；两个角相同也视为未知。
        ArmConfig grip = new ArmConfig();
        check(451, grip.gripperClosedPosition);
        check(701, grip.gripperOpenPosition);
        checkBoolean(true, grip.gripperReady());
        grip.gripperOpenPosition = 451;
        grip.validate();
        check(-1, grip.gripperOpenPosition);
        checkBoolean(false, grip.gripperReady());

        // 扭矩关闭时不会执行回位，配置层直接禁用 homing，避免 10 秒超时。
        ArmConfig noTorque = new ArmConfig();
        noTorque.enableTorque = false;
        noTorque.homingEnabled = true;
        noTorque.validate();
        checkBoolean(false, noTorque.homingEnabled);
    }

    private static void assertHex(String expected, byte[] actual) {
        String hex = HexFormat.ofDelimiter(" ").withUpperCase().formatHex(actual);
        if (!expected.equals(hex)) {
            throw new AssertionError("frame mismatch\nexpected: " + expected + "\nactual:   " + hex);
        }
        passed++;
    }

    private static void check(int expected, int actual) {
        if (expected != actual) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
        passed++;
    }

    private static void checkBoolean(boolean expected, boolean actual) {
        if (expected != actual) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
        passed++;
    }

    private static void checkFloat(float expected, float actual) {
        if (Math.abs(expected - actual) > 0.001f) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
        passed++;
    }

    private static void checkDouble(double expected, double actual) {
        if (Math.abs(expected - actual) > 0.01) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
        passed++;
    }
}
