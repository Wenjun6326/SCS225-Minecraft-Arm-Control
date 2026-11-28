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
        check(2, old.configVersion);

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

        // 走路联动：默认 1/2 号启用、3 号禁用；与视角 ID 冲突时自动禁用。
        ArmConfig motion = new ArmConfig();
        check(1, motion.baseServoId);
        check(2, motion.extendServoId);
        check(0, motion.elbowServoId);
        motion.baseServoId = 6; // 与视角舵机冲突
        motion.motionStepCounts = 0;
        motion.validate();
        check(0, motion.baseServoId);
        check(1, motion.motionStepCounts);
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
