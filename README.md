# SCS225 机械臂 Minecraft 控制模组

![SCS225 Arm Controller](docs/icon.png)

**版本：1.5 正式版**

> GitHub 发布标签为 `v1.5`；jar 内部构建版本为 `1.5.0+26.1`（Minecraft 26.1 构建号）。

面向 **Minecraft 26.1 / Fabric** 的客户端模组：在游戏里按 **Ctrl+G** 开始控制，聊天栏出现 **`[开始控制]`**，机械臂先缓慢回到配置的**初始角度**，然后：

- **鼠标左右转视角**：1 号底座转，5 号腕旋转少量跟随；
- **鼠标上下看**：4 号腕俯仰主控，2 号肩、3 号肘少量辅助；
- **W / S**：整条手臂前伸/后收，同时增加**抬升**分量，不再只往一个方向伸；
- **A / D**：底座左右转；
- **6 号夹子**：破坏方块时合上，停止破坏后延时松开；合上 `451`、松开 `701`；
- 再按一次 Ctrl+G 停止。

> 默认关节布局：**1 号底座、2 号肩部、3 号肘部、4 号腕俯仰、5 号腕旋转、6 号夹子（开合）**。这些 ID、初始角度、夹子角度和方向都可以在配置里改。机械臂的供电、总线接线和各舵机 ID 需要事先配置好。

## 下载

