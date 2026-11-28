# Changelog

## 1.5 — 2026-11-28

正式版。加入客户端调试命令，方便在游戏里排查串口。

### 新增命令

- `/scs225 debug com`：列出当前所有串口、描述、厂商、USB 序列号、VID:PID、打开状态和当前配置端口。
- `/scs225 com <数字>`：选择 `COM<数字>`，写入 `scs225_arm.json`；正在控制时先停止，重新 Ctrl+G 连接。
- 端口列表用 jSerialComm；Windows 下 jSerialComm 枚举不到时，用注册表 `SERIALCOMM` 兜底列出 COM 名。
- 端口被 `FD.exe` / 串口助手占用时，命令仍可显示端口信息；连接前需关闭占用程序。

### 其他

- 版本 `1.5.0+26.1`。
- 52 项离线自检。
- 配置结构不变（configVersion 5）。

## 1.4 — 2026-11-28

正式版。把 6 号夹子重新接入，但只做开合，不参与整臂姿态。

### 变更

- **6 号夹子**：合上 `451`、松开 `701`（实机实测）。
- 玩家破坏方块时合上；停止破坏后保持 3 tick 再松开。
- 触发条件：`gameMode.isDestroying()`，或左键对着方块（兼容瞬间破坏）。
- 启动时读取 6 号当前位置，先预置目标再使能扭矩；**不参与回位**。
- 夹子有独立的 `gripperSpeed` / `gripperStepCounts`，不会瞬间夹合。
- 夹子不参与堵转判定，避免夹住方块时误停整臂。
- 新增配置：`gripperClosedPosition`、`gripperOpenPosition`、`gripperSpeed`、`gripperStepCounts`、`gripperCloseLatchTicks`、`gripperEnabled`、`gripperCloseOnBreak`。
- 配置版本升到 5。
- 实机开合测试：`701→600→500→451→550→650→701`，闭合到 `453`、打开到 `698`，无堵转。
- 版本 `1.4.0+26.1`，GitHub Release `v1.4`，GitHub Packages `com.scs225:scs225-arm:1.4.0`。

### 说明

- 6 号仍然不参与视角/WASD；夹子只响应破坏方块。
- 夹住物体时仍可能堵转；异响/发热立即断电。
- 游戏内“破坏方块触发”已实现，但未做长时间游戏内验证。

## 1.3 — 2026-11-28

正式版。按实机（COM9，1–5 号在线，模型号 2339）调整动作。

### 变更

- **6 号夹子退出控制**：不读、不写、不回位、不使能扭矩；连接验证改用 1 号底座。
- **上下视角改由 4 号腕俯仰主控**，2 号肩/3 号肘只做 0.35 / 0.25 的辅助。
- **W/S 不再只前伸**：新增 `reachLiftGain`（默认 0.6），肩/肘/腕在伸展时叠加抬升。
- 新增 `wristPitchDirection`：4 号随上下视角的方向可单独翻转。
- 配置版本升到 4；旧配置自动迁移，6 号退出控制。
- `minPosition` / `maxPosition` 仅为旧 6 号字段，1.3 起不再使用。
- 实机小步验证：1/2/4/5 号按新映射运动，6 号全程未发指令；3 号接近限位、动作较小。
- 版本 `1.3.0+26.1`，GitHub Release `v1.3`（正式版）。
- GitHub Packages `com.scs225:scs225-arm:1.3.0`。

### 说明

- 仍建议第一次低速、短按；方向若仍有个别轴相反，用 `invert` / `pitchInvert` / `wristPitchDirection` / `extendDirection` / `baseDirection` 微调。
- 实机未做完整大幅动作测试，软件限位不是机械限位。

## 1.2Beta — 2026-11-28

发布与整臂控制版本。

### 新增

