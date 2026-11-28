package com.scs225.arm;

import com.fazecast.jSerialComm.SerialPort;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * SCS225 串口总线（SCS 协议，协议字节序 end=1，1,000,000 8N1）。
 *
 * 帧格式：FF FF ID LEN INSTR PARAM... CHECKSUM
 * LEN = 参数个数 + 2，CHECKSUM = ~(ID + LEN + INSTR + PARAMS) & 0xFF。
 *
 * SCS225 控制表（所有 ID 通用）：
 *   40 扭矩使能（1 字节）
 *   42 目标位置（2 字节，大端）
 *   44 目标时间（2 字节，这里写 0）
 *   46 目标速度（2 字节，大端）
 *   56 当前位置（2 字节，大端，只读）
 *   3  型号（不同固件可能报 225、35 等，不强制）
 */
public final class Scs225Bus {
    public static final int INST_PING = 1;
    public static final int INST_READ = 2;
    public static final int INST_WRITE = 3;

    public static final int ADDR_MODEL = 3;
    public static final int ADDR_TORQUE_ENABLE = 40;
    public static final int ADDR_GOAL_POSITION = 42;
    public static final int ADDR_PRESENT_POSITION = 56;

    public static final int SCS225_MODEL = 225;
    public static final int MAX_POSITION = 1023;

    private SerialPort port;
    private String portName = "";
    private int baudRate;
    private int servoId = 6;

    public record ConnectResult(boolean ok, String port, int baud, int position, int model, String detail) {
    }

    /** 只读的串口信息，用于 /scs225 debug com。 */
    public record PortInfo(String name, String description, String manufacturer,
                           String serialNumber, int vendorId, int productId, boolean open) {
    }

    /** 枚举当前系统可用的串口及其描述信息，不打开端口。 */
    public static List<PortInfo> listPortInfos() {
        List<SerialPort> ports = new ArrayList<>(Arrays.asList(SerialPort.getCommPorts()));
        ports.sort(Comparator.comparingInt(p -> portIndex(p.getSystemPortName())));
        List<PortInfo> result = new ArrayList<>();
        for (SerialPort p : ports) {
            String name = p.getSystemPortName();
            if (!isCandidatePortName(name)) {
                continue;
            }
            String description = "";
            String manufacturer = "";
            String serial = "";
            int vid = -1;
            int pid = -1;
            boolean open = false;
            try {
                description = p.getDescriptivePortName();
                if (description == null || description.isBlank()) {
                    description = p.getPortDescription();
                }
                manufacturer = p.getManufacturer();
                serial = p.getSerialNumber();
                vid = p.getVendorID();
                pid = p.getProductID();
                open = p.isOpen();
            } catch (Throwable ignored) {
                // 某些驱动对个别字段会抛异常，保留已取到的信息。
            }
            result.add(new PortInfo(name,
                    description == null ? "" : description,
                    manufacturer == null ? "" : manufacturer,
                    serial == null ? "" : serial,
                    vid, pid, open));
        }
        if (isWindows()) {
            // jSerialComm 在端口被 FD.exe 等程序占用时可能返回 0；注册表仍能列出 COM 名。
            for (String name : registryPortNames()) {
                boolean exists = result.stream().anyMatch(p -> p.name().equalsIgnoreCase(name));
                if (!exists) {
                    result.add(new PortInfo(name, "注册表枚举（可能被其他程序占用）",
                            "", "", -1, -1, false));
                }
            }
        }
        result.sort(Comparator.comparingInt(p -> portIndex(p.name())));
        return result;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static List<String> registryPortNames() {
        List<String> names = new ArrayList<>();
        try {
            Process process = new ProcessBuilder("reg", "query", "HKLM\\HARDWARE\\DEVICEMAP\\SERIALCOMM")
                    .redirectErrorStream(true)
                    .start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.contains("REG_SZ")) {
                        continue;
                    }
                    String[] parts = line.trim().split("\\s+");
                    String name = parts.length == 0 ? "" : parts[parts.length - 1];
                    if (isCandidatePortName(name) && !names.contains(name)) {
                        names.add(name);
                    }
                }
            }
            if (!process.waitFor(1, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (Throwable ignored) {
            // 注册表兜底失败不影响 jSerialComm 已枚举到的端口。
        }
        return names;
    }

    private static boolean isCandidatePortName(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return name.toUpperCase(Locale.ROOT).startsWith("COM");
        }
        return name.startsWith("/dev/tty");
    }

    public synchronized boolean isConnected() {
        SerialPort p = port;
        return p != null && p.isOpen();
    }

    public synchronized String portName() {
        return portName;
    }

    public synchronized int baudRate() {
        return baudRate;
    }

