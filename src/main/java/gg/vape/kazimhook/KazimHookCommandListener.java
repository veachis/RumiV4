package gg.vape.kazimhook;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.EventListener;
import gg.vape.event.EventPriority;
import gg.vape.event.impl.EventPacketSend;
import gg.vape.mapping.MappedClasses;
import gg.vape.wrapper.impl.Packet;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Intercepts outgoing chat messages that start with {@code .kazim} (aliases:
 * {@code .kazimhook}, {@code .kh}) and runs the local profile commands instead
 * of letting the message reach the server.
 *
 * <pre>
 *   .kazim save &lt;name&gt;      capture the active profile into %APPDATA%\KazimHook
 *   .kazim share [name]      save + copy a KAZIMHOOK_XX_ share code to clipboard
 *   .kazim import [code]     import from the argument or from the clipboard
 *   .kazim load &lt;name&gt;      load a locally saved profile and apply it
 *   .kazim list              list local profiles
 *   .kazim del &lt;name&gt;       delete a local profile file
 *   .kazim dir               show the local directory
 * </pre>
 *
 * The chat input of old Minecraft versions is limited to 100 characters, so
 * the clipboard form of {@code import} is the intended path for the long
 * share codes.
 */
public final class KazimHookCommandListener implements EventListener {
    public static final KazimHookCommandListener INSTANCE = new KazimHookCommandListener();

    private static final String[] ROOTS = {".kazimhook", ".kazim", ".kh"};
    private static final Map<Class<?>, Object> MESSAGE_ACCESSORS = new ConcurrentHashMap<Class<?>, Object>();
    private static final Object NO_ACCESSOR = new Object();
    private static final String[] MESSAGE_METHOD_NAMES = {"getMessage", "message", "getChatMessage"};
    private static final String[] MESSAGE_FIELD_NAMES = {"message", "field_149439_a", "f_240951_"};

