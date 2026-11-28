package com.scs225.arm;

/**
 * 纯数学部分，不依赖 Minecraft，便于离线测试。
 */
public final class ControlMath {
    private ControlMath() {
    }

    /** 把任意角度折算到 (-180, 180]，避免玩家转头一圈后视角跳变。 */
    public static float wrapDegrees(float degrees) {
        float d = degrees % 360.0f;
        if (d > 180.0f) {
            d -= 360.0f;
        } else if (d <= -180.0f) {
            d += 360.0f;
        }
        return d;
    }

    /**
     * 由“当前目标位置 + 本 tick 视角增量”算出目标位置。
     * 注意：这里只加“增量”，不是“相对开始视角的绝对角度”，
     * 所以玩家一直转视角不会因为 yaw 从 +180 跳到 -180 而让舵机反向甩满行程。
     *
     * @param current          当前目标位置
     * @param deltaDegrees     本 tick 的视角增量（度，通常很小）
     * @param countsPerDegree  舵机每度对应的计数（SCS225 约 3.41）
     * @param gain             灵敏度倍率
     * @param invert           是否反向
     * @param min              软件下限
     * @param max              软件上限
     */
    public static int targetPosition(int current, float deltaDegrees, double countsPerDegree,
                                     double gain, boolean invert, int min, int max) {
        long target = Math.round(current + positionStep(deltaDegrees, countsPerDegree, gain, invert));
        return (int) Math.max(min, Math.min(max, target));
    }

    /** 本 tick 视角增量对应的舵机计数增量（未钳位）。 */
    public static double positionStep(float deltaDegrees, double countsPerDegree, double gain, boolean invert) {
        double counts = deltaDegrees * countsPerDegree * gain;
        return invert ? -counts : counts;
    }

    /**
     * 把 current 朝 desired 移动最多 maxStep，并夹在 [min,max] 内。
     * 所有关节共用这个限速函数，保证整臂一起平滑移动，不会单个关节突然甩过去。
     */
    public static double approach(double current, double desired, double maxStep, int min, int max) {
        double target = Math.max(min, Math.min(max, desired));
        double diff = target - current;
        if (Math.abs(diff) <= maxStep) {
            return target;
        }
        return current + Math.signum(diff) * maxStep;
    }
}
