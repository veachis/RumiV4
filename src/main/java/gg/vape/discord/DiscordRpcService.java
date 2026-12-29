package gg.vape.discord;

import gg.vape.Vape;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public class DiscordRpcService {
    public static final DiscordRpcService INSTANCE = new DiscordRpcService();

    public static final String CLIENT_ID = "1569667519562784889";
    public static final String LARGE_IMAGE_URL = "https://files.catbox.moe/gr937e.png";
    public static final String DEFAULT_DETAILS = "RumiV4";
    public static final String DEFAULT_STATE = ".gg/fakir";

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final long startTime = System.currentTimeMillis();
    private Thread workerThread;
    private volatile String currentDetails = DEFAULT_DETAILS;
    private volatile String currentState = DEFAULT_STATE;
    private volatile boolean needsUpdate = true;

    private DiscordRpcService() {
    }

    public synchronized void start() {
        if (this.running.get()) {
            return;
        }
        this.running.set(true);
        this.workerThread = new Thread(this::runService, "Vape-Discord-IPC");
        this.workerThread.setDaemon(true);
        this.workerThread.start();
        Vape.debugLog("[DiscordRPC] Service started for client ID: " + CLIENT_ID);
    }

    public void updateActivity(String details, String state) {
        String newDetails = (details != null && !details.isEmpty()) ? details : DEFAULT_DETAILS;
        String newState = (state != null && !state.isEmpty()) ? state : DEFAULT_STATE;
        if (newDetails.equals(this.currentDetails) && newState.equals(this.currentState)) {
            return;
        }
        this.currentDetails = newDetails;
        this.currentState = newState;
        this.needsUpdate = true;
    }

    private void runService() {
        Vape.debugLog("[DiscordRPC] Worker thread running. Target Client ID=" + CLIENT_ID);

        while (this.running.get()) {
            // 1. Forcefully kill and shut down competing Lunar Client Discord IPC threads and connections
            silenceCompetingRpc();

            RandomAccessFile pipe = null;
            int connectedPipeIndex = -1;

            try {
                // Priority 1: Take ownership of pipe 0 (Primary Discord slot)
                for (int attempt = 0; attempt < 8; attempt++) {
                    silenceCompetingRpc();
                    try {
                        File p0 = new File("\\\\.\\pipe\\discord-ipc-0");
                        pipe = new RandomAccessFile(p0, "rw");
                        connectedPipeIndex = 0;
                        Vape.debugLog("[DiscordRPC] Successfully claimed primary pipe-0");
                        break;
                    } catch (Throwable ignored) {
                        try {
                            Thread.sleep(200L);
                        } catch (InterruptedException ignored2) {}
                    }
                }

                // Priority 2: If pipe 0 is still stubbornly locked, fall back to pipe 1-9
                if (pipe == null) {
                    for (int i = 1; i < 10; i++) {
                        File file = new File("\\\\.\\pipe\\discord-ipc-" + i);
                        try {
                            pipe = new RandomAccessFile(file, "rw");
                            connectedPipeIndex = i;
                            Vape.debugLog("[DiscordRPC] Connected to fallback pipe: " + i);
                            break;
                        } catch (Throwable ignored) {}
                    }
                }

                if (pipe == null) {
                    silenceCompetingRpc();
                    Thread.sleep(1500L);
                    continue;
                }

                // 2. Handshake with Discord IPC
                String handshake = "{\"v\":1,\"client_id\":\"" + CLIENT_ID + "\"}";
                sendFrame(pipe, 0, handshake);

                String dispatch = readFrame(pipe);
                Vape.debugLog("[DiscordRPC] Handshake response: " + dispatch);

                // 3. Send Initial Activity Frame
                this.sendActivity(pipe);
                this.needsUpdate = false;

                // 4. Presence Loop: aggressive 3.5s refresh heartbeat + continuous Lunar suppression
                long lastHeartbeat = System.currentTimeMillis();
                while (this.running.get()) {
                    long now = System.currentTimeMillis();

                    // If we're on a fallback pipe, periodically check if pipe 0 is free now
                    if (connectedPipeIndex > 0 && (now - lastHeartbeat > 4000L)) {
                        silenceCompetingRpc();
                        try {
                            File p0 = new File("\\\\.\\pipe\\discord-ipc-0");
                            RandomAccessFile primaryPipe = new RandomAccessFile(p0, "rw");
                            // Pipe 0 is now ours! Close fallback and promote to pipe 0
                            pipe.close();
                            pipe = primaryPipe;
                            connectedPipeIndex = 0;
                            sendFrame(pipe, 0, handshake);
                            readFrame(pipe);
                            this.sendActivity(pipe);
                            Vape.debugLog("[DiscordRPC] Promoted connection from fallback to primary pipe-0!");
                        } catch (Throwable ignored) {}
                    }

                    if (this.needsUpdate || (now - lastHeartbeat > 3500L)) {
                        this.sendActivity(pipe);
                        this.needsUpdate = false;
                        lastHeartbeat = now;
                    }

                    silenceCompetingRpc();
                    Thread.sleep(400L);
                }
            } catch (Throwable t) {
                Vape.debugLog("[DiscordRPC] Connection error: " + t);
                try {
                    Thread.sleep(1500L);
                } catch (InterruptedException ignored) {}
            } finally {
                if (pipe != null) {
                    try {
                        pipe.close();
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    private void sendActivity(RandomAccessFile pipe) throws Exception {
        int pid = 13370;
        try {
            String jvmName = java.lang.management.ManagementFactory.getRuntimeMXBean().getName();
            if (jvmName != null && jvmName.contains("@")) {
                pid = Integer.parseInt(jvmName.split("@")[0]);
            }
        } catch (Throwable ignored) {}

        String escapeDetails = escapeJson(this.currentDetails);
        String escapeState = escapeJson(this.currentState);
        long startSeconds = this.startTime / 1000L;

        String activityJson = "{"
                + "\"cmd\":\"SET_ACTIVITY\","
                + "\"args\":{"
                + "\"pid\":" + pid + ","
                + "\"activity\":{"
                + "\"name\":\"RumiV4\","
                + "\"type\":0,"
                + "\"details\":\"" + escapeDetails + "\","
                + "\"state\":\"" + escapeState + "\","
                + "\"timestamps\":{\"start\":" + startSeconds + "},"
                + "\"assets\":{"
                + "\"large_image\":\"" + LARGE_IMAGE_URL + "\","
                + "\"large_text\":\"RumiV4\""
                + "}"
                + "}"
                + "},"
                + "\"nonce\":\"" + UUID.randomUUID() + "\""
                + "}";

        sendFrame(pipe, 1, activityJson);
    }

    private static void sendFrame(RandomAccessFile pipe, int op, String json) throws Exception {
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(8 + payload.length);
        buffer.putInt(Integer.reverseBytes(op));
        buffer.putInt(Integer.reverseBytes(payload.length));
        buffer.put(payload);
        pipe.write(buffer.array());
    }

    private static String readFrame(RandomAccessFile pipe) throws Exception {
        byte[] header = new byte[8];
        pipe.readFully(header);
        ByteBuffer buf = ByteBuffer.wrap(header);
        int op = Integer.reverseBytes(buf.getInt());
        int len = Integer.reverseBytes(buf.getInt());
        if (len > 0) {
            byte[] payload = new byte[len];
            pipe.readFully(payload);
            return new String(payload, StandardCharsets.UTF_8);
        }
        return "";
    }

    private static String escapeJson(String raw) {
        if (raw == null) return "";
        return raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "").replace("\r", "");
    }

    @SuppressWarnings("deprecation")
    private static void silenceCompetingRpc() {
        try {
            // 1. Terminate or interrupt competing Discord RPC threads (Lunar Client RPC)
            for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
                Thread t = entry.getKey();
                if (t == Thread.currentThread()) continue;
                String name = t.getName().toLowerCase();
                if (name.contains("vape")) continue;

                boolean isCompetingRpc = name.contains("discord") || name.contains("ipc") || name.contains("presence")
                        || name.contains("drpc") || (name.contains("lunar") && (name.contains("rpc") || name.contains("discord")));

                if (!isCompetingRpc) {
                    for (StackTraceElement ste : entry.getValue()) {
                        String cls = ste.getClassName().toLowerCase();
                        if (cls.contains("discord") || cls.contains("discordipc") || cls.contains("drpc") || cls.contains("richpresence")
                                || (cls.contains("lunar") && (cls.contains("rpc") || cls.contains("discord")))) {
                            isCompetingRpc = true;
                            break;
                        }
                    }
                }

                if (isCompetingRpc) {
                    try {
                        t.interrupt();
                    } catch (Throwable ignored) {}
                    try {
                        t.stop();
                    } catch (Throwable ignored) {}
                }
            }

            // 2. Shut down known Lunar / Third-party Discord RPC libraries via reflection
            String[] targetClasses = new String[] {
                    "net.arikia.dev.drpc.DiscordRPC",
                    "com.jagrosh.discordipc.IPCClient",
                    "club.minr.discordipc.IPCClient",
                    "com.lunarclient.common.discord.DiscordManager",
                    "com.lunarclient.client.discord.DiscordManager"
            };
            for (String targetClass : targetClasses) {
                try {
                    Class<?> clazz = Class.forName(targetClass);
                    try {
                        clazz.getMethod("discordShutdown").invoke(null);
                    } catch (Throwable ignored) {}
                    try {
                        clazz.getMethod("discordClearPresence").invoke(null);
                    } catch (Throwable ignored) {}
                    try {
                        clazz.getMethod("shutdown").invoke(null);
                    } catch (Throwable ignored) {}
                    try {
                        clazz.getMethod("close").invoke(null);
                    } catch (Throwable ignored) {}
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }
}
