# SCS225 机械臂 Minecraft 控制模组

![SCS225 Arm Controller](docs/icon.png)

**版本：1.0Beta**

> GitHub 发布标签为 `v1.0Beta`；jar 内部构建版本为 `1.0.0+26.1`（Minecraft 26.1 构建号）。

面向 **Minecraft 26.1 / Fabric** 的客户端模组：在游戏里按 **Ctrl+G** 开始控制，聊天栏出现 **`[开始控制]`**，然后：

- **鼠标视角**控制机械臂最顶端的 **6 号 SCS225 舵机**；
- **W / S** 让肩部（默认 2 号）往前伸 / 往后收；
- **A / D** 让底座（默认 1 号）向左 / 向右转；
- 再按一次 Ctrl+G 停止。

> 默认关节布局：**1 号底座、2 号肩部、3 号肘部（默认禁用）、6 号视角/顶端**。这些 ID 和方向都可以在配置里改。机械臂的供电、总线接线和各舵机 ID 需要事先配置好。

## 下载

- 构建好的模组：[SCS225-ArmControl-1.0.0+26.1.jar](<dist/SCS225-ArmControl-1.0.0+26.1.jar>)
- GitHub Release：[v1.0Beta](https://github.com/Wenjun6326/SCS225-Minecraft-Arm-Control/releases/tag/v1.0Beta)
- 仓库：<https://github.com/Wenjun6326/SCS225-Minecraft-Arm-Control>
- 源码：本仓库 `src/`，构建脚本 `build.ps1`

---

## 1. 环境要求

| 项目 | 版本 |
| --- | --- |
| Minecraft | 26.1（26.1.x 也可，模组声明 `~26.1`） |
| Fabric Loader | 0.19.3 或更高 |
| Fabric API | 0.153.0+26.1.2（已安装） |
| Java | 25 |
| 舵机 | Feetech SCS225；视角默认 ID 6，底座 1，肩部 2，肘部可选 3；1,000,000 波特率 |

模组是**客户端模组**：服务器不需要安装，单人/多人服务器都能用（控制的是你电脑上的串口）。

---

## 2. 安装

把桌面上的：

```text
SCS225-ArmControl-1.0.0+26.1.jar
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
- 6 号舵机 ID 必须是 `6`（用 Feetech 调试工具或 FTServo_Python 改 ID）。如果启用走路联动，1/2/3 号也要存在且 ID 正确。
- 默认波特率 `1000000`；如果改过，模组配置里的 `baudRate` 也要改。
- 第一次测试请**降低速度**（`speed` 改成 300–500），并把手放在电源开关上。

> 普通的 USB-TTL（只有 TX/RX 分开的）不一定能直接驱动半双工总线；推荐用 Feetech URT-1 或带方向控制的 SCS 总线转接板。

---

## 4. 使用

1. 进入世界，确认舵机上电、串口插好。
2. 按住 **Ctrl**，按 **G**。
3. 聊天栏立即出现：

   ```text
   [开始控制]
   ```

4. 模组自动扫描串口（或使用配置里的固定端口），连接成功后会显示类似：

   ```text
   [已连接] COM5 @ 1000000 · model 35 · 视角:512  底座:512  肩部:512
   ```

   `model` 可能是 225、35 等不同固件编号；只要位置是 0–1023 就会按 SCS 兼容处理。

5. **左右转动视角**（默认 `axis: "yaw"`）控制 6 号舵机；物品栏上方会显示所有受控关节的目标位置：

   ```text
   SCS225 V:700 B:512 S:600
   ```

6. **按 W / S** 让肩部前伸 / 后收；**按 A / D** 让底座左转 / 右转。玩家会正常走路，机械臂跟着做动作。

7. 再按一次 **Ctrl+G** 停止：

   ```text
   [停止控制]
   ```

8. 停止后舵机保持最后位置（扭矩通常仍然使能）。如果要让机械臂完全松手，请切断舵机电源或用调试工具关闭扭矩。

### 控制逻辑与旋转限位保护

- **增量式控制**：每个 tick 只把“这一小段视角变化”加到目标位置，而不是按“相对开始视角的绝对角度”计算。这样玩家原地转一圈、yaw 从 +180 跳到 -180 时，不会让舵机从一端甩到另一端。
- **走路联动**：W/S 每个 tick 给肩部目标加 `motionStepCounts`（默认 5 counts/tick，约 100 counts/秒）；A/D 给底座目标加同样步长。到软件限位后只夹住，不会继续累计。
- 目标位置始终夹在各自的软件限位之间：视角用 `minPosition`/`maxPosition`，1/2/3 号联动关节统一用 `motionMinPosition`/`motionMaxPosition`。
- 视角舵机到限位后继续朝同方向硬转，最多 **1 秒**就自动停止控制并提示；联动关节到限位只夹住，不自动停整场控制。
- **堵转检测**：任意一个受控关节目标位置和实际位置差 15 counts 以上，但连续 **2 秒**实际位置几乎不动，判定为顶到机械限位/被卡住/舵机没真正接上，自动停止。
- **视角突变保护**：单个 tick 视角变化超过 45°（传送、重生、切维度）立即停止，防止舵机瞬间扫过整个行程。
- 开始控制时读取所有受控关节当前位置；**任何一个关节不在软件限位内都会拒绝启动**，避免一上来就往限位里拽。
- 所有位置确认安全后，先把每个关节的目标位置预置成“当前位置”，再使能扭矩；这样不会因为舵机里残留旧目标而突然冲位。
- 串口读写在后台线程执行，不会卡渲染。

> ⚠️ **软件限位不是机械限位。** 默认 `200–823` 只是一个保守起点（约 ±90°），必须按你这台机械臂 6 号关节的**实际安全行程**改小，并在机械极限内侧再留 10–20 counts 余量。

### ⚠️ 第一次使用前必须做

1. **先不要用模组转满行程。** 用 Feetech 调试工具或手动方式确认 6 号视角关节、1 号底座、2 号肩部（以及启用的 3 号肘部）各自能转到哪里，记下安全位置。
2. 把 `minPosition` / `maxPosition` 设成 6 号关节安全范围内侧；把 `motionMinPosition` / `motionMaxPosition` 设成 1/2/3 号关节的通用安全范围。各留 10–20 counts。默认 `200`–`823` 不是你的机械臂的真实限位。
3. 第一次用 `speed: 300`、`gain: 0.5`、`motionStepCounts: 2`，手放在电源开关上。
4. 先小角度转视角，再短按 W/A/S/D，确认 `invert`、`baseDirection`、`extendDirection`、`elbowDirection` 方向正确，到限位会自动停/夹住。
5. 出现异响、卡顿、舵机发热或顶住限位，**立即断电**。模组的自动停止只是软件保护，不能替代硬件限位/急停。

> **校准软件限位的实用方法**：先关闭对应舵机扭矩，手动把关节转到左、右机械极限，用 Feetech 调试工具或 `FTServo_Python` 的 `scan_scs225_positions.py` 读出两个位置 `L` / `R`；6 号视角关节设 `minPosition = L + 15`、`maxPosition = R - 15`；1/2/3 号联动关节取它们安全范围的交集，设 `motionMinPosition` / `motionMaxPosition`。不要直接把 `0` / `1023` 填进去。

---

## 5. 配置文件

首次启动后生成：

```text
D:\Minecraft\.minecraft\versions\26.1-Fabric 0.19.3\config\scs225_arm.json
```

（非隔离版本则是 `%APPDATA%\.minecraft\config\scs225_arm.json`。）

默认内容：

```json
{
  "configVersion": 2,
  "port": "AUTO",
  "baudRate": 1000000,
  "servoId": 6,
  "requireCtrl": true,
  "axis": "yaw",
  "gain": 1.0,
  "countsPerDegree": 3.41,
  "invert": false,
  "minPosition": 200,
  "maxPosition": 823,
  "speed": 500,
  "deadband": 2,
  "sendIntervalMs": 50,
  "maxViewJumpDegrees": 45,
  "limitHoldStopTicks": 20,
  "enableTorque": true,
  "showActionBar": true,
  "enableWalkControl": true,
  "baseServoId": 1,
  "extendServoId": 2,
  "elbowServoId": 0,
  "motionMinPosition": 200,
  "motionMaxPosition": 823,
  "motionStepCounts": 5,
  "baseDirection": 1,
  "extendDirection": 1,
  "elbowDirection": -1
}
```

| 字段 | 说明 |
| --- | --- |
| `configVersion` | 内部配置版本，不要改。旧版没有该字段时会自动迁移到安全默认值。 |
| `port` | `"AUTO"` 自动扫描所有串口；也可写 `"COM5"`、`"/dev/ttyUSB0"`。自动扫描失败时建议固定端口。 |
| `baudRate` | SCS225 默认 `1000000`。 |
| `servoId` | 最顶端舵机 ID，默认 `6`。 |
| `requireCtrl` | `true` 时必须 Ctrl+G；改成 `false` 后单按 G 也能切换。 |
| `axis` | `"yaw"` 左右转头；`"pitch"` 上下看。 |
| `gain` | 灵敏度。太灵敏就 `0.5`，太钝就 `1.5`–`2.0`。 |
| `countsPerDegree` | 舵机每度计数。SCS225 按 0–1023 对应约 300° 计算为 `3.41`；如果你的机械臂行程不同可微调。 |
| `invert` | 方向反了就改成 `true`。 |
| `minPosition` / `maxPosition` | 软件限位。默认 `200`–`823`（约 ±90°），**只是保守起点**；必须按机械臂实际安全行程改小，并比机械极限内侧留 10–20 counts 余量。绝对不要把 `0`/`1023` 当成安全限位。 |
| `speed` | 30–3000，越小越慢越稳；默认 `500`，第一次建议 `300`–`500`。**不要填 0**：SCS 协议里 0 往往表示最大速度。 |
| `deadband` | 目标变化小于该值不发指令，抑制抖动。 |
| `sendIntervalMs` | 发送间隔，默认 50ms（20Hz）。 |
| `maxViewJumpDegrees` | 单 tick 视角突变阈值，默认 `45`；超过就停止控制。 |
| `limitHoldStopTicks` | 到限位后继续硬转多少 tick 自动停止，默认 `20`（1 秒）。 |
| `enableTorque` | 所有关节位置确认在安全限位内后，自动写扭矩使能 `1`；不会在超限姿态下先使能。 |
| `showActionBar` | 是否显示物品栏上方的位置提示。 |
| `enableWalkControl` | 是否启用 W/S/A/D 走路联动；`false` 时只保留 Ctrl+G 视角控制。 |
| `baseServoId` | 底座左右转舵机 ID，默认 `1`；填 `0` 禁用。 |
| `extendServoId` | 肩部前伸舵机 ID，默认 `2`；填 `0` 禁用。 |
| `elbowServoId` | 肘部舵机 ID，默认 `0`（禁用）。如果想让前伸更接近水平，可改成你机械臂的肘部 ID（常见 `3`）。 |
| `motionMinPosition` / `motionMaxPosition` | 1/2/3 号联动关节的通用安全限位，默认 `200`–`823`。必须按实际机械臂行程改小。 |
| `motionStepCounts` | 每 tick 联动关节走多少 counts，默认 `5`；越小越慢。第一次建议 `2`。 |
| `baseDirection` | 底座方向 `±1`；按 A/D 方向反了就改成 `-1`。 |
| `extendDirection` | 肩部方向 `±1`；按 W 反而后收就改成 `-1`。 |
| `elbowDirection` | 肘部方向 `±1`；默认 `-1`，让肘部和肩部反向配合前伸。 |

修改配置后**重启游戏**生效。

> 如果你之前运行过旧版（`minPosition: 0`、`maxPosition: 1023`、`speed: 800`），本版会自动迁移为 `200–823` / `speed: 500`，并写回配置文件。之后你可以再按实际机械臂行程手动调整。

---

## 6. 常见问题

### `[连接失败] 系统没有可用串口`

- USB 转 TTL 没插好，或驱动没装（CH340 / CP210x / FT232）。
- 打开设备管理器 → 端口（COM 和 LPT），确认能看到 `COMx`。
- 把配置里的 `port` 改成实际端口，例如 `"COM5"`。

### `[连接失败] 没有收到 0-1023 的位置响应`

按顺序检查：

1. 舵机电源是否上电（SCS225 一般 6–8.4V，电流要够）。
2. 转接板与舵机是否共地。
3. 舵机 ID 是否真的是 6（以及启用的 1/2/3 号）；用调试工具扫描在线 ID。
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
3. 当前肩膀位置是否已经在 `motionMinPosition` / `motionMaxPosition` 的限位上；到限位只会夹住，不会继续伸。
4. `extendDirection` 是否反了：改成 `-1` 再试。
5. 该舵机是否真的能独立响应（用 Feetech 工具单独转一下）。
6. 如果启用了 `elbowServoId`，肘部 ID/方向也要对。

### 按 A/D 机械臂转向反了

把 `baseDirection` 改成 `-1`。如果 A/D 完全没反应，检查 `baseServoId` 是否为你底座舵机的真实 ID（默认 `1`），以及当前位置是否已经到 `motionMinPosition` / `motionMaxPosition`。

### 走路时机械臂动作太快/太猛

把 `motionStepCounts` 降到 `2`，`speed` 降到 `300`。第一次调试建议只用短按 W/A/S/D，不要长按。

### `[连接失败] ... 不在 [200,823]`

这是走路联动的安全保护：1/2/3 号关节当前姿态超出了 `motionMinPosition` / `motionMaxPosition`。先手动把机械臂摆到安全范围内，或按实际行程修改这两个值；不要直接改成 `0` / `1023`。

### 控制方向反了

把 `invert` 改成 `true`。

### 聊天栏出现 `[已停止] 已顶到上限位/下限位`

说明目标位置已经到 `minPosition` / `maxPosition`，而你还在朝同一个方向转视角。反向转回来即可；如果经常碰到，说明限位设得太大或 `gain` 太高，把限位改小或把 `gain` 降到 `0.5`。

### 聊天栏出现 `[已停止] 某个关节连续 2 秒几乎没动`

模组检测到“目标还在变，但舵机实际位置不动”，通常是：

- 已经顶到**机械限位**（软件限位设得比机械限位大）；
- 机械臂被线缆/桌面卡住；
- 舵机 ID/型号不对，读到的不是同一个关节；
- 舵机扭矩没开或供电不足。

**立即断电检查**，把 `minPosition` / `maxPosition` 改到实际安全范围内侧，再重试。

### `[连接失败] 6号舵机当前位置 X 超出软件限位 [...]`
这是有意设计的保护：当前位置不在你设置的软件限位内，模组不会启动，避免一上来就把舵机往限位里拽。先手动把机械臂转到范围内，或按实际行程修改 `minPosition` / `maxPosition`。

### 聊天栏出现 `[已停止] 视角突变 ...°`

传送、重生、切维度或极快甩视角会触发保护。重新按 Ctrl+G 即可；正常慢慢转视角不会触发（阈值默认 45°/tick）。

### 转一点视角舵机就转太多

把 `gain` 降到 `0.5`，或把 `countsPerDegree` 调小；同时降低 `speed`。

### 视角上下看没有反应

默认只用了 `yaw`。把 `axis` 改成 `"pitch"` 才会用上下看；改完重启游戏。

### 停止后舵机还在受力

这是正常的：停止只停止发送新目标，扭矩仍使能。需要松手请断舵机电源，或用 Feetech 工具把扭矩设为 0。

---

## 7. 从源码构建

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
build/libs/scs225_arm-1.0.0+26.1.jar
```

---

## 8. 技术说明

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

### 多关节控制

- 启动时依次读取 1/2/3/6 号（启用的）舵机当前位置，任何一个读不到或超出限位都会拒绝启动。
- 视角增量写 6 号；W/S 写 2 号（可选再写 3 号）；A/D 写 1 号。
- 所有关节共用同一条半双工总线；后台线程每 50ms 把有变化的目标位置逐个写入，单个写包约 1ms，不会明显互相阻塞。
- 每个关节有独立的目标位置/上次发送位置/堵转计数；任意关节判定堵转，停止全部控制。
- 速度统一用配置里的 `speed`，位置写包的 time 固定为 0。

### 与参考项目的关系

- 协议与 SCS225 profile 参考 `bambot/feetech.js`：`scscl` profile、`protocolEnd=1`、位置范围 0–1023。
- 串口/波特率/控制表参考 `FTServo_Python` 的 `scservo_sdk/scscl.py`。
- Minecraft 26.1 是非混淆版本，模组直接用官方类名编译，不需要 Yarn 映射。

---

## 9. 安全提示

- 第一次一定用低速度、小角度测试。
- 设置合理的 `minPosition` / `maxPosition`（视角）和 `motionMinPosition` / `motionMaxPosition`（1/2/3 号），不要依赖舵机内部限位。
- 走路联动时，长按 W/A/S/D 会让关节一直走到软件限位；到限位只会夹住，但请养成短按、观察后再继续的习惯。
- 机械臂动作时远离人手和线缆。
- 舵机堵转会发热/过流，测试时不要长时间顶住限位。
- 本项目按“现状”提供，硬件损坏风险由使用者自行承担。

---

## 10. 第三方组件

- **jSerialComm 2.11.4**（Apache-2.0 / LGPL-3.0 双协议，本项目按 Apache-2.0 使用）：
  用于访问 COM 串口。类和原生库已打包进模组 jar。
  项目主页：<https://fazecast.github.io/jSerialComm/>
- **Minecraft 26.1 / Fabric Loader / Fabric API**：模组运行环境。
- 协议参考：`bambot/feetech.js`、`FTServo_Python` 的 `scservo_sdk`。