    /**
     * 连接并验证 6 号舵机。AUTO 时会扫描所有串口；显式端口时只试指定的那个。
     */
    public synchronized ConnectResult connect(ArmConfig config) {
        closeInternal();
        int primaryId = config.primaryServoId();
        this.servoId = primaryId;

        if (!config.isAutoPort()) {
            return tryPort(config.port.trim(), config.baudRate, primaryId);
        }

        List<String> names;
        try {
            names = candidatePorts();
        } catch (Throwable t) {
            return new ConnectResult(false, "", config.baudRate, -1, -1,
                    "无法枚举串口: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        if (names.isEmpty()) {
            return new ConnectResult(false, "", config.baudRate, -1, -1,
                    "系统没有可用串口（检查 USB 转 TTL / URT-1 是否插好、驱动是否安装）");
        }

        StringBuilder tried = new StringBuilder();
        for (String name : names) {
            ConnectResult result = tryPort(name, config.baudRate, primaryId);
            if (result.ok()) {
                return result;
            }
            if (tried.length() > 0) {
                tried.append(", ");
            }
            tried.append(name);
        }
        return new ConnectResult(false, "", config.baudRate, -1, -1,
                "AUTO 扫描了 [" + tried + "]，没有找到 ID " + primaryId + " 的舵机");
    }

    private ConnectResult tryPort(String name, int baud, int id) {
        SerialPort p;
        try {
            p = SerialPort.getCommPort(name);
        } catch (Throwable t) {
            return fail(name, baud, "打开串口对象失败: " + t.getClass().getSimpleName());
        }
        if (p == null) {
            return fail(name, baud, "串口不存在");
        }
        try {
            p.setComPortParameters(baud, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
            p.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);
            p.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 50, 50);
        } catch (Throwable t) {
            closeQuietly(p);
            return fail(name, baud, "配置串口失败: " + t.getClass().getSimpleName());
        }
        if (!p.openPort()) {
            closeQuietly(p);
            return fail(name, baud, "串口被占用或无法打开");
        }

        this.port = p;
        this.portName = name;
        this.baudRate = baud;
        this.servoId = id;

        try {
            int position = read2(id, ADDR_PRESENT_POSITION);
            if (position < 0 || position > MAX_POSITION) {
                closePortOnly();
                return fail(name, baud, "没有收到 0-1023 的位置响应（舵机未上电/ID 不对/波特率不对？）");
            }

            int model = read2(id, ADDR_MODEL);
            // 不同固件对 SCS225 的型号号可能报 225、35 或其他值，不能只认 225。
            // 位置范围 0-1023 才是 SCS/SCSCL 系列更可靠的判断依据。

            // 扭矩不在这里打开：控制器要先把所有关节位置读一遍并确认在限位内，
            // 再统一使能扭矩，避免在不安全姿态下突然受力。
            return new ConnectResult(true, name, baud, position, model, "ok");
        } catch (Throwable t) {
            closePortOnly();
            return fail(name, baud, "通信异常: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private ConnectResult fail(String name, int baud, String detail) {
        return new ConnectResult(false, name, baud, -1, -1, detail);
    }

    /** 读取当前位置（2 字节，大端）。失败返回 -1。 */
    public synchronized int readPosition() {
        return read2(servoId, ADDR_PRESENT_POSITION);
    }

    /** 读取指定 ID 的当前位置。失败返回 -1。 */
    public synchronized int readPosition(int id) {
        return read2(id, ADDR_PRESENT_POSITION);
    }

    public synchronized int readModel() {
        return read2(servoId, ADDR_MODEL);
    }

    /**
     * 写目标位置与速度。time 固定为 0（不按时间插值，由速度限制）。
     */
    public synchronized boolean writePosition(int position, int speed) {
        return writePosition(servoId, position, speed);
    }

    /** 写指定 ID 的目标位置与速度。 */
    public synchronized boolean writePosition(int id, int position, int speed) {
        int p = Math.max(0, Math.min(MAX_POSITION, position));
        int s = Math.max(30, Math.min(3000, speed));
        byte[] frame = buildFrame(id, INST_WRITE,
                ADDR_GOAL_POSITION,
                (p >> 8) & 0xFF, p & 0xFF,
                0, 0,
                (s >> 8) & 0xFF, s & 0xFF);
        return writeFrame(frame);
    }

    public synchronized boolean writeTorqueEnable(boolean enable) {
        return writeTorqueEnable(servoId, enable);
    }

    public synchronized boolean writeTorqueEnable(int id, boolean enable) {
        return write1(id, ADDR_TORQUE_ENABLE, enable ? 1 : 0);
    }

    public synchronized void close() {
        closeInternal();
    }

    private void closeInternal() {
        closePortOnly();
        portName = "";
        baudRate = 0;
    }

    private void closePortOnly() {
        SerialPort p = port;
        port = null;
        closeQuietly(p);
    }

    private static void closeQuietly(SerialPort p) {
        if (p == null) {
            return;
        }
        try {
            if (p.isOpen()) {
                p.closePort();
            }
        } catch (Throwable ignored) {
            // 关闭失败没有补救手段，下一次连接会重新打开。
        }
    }

    private int read2(int id, int address) {
        byte[] request = buildFrame(id, INST_READ, address, 2);
        if (!writeRaw(request)) {
            return -1;
        }
        byte[] status = readStatus(120, request);
        if (status == null) {
            return -1;
        }
        if ((status[2] & 0xFF) != id) {
            return -1;
        }
        if ((status[3] & 0xFF) != 4) { // error + 2 data + checksum
            return -1;
        }
        if (status[4] != 0) {
            return -1;
        }
        return ((status[5] & 0xFF) << 8) | (status[6] & 0xFF);
    }

    private boolean write1(int id, int address, int value) {
        byte[] frame = buildFrame(id, INST_WRITE, address, value & 0xFF);
        return writeFrame(frame);
    }

    private boolean writeFrame(byte[] frame) {
        if (!writeRaw(frame)) {
            return false;
        }
        byte[] status = readStatus(120, frame);
        return status != null && status[4] == 0;
    }

    private boolean writeRaw(byte[] frame) {
        SerialPort p = port;
        if (p == null || !p.isOpen()) {
            return false;
        }
        try {
            p.flushIOBuffers();
            int written = p.writeBytes(frame, frame.length);
            return written == frame.length;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 读一个状态包。SCS 总线是半双工，写完后舵机会在几毫秒内回复 6-8 字节。
     */
    private byte[] readStatus(int timeoutMs, byte[] echo) {
        SerialPort p = port;
        if (p == null || !p.isOpen()) {
            return null;
        }
        byte[] buffer = new byte[128];
        byte[] chunk = new byte[64];
        int count = 0;
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;

        while (System.nanoTime() < deadline && count < buffer.length) {
            int read;
            try {
                read = p.readBytes(chunk, chunk.length);
            } catch (Throwable t) {
                return null;
            }
            if (read > 0) {
                int copy = Math.min(read, buffer.length - count);
                System.arraycopy(chunk, 0, buffer, count, copy);
                count += copy;

                int start = findHeader(buffer, count);
                if (start >= 0) {
                    if (count - start >= 4) {
                        int length = buffer[start + 3] & 0xFF;
                        int total = length + 4;
                        if (total >= 6 && total <= 64 && count - start >= total) {
                            byte[] packet = new byte[total];
                            System.arraycopy(buffer, start, packet, 0, total);
                            if (checksumOk(packet)) {
                                if (echo != null && Arrays.equals(packet, echo)) {
                                    // 某些 USB-TTL 会把发出去的帧回显到 RX，跳过它继续等舵机状态包。
                                    System.arraycopy(buffer, 1, buffer, 0, count - 1);
                                    count--;
                                    continue;
                                }
                                return packet;
                            }
                            // 校验失败：丢掉第一个字节继续找。
                            System.arraycopy(buffer, 1, buffer, 0, count - 1);
                            count--;
                        }
                    }
                } else if (count >= 2) {
                    // 没有包头，丢掉前面的垃圾数据。
                    System.arraycopy(buffer, count - 1, buffer, 0, 1);
                    count = 1;
                }
            } else {
                // 还没有收到字节：readBytes 本身已经等过 readTimeout，
                // 继续等到总超时，兼容响应较慢的转接板。
                try {
                    Thread.sleep(1);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
        }
        return null;
    }

    private static int findHeader(byte[] buffer, int count) {
        for (int i = 0; i + 1 < count; i++) {
            if ((buffer[i] & 0xFF) == 0xFF && (buffer[i + 1] & 0xFF) == 0xFF) {
                return i;
            }
        }
        return -1;
    }

    private static boolean checksumOk(byte[] packet) {
        int sum = 0;
        for (int i = 2; i < packet.length - 1; i++) {
            sum += packet[i] & 0xFF;
        }
        return ((~sum) & 0xFF) == (packet[packet.length - 1] & 0xFF);
    }

    static byte[] buildFrame(int id, int instruction, int... params) {
        int length = params.length + 2;
        byte[] frame = new byte[length + 4];
        frame[0] = (byte) 0xFF;
        frame[1] = (byte) 0xFF;
        frame[2] = (byte) id;
        frame[3] = (byte) length;
        frame[4] = (byte) instruction;
        for (int i = 0; i < params.length; i++) {
            frame[5 + i] = (byte) params[i];
        }
        int sum = 0;
        for (int i = 2; i < frame.length - 1; i++) {
            sum += frame[i] & 0xFF;
        }
        frame[frame.length - 1] = (byte) ((~sum) & 0xFF);
        return frame;
    }

    private static List<String> candidatePorts() {
        List<SerialPort> ports = new ArrayList<>(Arrays.asList(SerialPort.getCommPorts()));
        ports.sort(Comparator.comparingInt(p -> portIndex(p.getSystemPortName())));

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        boolean windows = os.contains("win");
        List<String> names = new ArrayList<>();
        for (SerialPort p : ports) {
            String name = p.getSystemPortName();
            if (name == null || name.isBlank()) {
                continue;
            }
            if (windows) {
                if (!name.toUpperCase(Locale.ROOT).startsWith("COM")) {
                    continue;
                }
            } else if (!name.startsWith("/dev/tty")) {
                continue;
            }
            names.add(name);
        }
        return names;
    }

    private static int portIndex(String name) {
        if (name == null) {
            return Integer.MAX_VALUE;
        }
        String digits = name.replaceAll("\\D+", "");
        if (digits.isEmpty()) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }
}