    private KazimHookCommandListener() {
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPacketSend(EventPacketSend event) {
        try {
            if (event == null || event.isCanceled()) {
                return;
            }
            Packet packet = event.getPacket();
            if (packet == null || packet.isNull()) {
                return;
            }
            tracePacket(packet);
            Class<?> chatPacketClass = MappedClasses.u7;
            if (chatPacketClass == null) {
                DEBUG_SEEN_NULL_CHAT_CLASS = true;
                Vape.debugLog("[KazimHook] diag: chat packet class is null");
                return;
            }
            if (!packet.isInstance(chatPacketClass)) {
                return;
            }
            DEBUG_SEEN_CHAT_PACKET = true;
            String message = readMessage(packet.getObject());
            if (message == null) {
                DEBUG_UNREADABLE_MESSAGE = true;
                Vape.debugLog("[KazimHook] diag: could not read chat message from "
                        + packet.getObject().getClass().getName());
                return;
            }
            Vape.debugLog("[KazimHook] diag: outgoing chat message = " + message);
            String trimmed = message.trim();
            String command = matchCommand(trimmed);
            if (command == null) {
                return;
            }
            DEBUG_MATCHED = trimmed;
            Vape.debugLog("[KazimHook] diag: command matched = " + trimmed);
            event.setCancelled(true);
            dispatch(trimmed.substring(command.length()).trim());
        }
        catch (Throwable failure) {
            DEBUG_FAILURE = failure.toString();
            Vape.debugLog("[KazimHook] diag: failure = " + failure);
            Vape.logThrowable(failure);
        }
    }

    /** Diagnostic counters, reported by {@code .kazim diag}. */
    public static volatile boolean DEBUG_SEEN_NULL_CHAT_CLASS = false;
    public static volatile boolean DEBUG_SEEN_CHAT_PACKET = false;
    public static volatile boolean DEBUG_UNREADABLE_MESSAGE = false;
    public static volatile String DEBUG_MATCHED = null;
    public static volatile String DEBUG_FAILURE = null;

    private static final java.util.Set<String> TRACED_PACKETS =
            java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    /** Logs each distinct outgoing packet class once, so the chain can be traced. */
    private static void tracePacket(Packet packet) {
        if (TRACED_PACKETS.size() >= 40) {
            return;
        }
        String name = packet.getObject().getClass().getName();
        if (TRACED_PACKETS.add(name)) {
            Vape.debugLog("[KazimHook] diag: outgoing packet seen = " + name);
        }
    }

    private static String matchCommand(String message) {
        String lower = message.toLowerCase(Locale.ROOT);
        for (String root : ROOTS) {
            if (lower.equals(root)) {
                return message;
            }
            if (lower.startsWith(root + " ")) {
                return message.substring(0, root.length());
            }
        }
        return null;
    }

    private static void dispatch(String arguments) {
        if (arguments.isEmpty()) {
            help();
            return;
        }
        String[] parts = arguments.split("\\s+");
        String subCommand = parts[0].toLowerCase(Locale.ROOT);

        if ("save".equals(subCommand)) {
            KazimHookProfiles.INSTANCE.commandSave(join(parts, 1));
            return;
        }
        if ("load".equals(subCommand)) {
            KazimHookProfiles.INSTANCE.commandLoad(join(parts, 1));
            return;
        }
        if ("share".equals(subCommand) || "export".equals(subCommand)) {
            KazimHookProfiles.INSTANCE.commandShare(join(parts, 1));
            return;
        }
        if ("import".equals(subCommand)) {
            KazimHookProfiles.INSTANCE.commandImport(join(parts, 1));
            return;
        }
        if ("list".equals(subCommand) || "ls".equals(subCommand)) {
            KazimHookProfiles.INSTANCE.commandList();
            return;
        }
        if ("del".equals(subCommand) || "delete".equals(subCommand) || "remove".equals(subCommand)) {
            KazimHookProfiles.INSTANCE.commandDelete(join(parts, 1));
            return;
        }
        if ("dir".equals(subCommand) || "path".equals(subCommand) || "folder".equals(subCommand)) {
            KazimHookProfiles.INSTANCE.commandDirectory();
            return;
        }
        if ("diag".equals(subCommand) || "debug".equals(subCommand)) {
            diag();
            return;
        }
        if ("help".equals(subCommand) || "?".equals(subCommand)) {
            help();
            return;
        }
        help();
    }

    private static void diag() {
        StringBuilder builder = new StringBuilder();
        builder.append("chat-class=").append(MappedClasses.u7 == null ? "NULL" : MappedClasses.u7.getName());
        builder.append(", saw-chat=").append(DEBUG_SEEN_CHAT_PACKET);
        builder.append(", null-class=").append(DEBUG_SEEN_NULL_CHAT_CLASS);
        builder.append(", unreadable=").append(DEBUG_UNREADABLE_MESSAGE);
        builder.append(", matched=").append(DEBUG_MATCHED == null ? "-" : DEBUG_MATCHED);
        builder.append(", failure=").append(DEBUG_FAILURE == null ? "-" : DEBUG_FAILURE);
        KazimHookProfiles.INSTANCE.notifyDiag(builder.toString());
    }

    private static String join(String[] parts, int from) {
        if (from >= parts.length) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int index = from; index < parts.length; index++) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(parts[index]);
        }
        return builder.toString();
    }

    private static void help() {
        KazimHookProfiles.INSTANCE.commandDirectory();
        KazimHookProfiles.INSTANCE.commandList();
    }

    private static String readMessage(Object packetInstance) {
        if (packetInstance == null) {
            return null;
        }
        Class<?> type = packetInstance.getClass();
        Object accessor = MESSAGE_ACCESSORS.get(type);
        if (accessor == null) {
            accessor = resolveAccessor(type);
            MESSAGE_ACCESSORS.put(type, accessor);
        }
        if (accessor == NO_ACCESSOR) {
            return null;
        }
        try {
            Object value;
            if (accessor instanceof Method) {
                value = ((Method)accessor).invoke(packetInstance);
            }
            else {
                value = ((Field)accessor).get(packetInstance);
            }
            return value instanceof String ? (String)value : null;
        }
        catch (Throwable failure) {
            MESSAGE_ACCESSORS.put(type, NO_ACCESSOR);
            return null;
        }
    }

    private static Object resolveAccessor(Class<?> type) {
        Class<?> current = type;
        while (current != null && current != Object.class) {
            for (String name : MESSAGE_METHOD_NAMES) {
                try {
                    Method method = current.getDeclaredMethod(name);
                    if (method.getReturnType() == String.class && method.getParameterTypes().length == 0) {
                        method.setAccessible(true);
                        return method;
                    }
                }
                catch (NoSuchMethodException missing) {
                    // try the next candidate
                }
                catch (Throwable unusable) {
                    // fall through to the field / next candidate
                }
            }
            for (String name : MESSAGE_FIELD_NAMES) {
                try {
                    Field field = current.getDeclaredField(name);
                    if (field.getType() == String.class) {
                        field.setAccessible(true);
                        return field;
                    }
                }
                catch (NoSuchFieldException missing) {
                    // try the next candidate
                }
                catch (Throwable unusable) {
                    // fall through
                }
            }
            current = current.getSuperclass();
        }
        return NO_ACCESSOR;
    }
}