- 整臂六轴协调控制：视角左右 → 1/5/6，视角上下 → 2/3/4，W/S → 伸展，A/D → 转向。
- `homePositions`：1–6 号舵机可配置初始角度；开始控制先缓慢回位，到位后开放控制。
- 回位安全检查：`homingMaxTravel`、`homingTolerance`、`homingTimeoutTicks`。
- 整臂姿态上限：`maxYawOffsetDegrees`、`maxPitchOffsetDegrees`、`maxReachOffset`、`maxTurnOffset`。
- 所有关节统一 `poseStepCounts` 限速；限位、堵转、读位置失败保护。
- GitHub Packages Maven 包：`com.scs225:scs225-arm:1.2.0`。
- GitHub Actions 发布工作流：`.github/workflows/publish-package.yml`。
- 1.2.0 jar：`dist/SCS225-ArmControl-1.2.0+26.1.jar`。

### 说明

- GitHub Release：`v1.2Beta`（Pre-release）。
- jar 内部构建版本：`1.2.0+26.1`。
- 尚未在真实机械臂上做完整动作实测，第一次务必低速、手放电源开关。

## 1.1Beta — 2026-11-28

整臂姿态 + 初始角度版本。

### 新增

- `homePositions`：1–6 号舵机的初始角度（默认 512）。
- 开始控制时先按 `homingStepCounts` 缓慢回到初始角度，到位后才开放视角控制。
- 视角改成整臂姿态：
  - 左右视角 → 底座 1、腕旋转 5、顶端 6；
  - 上下视角 → 肩部 2、肘部 3、腕俯仰 4；
  - W/S → 肩/肘/腕伸展偏移；
  - A/D → 底座/顶端转向偏移。
- 所有关节共用 `poseStepCounts` 限速，整臂一起平滑移动。
- `maxYawOffsetDegrees` / `maxPitchOffsetDegrees` 限制视角累计角度，避免无限转。
- `maxReachOffset` / `maxTurnOffset` 限制 W/S、A/D 偏移。
- 回位前检查当前位置与初始角度距离（`homingMaxTravel`），太远拒绝自动回位。

### 安全

- 每个关节独立限位；到限位只夹住。
- 回位超时、堵转、连续读不到位置都会停止控制。
- 先预置当前位置为目标，再使能扭矩。
- 速度禁止 0。

### 已知限制

- 整臂姿态是保守的程序化映射，不是针对某台机械臂的精确逆运动学；必须按实际机械臂校正 ID、初始角度、方向和限位。
- 尚未在真实机械臂上做完整动作实测。

## 1.0Beta — 2026-11-28

首个 Beta 版本。

### 功能

- Minecraft 26.1 / Fabric 客户端模组。
- `Ctrl+G` 开始/停止控制，聊天栏显示 `[开始控制]` / `[停止控制]`。
- 鼠标视角增量控制 6 号 SCS225 舵机。
- `W/S` 驱动肩部（默认 2 号）前伸/后收。
- `A/D` 驱动底座（默认 1 号）左右转。
- 可选 `elbowServoId` 让 3 号肘部配合前伸。
- 支持 `AUTO` 扫描串口或固定 `COMx`。
- 配置 `config/scs225_arm.json`。

### 安全

- 增量式视角映射，避免 yaw 跨 ±180° 时舵机甩满行程。
- 视角/联动关节独立软件限位。
- 到限位后只夹住，不继续累计。
- 视角舵机到限位继续硬转 1 秒自动停止。
- 任意关节目标差 15 counts 以上且 2 秒不动 → 堵转停止。
- 任意关节连续 2 秒读不到位置 → 停止。
- 开始前读取所有关节位置，任一超限拒绝启动。
- 确认安全后先把目标预置为当前位置，再使能扭矩。
- 速度禁止 0（SCS 协议里 0 常表示最大速度），最低 30。

### 已知限制

- 尚未在真实机械臂上做完整动作实测。
- 默认 1/2/3/6 号布局是常见布局，必须按实际机械臂校正 ID/方向/限位。
- 不同固件 SCS225 的型号号可能不同（225、35 等），模组按位置范围 0–1023 兼容。