- 构建好的模组：[SCS225-ArmControl-1.5.0+26.1.jar](<dist/SCS225-ArmControl-1.5.0+26.1.jar>)
- GitHub Release：[v1.5](https://github.com/Wenjun6326/SCS225-Minecraft-Arm-Control/releases/tag/v1.5)
- 仓库：<https://github.com/Wenjun6326/SCS225-Minecraft-Arm-Control>
- 源码：本仓库 `src/`，构建脚本 `build.ps1`

## GitHub Packages

构建产物同时发布到 GitHub Packages（Maven）：

```text
com.scs225:scs225-arm:1.5.0
```

仓库地址：

```text
https://maven.pkg.github.com/Wenjun6326/SCS225-Minecraft-Arm-Control
```

包页面：<https://github.com/Wenjun6326/SCS225-Minecraft-Arm-Control/packages>

> 这是模组构建产物的归档包，不是带 Minecraft/Fabric 依赖的通用 Java 库。发布由 `.github/workflows/publish-package.yml` 完成。

---

## 1. 环境要求

| 项目 | 版本 |
| --- | --- |
| Minecraft | 26.1（26.1.x 也可，模组声明 `~26.1`） |
| Fabric Loader | 0.19.3 或更高 |
| Fabric API | 0.153.0+26.1.2（已安装） |
| Java | 25 |
| 舵机 | Feetech SCS225 兼容；默认 ID 1 底座、2 肩、3 肘、4 腕俯仰、5 腕旋转、6 夹子（451 合 / 701 松）；1,000,000 波特率 |

模组是**客户端模组**：服务器不需要安装，单人/多人服务器都能用（控制的是你电脑上的串口）。

---

## 2. 安装

把桌面上的：

```text
SCS225-ArmControl-1.5.0+26.1.jar
```

放进对应版本的 `mods` 文件夹。

你的 PCL 版本隔离目录是：

```text
D:\Minecraft\.minecraft\versions\26.1-Fabric 0.19.3\mods\
```

如果使用非隔离的 `.minecraft`，则放到：

```text
%APPDATA%\.minecraft\mods\
```

启动游戏，进入任意世界。在 **选项 → 控制 → 按键绑定** 里可以看到：

```text
开始/停止 SCS225 机械臂控制 (Ctrl+G)
```

默认绑定 `G`，但模组要求**按住 Ctrl** 再按 G 才会触发，所以实际快捷键是 **Ctrl+G**。

---

## 3. 接线（重要）

SCS 系列是**半双工串行总线**，不是普通 PWM 舵机：

- 舵机电源：独立 6–8.4V（按 SCS225 规格），**不要**从 USB 转串口取电。
- USB 转 TTL / URT-1 的 **GND 必须和舵机电源 GND 共地**。
- 总线：舵机的 `TX/RX`（或 `D/R`）接到转接板的半双工总线端；多舵机并联，ID 不能重复。
- 1–6 号舵机 ID 必须正确（用 Feetech 调试工具或 FTServo_Python 改 ID）。6 号夹子默认合上 `451`、松开 `701`；不一致就在配置里改。
- 默认波特率 `1000000`；如果改过，模组配置里的 `baudRate` 也要改。
- 第一次测试请**降低速度**（`speed` 改成 300–500），并把手放在电源开关上。

> 普通的 USB-TTL（只有 TX/RX 分开的）不一定能直接驱动半双工总线；推荐用 Feetech URT-1 或带方向控制的 SCS 总线转接板。

---

## 4. 使用

1. 进入世界，确认 1–6 号舵机上电、串口插好，机械臂周围没有障碍物；6 号夹子保持能自由开合。
2. 按住 **Ctrl**，按 **G**。
3. 聊天栏立即出现：

   ```text
   [开始控制]
   ```

4. 模组自动扫描串口（或使用配置里的固定端口），连接成功后会显示五个控制关节的当前位置：

   ```text
   [已连接] COM5 @ 1000000 · model 35 · 底座:512  肩部:512  肘部:512  腕俯仰:512  腕旋转:512
   ```

5. 随后进入**初始角度回位**：

   ```text
   [初始化] 正在缓慢回到配置的初始角度...
   ```

   五个控制关节按 `homingStepCounts` 一起缓慢移动到 `homePositions`。到齐后显示：

   ```text
   [已就位] 初始角度完成，可以开始用视角控制整臂
   ```

6. **鼠标左右转视角**：1 号底座转，5 号腕旋转少量跟随。<br>
   **鼠标上下看**：4 号腕俯仰主控，2 号肩、3 号肘少量辅助。<br>
   物品栏上方显示五个关节目标位置：

   ```text
   SCS225 B:512 S:480 E:540 P:500 R:512
   ```

7. **W / S**：整条手臂前伸/后收，同时抬高/降低（`reachLiftGain`）。<br>
   **A / D**：底座向左 / 向右转。<br>
   玩家会正常走路，机械臂跟着做动作；**6 号夹子在破坏方块时合上，停止后松开**。

8. 再按一次 **Ctrl+G** 停止：

   ```text
   [停止控制]
   ```

9. 停止后舵机保持最后位置（扭矩通常仍然使能）。如果要让机械臂完全松手，请切断舵机电源或用调试工具关闭扭矩。

### 整臂动作规划

6 号夹子只做开合，不参与整臂姿态。视角和 W/S 驱动 1–5 号：

| 输入 | 关节动作 |
| --- | --- |
| 视角左右（`yawOffset`，最大 ±`maxYawOffsetDegrees`） | 1 号底座主转，5 号腕旋转少量跟随 |
| 视角上下（`pitchOffset`，最大 ±`maxPitchOffsetDegrees`） | **4 号腕俯仰主控**，2 号肩、3 号肘少量辅助抬升 |
| W/S（`reachOffset`，最大 ±`maxReachOffset`） | 2/3/4 一起做“前伸 + 抬升”，由 `reachLiftGain` 控制抬多少 |
| A/D（`turnOffset`，最大 ±`maxTurnOffset`） | 1 号底座左右转 |

- 4 号是上下视角的主关节：`wristPitch += pitchCounts × wristPitchDirection`。
- 2/3 只做 0.35 / 0.25 的辅助，避免整条手臂一起大幅折。
- W/S 不再只把肩往前送：`lift = reachOffset × reachLiftGain`，肩、肘、腕都叠加抬升分量。
- 所有关节用同一个 `poseStepCounts` 限速，一起平滑移动。
- 6 号夹子：`gameMode.isDestroying()` 或左键对着方块时合上；停止后保持 `gripperCloseLatchTicks` 再松开。
- 每个关节都夹在软件限位内；到限位只夹住。

### 安全保护

- 开始前读取五个控制关节位置；任一关节超出软件限位、或初始角度不在限位内，**拒绝启动**。
- 如果当前位置离初始角度超过 `homingMaxTravel`，**拒绝自动回位**，要求先手动摆近，避免大范围扫动。
- 回位超时、任意关节堵转、连续 2 秒读不到位置，都会停止控制。
- 任意关节目标差 15 counts 以上且连续 2 秒实际几乎不动 → 判定堵转并停止。
- 单个 tick 视角变化超过 45°（传送、重生、切维度）立即停止。
- 所有位置确认安全后，先把目标预置成当前位置，再使能扭矩，避免旧目标冲位。
- 串口读写在后台线程执行，不会卡渲染。

> ⚠️ **软件限位不是机械限位。** 默认 `200–823` 只是保守起点（约 ±90°），必须按你这台机械臂每个关节的**实际安全行程**改小，并在机械极限内侧再留 10–20 counts 余量。

### ⚠️ 第一次使用前必须做

1. **先不要用模组转满行程。** 用 Feetech 调试工具或手动方式确认 **1–5 号**每个关节能转到哪里，记下安全位置；6 号夹子已实测合上 `451`、松开 `701`。
2. 把 `motionMinPosition` / `motionMaxPosition` 设成 1–5 号的通用安全范围，各留 10–20 counts。`minPosition` / `maxPosition` 是旧 6 号字段，1.4 起不再使用。
3. 把 `homePositions` 的前五个值设成每个关节的安全初始角度（索引 5 的 6 号值不参与回位）。夹子角用 `gripperClosedPosition` / `gripperOpenPosition`。
4. 第一次用 `speed: 300`、`gain: 0.5`、`poseStepCounts: 2`、`homingStepCounts: 2`、`motionStepCounts: 2`，手放在电源开关上。
5. 先观察回位动作；如果某个关节方向反了或往障碍物转，立即断电并调整方向/初始角度。
6. 出现异响、卡顿、舵机发热或顶住限位，**立即断电**。软件保护不能替代硬件限位/急停。

> **校准方法**：关闭对应舵机扭矩，手动把关节转到左、右机械极限，用 Feetech 调试工具或 `FTServo_Python` 的 `scan_scs225_positions.py` 读出 `L` / `R`；1–5 号取安全范围交集设 `motionMinPosition` / `motionMaxPosition`，再把 `homePositions` 前五位设在这些范围内。不要直接把 `0` / `1023` 填进去。

---

### 6 号夹子

- 合上角度 `451`，松开角度 `701`（已实机测试）。
- 玩家破坏方块时合上；停止破坏后保持 3 tick 再松开。
- 触发条件：`gameMode.isDestroying()`，或左键对着方块（兼容瞬间破坏）。
- 启动时读取 6 号当前位置，先把目标预置成当前位置，再使能扭矩；**不参与回位**。
- 夹子使用独立的 `gripperSpeed` / `gripperStepCounts`，不会瞬间夹合。
- 夹子不参与堵转判定，避免夹住方块时误停整臂；但夹住物体仍可能堵转，异响/发热立即断电。
- 实机开合测试：`701→600→500→451→550→650→701`，实测闭合到 `453`、打开到 `698`，无堵转。

## 5. 调试命令

在游戏聊天框输入（客户端命令，不需要管理员）：

### 列出所有串口

```text
/scs225 debug com
```

输出示例：

```text
[SCS225] 串口 1 个 · 配置=AUTO
* COM5 | USB-Enhanced-SERIAL CH343 (COM5) | wch.cn | SN 5B3D043783 | 1A86:55D3
用法: /scs225 com <数字>，例如 /scs225 com 5 选择 COM5
```

每行包含：

- 端口名（`COM5`）
- 系统描述
- 厂商
- USB 序列号
- VID:PID
- 是否已打开
- `*` 表示配置里当前选择的端口

### 选择端口

```text
/scs225 com 5
```

等价于选择 `COM5`，会**写入配置文件**：

```json
"port": "COM5"
```

- 如果正在控制/连接，会先停止控制，再切换端口；重新按 `Ctrl+G` 连接。
- 选择的端口必须当前存在，否则提示先执行 `/scs225 debug com`。
- 改回自动扫描：把配置里的 `port` 改成 `"AUTO"`，或重新生成配置。
- 端口被 `FD.exe` / 串口助手占用时，可能列出但打不开；先关闭占用程序。

## 6. 配置文件

首次启动后生成：

```text
D:\Minecraft\.minecraft\versions\26.1-Fabric 0.19.3\config\scs225_arm.json
```

（非隔离版本则是 `%APPDATA%\.minecraft\config\scs225_arm.json`。）

默认内容：

```json
{
  "configVersion": 4,
  "port": "AUTO",
  "baudRate": 1000000,
  "servoId": 6,
  "requireCtrl": true,
  "gain": 1.0,
  "invert": false,
  "pitchInvert": false,
  "minPosition": 200,
  "maxPosition": 823,
  "speed": 500,
  "deadband": 2,
  "sendIntervalMs": 50,
  "maxViewJumpDegrees": 45,
  "enableTorque": true,
  "showActionBar": true,
  "baseServoId": 1,
  "extendServoId": 2,
  "elbowServoId": 3,
  "wristPitchServoId": 4,
  "wristRollServoId": 5,
  "motionMinPosition": 200,
  "motionMaxPosition": 823,
  "motionStepCounts": 3,
  "baseDirection": 1,
  "extendDirection": 1,
  "elbowDirection": 1,
  "maxYawOffsetDegrees": 90,
  "maxPitchOffsetDegrees": 45,
  "maxReachOffset": 150,
  "maxTurnOffset": 80,
  "poseStepCounts": 4,
  "reachLiftGain": 0.6,
  "wristPitchDirection": 1,
  "gripperClosedPosition": 451,
  "gripperOpenPosition": 701,
  "gripperSpeed": 300,
  "gripperStepCounts": 8,
  "gripperCloseLatchTicks": 3,
  "gripperEnabled": true,
  "gripperCloseOnBreak": true,
  "homePositions": [512, 512, 512, 512, 512, 512],
  "homingEnabled": true,
  "homingStepCounts": 2,
  "homingTolerance": 10,
  "homingMaxTravel": 260,
  "homingTimeoutTicks": 200,
  "enableWalkControl": true
}
```

| 字段 | 说明 |
| --- | --- |
| `configVersion` | 内部配置版本，不要改；旧版会自动迁移。 |
| `port` | `"AUTO"` 自动扫描所有串口；也可写 `"COM5"`、`"/dev/ttyUSB0"`。 |
| `baudRate` | SCS225 默认 `1000000`。 |
| `servoId` | 6 号夹子 ID，默认 `6`。夹子只做开合，不参与整臂姿态。 |
| `requireCtrl` | `true` 时必须 Ctrl+G；改成 `false` 后单按 G 也能切换。 |
| `gain` | 整臂姿态灵敏度，默认 `1.0`；太大就 `0.5`。 |
| `invert` | 视角左右方向反了改 `true`。 |
| `pitchInvert` | 视角上下方向反了改 `true`。 |
| `minPosition` / `maxPosition` | 旧 6 号夹子限位；1.4 起**不再使用**，保留兼容。 |
| `speed` | 30–3000，越小越慢越稳；默认 `500`，第一次建议 `300`–`500`。**不要填 0**：SCS 协议里 0 往往表示最大速度。 |
| `deadband` | 目标变化小于该值不发指令，抑制抖动。 |
| `sendIntervalMs` | 发送间隔，默认 50ms（20Hz）。 |
| `maxViewJumpDegrees` | 单 tick 视角突变阈值，默认 `45`；超过就停止控制。 |
| `enableTorque` | 1–6 号位置确认安全后，自动写扭矩使能 `1`（含夹子，保持在当前角度）。设为 `false` 时也会自动禁用回位。 |
| `showActionBar` | 是否显示物品栏上方的关节位置提示。 |
| `baseServoId` | 底座 ID，默认 `1`；填 `0` 禁用。 |
| `extendServoId` | 肩部 ID，默认 `2`；填 `0` 禁用。 |
| `elbowServoId` | 肘部 ID，默认 `3`；填 `0` 禁用。 |
| `wristPitchServoId` | 腕俯仰 ID，默认 `4`；填 `0` 禁用。**上下视角的主关节**。 |
| `wristRollServoId` | 腕旋转 ID，默认 `5`；填 `0` 禁用。 |
| `motionMinPosition` / `motionMaxPosition` | 1–5 号关节的通用安全限位，默认 `200`–`823`。 |
| `motionStepCounts` | W/S/A/D 每 tick 改变多少 counts 偏移，默认 `3`。 |
| `baseDirection` | A/D 转向方向 `±1`；反了改 `-1`。 |
| `extendDirection` | W/S 伸展/抬升方向 `±1`；反了改 `-1`。 |
| `elbowDirection` | 肘部俯仰/抬升方向 `±1`；默认 `1`。 |
| `maxYawOffsetDegrees` | 视角左右累计上限，默认 `90°`；到上限后底座不再继续转。 |
| `maxPitchOffsetDegrees` | 视角上下累计上限，默认 `45°`。 |
| `maxReachOffset` | W/S 伸展偏移上限，默认 `150` counts。 |
| `maxTurnOffset` | A/D 转向偏移上限，默认 `80` counts。 |
| `poseStepCounts` | 每个 tick 所有关节最多移动多少 counts，默认 `4`；越小越慢越稳。 |
| `reachLiftGain` | W/S 的抬升比例，默认 `0.6`；越大越往上抬，`0` 表示纯前伸。 |
| `wristPitchDirection` | 4 号腕俯仰随上下视角的方向 `±1`；反了改 `-1`。 |
| `gripperClosedPosition` | 夹子合上角度，默认 `451`。 |
| `gripperOpenPosition` | 夹子松开角度，默认 `701`；填 `-1` 表示未知，夹子不动作。 |
| `gripperSpeed` | 夹子动作速度，默认 `300`。 |
| `gripperStepCounts` | 夹子每 tick 最多移动多少 counts，默认 `8`。 |
| `gripperCloseLatchTicks` | 停止破坏后保持合上的 tick 数，默认 `3`。 |
| `gripperEnabled` | 是否启用 6 号夹子控制。 |
| `gripperCloseOnBreak` | 破坏方块时合上；关闭后夹子保持当前角度。 |
| `homePositions` | 1–6 号数组；索引 0–4 对应 1–5 号，索引 5 的 6 号值**不参与回位**。默认全 `512`。 |
| `homingEnabled` | `true` 时开始控制先回初始角度；`false` 时用当前姿态作为整臂中心。 |
| `homingStepCounts` | 回位时每 tick 移动多少 counts，默认 `2`。 |
| `homingTolerance` | 距初始角度多少 counts 内算到位，默认 `10`。 |
| `homingMaxTravel` | 当前位置离初始角度超过该值就拒绝自动回位，默认 `260`。 |
| `homingTimeoutTicks` | 回位超时，默认 `200` tick（10 秒）；如果 `homingStepCounts` 改成 `1`，建议同时加到 `400`。 |
| `enableWalkControl` | 是否启用 W/S/A/D 的伸展/转向偏移。 |

修改配置后**重启游戏**生效。

> 从旧版升级时，配置会自动迁移到 `configVersion: 5`：旧版 `0–1023`/`speed: 800` 会收到 `200–823`/`500`，旧的肘部禁用（`0`）会改成 `3`；1.3 起 6 号退出整臂、4 号成为上下视角主控；1.4 起 6 号作为夹子重新接入（451 合 / 701 松），并新增 `reachLiftGain` / `wristPitchDirection` / 夹子字段。迁移后仍要按实际机械臂重新校准。

---

## 7. 常见问题

### `[连接失败] 系统没有可用串口`

- USB 转 TTL 没插好，或驱动没装（CH340 / CP210x / FT232）。
- 打开设备管理器 → 端口（COM 和 LPT），确认能看到 `COMx`。
- 把配置里的 `port` 改成实际端口，例如 `"COM5"`。

### `[连接失败] 没有收到 0-1023 的位置响应`

按顺序检查：

1. 舵机电源是否上电（SCS225 一般 6–8.4V，电流要够）。
2. 转接板与舵机是否共地。
3. 舵机 ID 是否真的是 1–6 号；6 号夹子默认 451 合 / 701 松。
4. 波特率是否被改过（配置 `baudRate` 与舵机一致）。
5. 总线 A/B 或 TX/RX 是否接反。
6. 是否有其他程序占着串口（FD.exe、串口助手、Python 脚本等）。

### `[连接失败] 串口被占用或无法打开`

关闭占用串口的程序再试。一个串口同一时间只能被一个程序打开。

### `[已连接]` 里显示 `model 35` / 其他数字，不是 225

不同固件对 SCS225 的型号号可能报 `225`、`35` 或其他值。模组不再强制型号必须是 225，只要求位置范围是 0–1023；能连上并且位置正常就可以用。

### 按 W/S 机械臂不往前伸

按顺序检查：

1. `enableWalkControl` 是否为 `true`。
2. `extendServoId` 是否是你机械臂肩部的真实 ID（默认 `2`）。填 `0` 会禁用。
3. 当前肩/肘/腕是否已经在 `motionMinPosition` / `motionMaxPosition` 的限位上；到限位只会夹住。
4. `extendDirection` 是否反了：改成 `-1` 再试。
5. `elbowServoId` / `wristPitchServoId` 是否是真实 ID（默认 `3` / `4`）。
6. 这些舵机是否真的能独立响应（用 Feetech 工具单独转一下）。

### 按 A/D 机械臂转向反了

把 `baseDirection` 改成 `-1`。如果 A/D 完全没反应，检查 `baseServoId` 是否为你底座舵机的真实 ID（默认 `1`），以及当前位置是否已经到 `motionMinPosition` / `motionMaxPosition`。

### 整臂动作太快/太猛

依次降低：

```json
"speed": 300,
"gain": 0.5,
"poseStepCounts": 2,
"motionStepCounts": 2,
"homingStepCounts": 2
```

第一次调试建议只用短按 W/A/S/D，不要长按。

### `[连接失败] 整臂初始化检查失败: ...`

常见原因：

1. 某个关节当前位置不在 `minPosition` / `maxPosition` 或 `motionMinPosition` / `motionMaxPosition` 内。先手动摆到范围内。
2. 某个 `homePositions` 值不在对应限位内。把初始角度设到限位内侧。
3. 当前位置离初始角度超过 `homingMaxTravel`（默认 260）。先把机械臂手动摆近初始角度，或按实际安全行程调整这个值。
4. 某个 ID 填错/舵机没上电，读取位置失败。

不要直接把限位改成 `0` / `1023` 绕过检查。

### `[初始化]` 后一直不动 / 回位超时

- 机械臂被线缆、桌面或自身卡住，堵转检测会停止。
- `homingMaxTravel` 太小，当前位置被拒绝回位。
- 某个关节方向反了，越回越远；立即断电，检查舵机方向/ID/初始角度。
- 供电不足或扭矩没使能。

### 控制方向反了

按方向分别改：

| 现象 | 改哪个 |
| --- | --- |
| 左右转反了 | `invert` 改 `true` |
| 上下看反了 | `pitchInvert` 改 `true` |
| W 反而后收 | `extendDirection` 改 `-1` |
| A/D 转向反了 | `baseDirection` 改 `-1` |
| 肘部折的方向不对 | `elbowDirection` 改 `-1` |

改完重启游戏。

### 到限位后机械臂不动了

这是正常的：整臂姿态偏移有上限（`maxYawOffsetDegrees`、`maxPitchOffsetDegrees`、`maxReachOffset`、`maxTurnOffset`），到上限后就停住，不会继续累计。反向转视角/反向按键即可回来。

### 聊天栏出现 `[已停止] 某个关节连续 2 秒几乎没动`

模组检测到“目标还在变，但舵机实际位置不动”，通常是：

- 已经顶到**机械限位**（软件限位设得比机械限位大）；
- 机械臂被线缆/桌面卡住；
- 舵机 ID/型号不对，读到的不是同一个关节；
- 舵机扭矩没开或供电不足。

**立即断电检查**，把对应关节的限位改到实际安全范围内侧，再重试。

### `[连接失败] 某个关节当前位置 X 超出软件限位 [...]`

这是有意设计的保护：当前位置不在你设置的软件限位内，模组不会启动，避免一上来就把舵机往限位里拽。先手动把机械臂转到范围内，或按实际行程修改 `minPosition` / `maxPosition` / `motionMinPosition` / `motionMaxPosition`。

### 聊天栏出现 `[已停止] 视角突变 ...°`

传送、重生、切维度或极快甩视角会触发保护。重新按 Ctrl+G 即可；正常慢慢转视角不会触发（阈值默认 45°/tick）。

### 转一点视角整臂动太多

把 `gain` 降到 `0.5`，把 `maxYawOffsetDegrees` / `maxPitchOffsetDegrees` 改小，把 `poseStepCounts` 降到 `2`，同时降低 `speed`。

### 视角上下看没有反应

整臂模式默认同时使用左右和上下视角。检查：

1. `maxPitchOffsetDegrees` 是否大于 0。
2. `pitchInvert` 是否设反。
3. `extendServoId`（肩）、`elbowServoId`（肘）、`wristPitchServoId`（腕俯仰）是否为真实 ID。
4. 这些关节是否已经在 `motionMinPosition` / `motionMaxPosition` 限位上。
### 停止后舵机还在受力

这是正常的：停止只停止发送新目标，扭矩仍使能。需要松手请断舵机电源，或用 Feetech 工具把扭矩设为 0。

---

## 8. 从源码构建

需要 JDK 25、Minecraft 26.1 客户端 jar、Fabric Loader 0.19.3、Fabric API 0.153.0。

```powershell
cd "D:\SCS225 mc contral"
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

脚本会：

1. 从 `.minecraft` 找到 26.1 客户端、Fabric Loader、Fabric API、Gson、SLF4J、LWJGL、fastutil、brigadier；
2. 解出 Fabric API 的嵌套模块；
3. 用 `javac --release 25` 编译；
4. 把 `jSerialComm` 的类和原生库一起打进模组 jar；
5. 运行离线协议自检；
6. 把成品复制到桌面。

产物：

```text
build/libs/scs225_arm-1.5.0+26.1.jar
```

---

## 9. 技术说明

### SCS225 协议

采用 Feetech SCS/SCSCL 协议（协议字节序 `end=1`，16 位大端）：

```text
FF FF ID LEN INSTR PARAM... CHECKSUM
LEN = 参数个数 + 2
CHECKSUM = ~(ID + LEN + INSTR + PARAMS) & 0xFF
```

SCS225 控制表（所有 ID 通用）：

| 地址 | 含义 | 读写 |
| --- | --- | --- |
| 3 | 型号（不同固件可能报 225、35 等） | 读 |
| 40 | 扭矩使能 | 读写 |
| 42 | 目标位置（0–1023） | 写 |
| 44 | 目标时间（本模组写 0） | 写 |
| 46 | 目标速度（30–3000，常用 300–800；0 可能表示最大速度） | 写 |
| 56 | 当前位置（0–1023） | 读 |

写位置时一次写 6 字节：

```text
地址 42 + 位置高字节 + 位置低字节 + 时间高 + 时间低 + 速度高 + 速度低
```

### 多关节整臂控制

- 启动时只读取 **1–6 号**（启用的）舵机当前位置；6 号夹子只校验位置 0–1023，不参与整臂回位。
- 回位：五个臂关节按 `homingStepCounts` 同时朝 `homePositions[0..4]` 移动，到位后才开放控制；夹子不参与回位。
- 视角左右 `yawOffset` 映射到底座 1、腕旋转 5；视角上下 `pitchOffset` 以 4 号腕俯仰为主，2/3 少量辅助。
- W/S 改变 `reachOffset`，并通过 `reachLiftGain` 给肩/肘/腕叠加抬升；A/D 改变 `turnOffset`，叠加到底座。
- 6 号夹子：`gameMode.isDestroying()` 或左键对着方块时合上；停止破坏后保持 `gripperCloseLatchTicks` 再松开。
- 所有臂关节的目标位置都经过 `ControlMath.approach()` 限速，并夹在各自 `min/max` 内；夹子用 `gripperStepCounts` 限速。
- 所有舵机共用同一条半双工总线；后台线程每 50ms 把有变化的目标位置逐个写入，单个写包约 1ms。
- 每个臂关节有独立的目标位置/上次发送位置/堵转计数；夹子不参与堵转判定，避免夹住方块时误停整臂。
- 速度：臂用 `speed`，夹子用 `gripperSpeed`；位置写包的 time 固定为 0。

### 与参考项目的关系

- 协议与 SCS225 profile 参考 `bambot/feetech.js`：`scscl` profile、`protocolEnd=1`、位置范围 0–1023。
- 串口/波特率/控制表参考 `FTServo_Python` 的 `scservo_sdk/scscl.py`。
- Minecraft 26.1 是非混淆版本，模组直接用官方类名编译，不需要 Yarn 映射。

---

## 10. 安全提示

- 第一次一定用低速度、小角度测试。
- 设置合理的 `motionMinPosition` / `motionMaxPosition`（1–5 号），不要依赖舵机内部限位。`minPosition` / `maxPosition` 是旧 6 号字段，1.4 起不再使用。
- `homePositions` 前五位必须落在各关节安全范围内；第一次回位时手放在电源开关上。
- 长按 W/A/S/D 或一直转视角会让姿态偏移到上限；到上限后只夹住，但请养成短按、观察后再继续的习惯。
- 6 号夹子用 `gripperClosedPosition` / `gripperOpenPosition` 定义开合；夹住物体时仍可能堵转，异响/发热立即断电。
- 机械臂动作时远离人手和线缆。
- 舵机堵转会发热/过流，测试时不要长时间顶住限位。
- 本项目按“现状”提供，硬件损坏风险由使用者自行承担。

---

## 11. 第三方组件

- **jSerialComm 2.11.4**（Apache-2.0 / LGPL-3.0 双协议，本项目按 Apache-2.0 使用）：
  用于访问 COM 串口。类和原生库已打包进模组 jar。
  项目主页：<https://fazecast.github.io/jSerialComm/>
- **Minecraft 26.1 / Fabric Loader / Fabric API**：模组运行环境。
- 协议参考：`bambot/feetech.js`、`FTServo_Python` 的 `scservo_sdk`。

