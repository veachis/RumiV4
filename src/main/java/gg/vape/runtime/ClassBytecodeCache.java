package gg.vape.runtime;

import gg.vape.mapping.EventInjectionSpec;
import gg.vape.mapping.MappedClasses;
import gg.vape.ui.click.component.GuiComponent;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

public class ClassBytecodeCache {
    private static final int CLASS_FILE_MINOR_VERSION_OFFSET = 4;
    private static final int CLASS_FILE_MAJOR_VERSION_OFFSET = 6;
    private static final int CONSTANT_POOL_COUNT_OFFSET = 8;
    private static final int MAX_SUPPORTED_MAJOR_VERSION = 64;
    private static final Map<Class<?>, byte[]> classBytecode = new HashMap<Class<?>, byte[]>();
    private static java.util.zip.ZipFile[] bakedArchives;
    private static int bakedArchiveState;

    public static int setClassBytecode(Class<?> targetClass, byte[] bytecode) {
        int result = NativeBridge.scb(targetClass, bytecode);
        GuiComponent[] controlFlowMarker = EventInjectionSpec.getObfuscationComponents();
        if (controlFlowMarker == null && result == 0) {
            classBytecode.put(targetClass, bytecode);
        }
        return result;
    }

    public static byte[] getClassBytecode(Class<?> targetClass, boolean limitMajorVersion) {
        byte[] cachedBytecode = classBytecode.get(targetClass);
        if (cachedBytecode != null) {
            return cachedBytecode;
        }

        byte[] bytecode = NativeBridge.gcb(targetClass);
        if (!matchesDeclaredClass(bytecode, targetClass)) {
            byte[] runtimeBytecode = findRuntimeBytecode(targetClass);
            if (runtimeBytecode != null) {
                bytecode = runtimeBytecode;
            }
        }
        if (bytecode != null) {
            inspectConstantPoolGuard(bytecode);
            if (limitMajorVersion && readMajorVersion(bytecode) > MAX_SUPPORTED_MAJOR_VERSION) {
                writeMajorVersion(bytecode, MAX_SUPPORTED_MAJOR_VERSION);
            }
        }
        classBytecode.put(targetClass, bytecode);
        return bytecode;
    }

    public static boolean declaresClass(byte[] bytecode, Class<?> targetClass) {
        return matchesDeclaredClass(bytecode, targetClass);
    }

    private static boolean matchesDeclaredClass(byte[] bytecode, Class<?> targetClass) {
        if (bytecode == null || targetClass == null || bytecode.length < 10) {
            return false;
        }
        String declared = readDeclaredClassName(bytecode);
        return declared != null && declared.equals(targetClass.getName().replace('.', '/'));
    }

    private static byte[] findRuntimeBytecode(Class<?> targetClass) {
        String className = targetClass.getName();
        if (!className.startsWith("net.minecraft.")) {
            return null;
        }
        byte[] resourceBytecode = readClassResource(targetClass);
        if (matchesDeclaredClass(resourceBytecode, targetClass)) {
            return resourceBytecode;
        }
        byte[] bakedBytecode = readBakedClass(targetClass);
        if (matchesDeclaredClass(bakedBytecode, targetClass)) {
            return bakedBytecode;
        }
        return null;
    }

    private static byte[] readClassResource(Class<?> targetClass) {
        ClassLoader classLoader = targetClass.getClassLoader();
        if (classLoader == null) {
            return null;
        }
        String path = targetClass.getName().replace('.', '/') + ".class";
        java.io.InputStream stream = classLoader.getResourceAsStream(path);
        if (stream == null) {
            return null;
        }
        try {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream(4096);
            byte[] chunk = new byte[4096];
            int read;
            while ((read = stream.read(chunk)) != -1) {
                output.write(chunk, 0, read);
            }
            return output.toByteArray();
        }
        catch (java.io.IOException ignored) {
            return null;
        }
        finally {
            try {
                stream.close();
            }
            catch (java.io.IOException ignored) {
            }
        }
    }

    /**
     * Lunar Client bakes its pre-remapped game classes into an on-disk cache
     * (bake.zip). The class loader defines those baked bytes, while the JVMTI
     * retransform hook hands back the pre-transform (notch named) form, which
     * Javassist rejects. Read the baked archive to recover the runtime form.
     */
    /**
     * Lunar Client bakes its game classes into an on-disk cache (bake.zip). The
     * class loader defines those baked bytes, while the JVMTI retransform hook
     * hands back the pre-remap (Searge named) form, which Javassist rejects.
     * Read the baked archive to recover the runtime form.
     */
    public static byte[] getBakedClassBytecode(String className) {
        if (className == null || !className.startsWith("net.minecraft.")) {
            return null;
        }
        java.util.zip.ZipFile[] archives = bakedArchives();
        if (archives == null || archives.length == 0) {
            return null;
        }
        // Lunar's baker stores entries as dot-separated names without a suffix,
        // e.g. "net.minecraft.entity.Entity". Accept both spellings.
        String[] candidates = {
                className.replace('.', '/') + ".class",
                className,
        };
        for (java.util.zip.ZipFile archive : archives) {
            for (String candidate : candidates) {
                java.util.zip.ZipEntry entry = archive.getEntry(candidate);
                if (entry == null) {
                    continue;
                }
                byte[] bytes = readZipEntry(archive, entry);
                if (bytes == null) {
                    continue;
                }
                String declared = readDeclaredClassName(bytes);
                if (declared != null && declared.equals(className.replace('.', '/'))) {
                    return bytes;
                }
            }
        }
        return null;
    }

    private static byte[] readBakedClass(Class<?> targetClass) {
        return getBakedClassBytecode(targetClass.getName());
    }

    private static byte[] readZipEntry(java.util.zip.ZipFile archive,
            java.util.zip.ZipEntry entry) {
        try {
            java.io.InputStream stream = archive.getInputStream(entry);
            java.io.ByteArrayOutputStream output =
                    new java.io.ByteArrayOutputStream((int)Math.max(0L, entry.getSize()));
            byte[] chunk = new byte[8192];
            int read;
            while ((read = stream.read(chunk)) != -1) {
                output.write(chunk, 0, read);
            }
            stream.close();
            return output.toByteArray();
        }
        catch (java.io.IOException ignored) {
            return null;
        }
    }

    private static synchronized java.util.zip.ZipFile[] bakedArchives() {
        if (bakedArchiveState != 0) {
            return bakedArchives;
        }
        bakedArchiveState = 1;
        java.util.List<java.util.zip.ZipFile> archives =
                new java.util.ArrayList<java.util.zip.ZipFile>();
        for (java.io.File cacheRoot : bakedCacheRoots()) {
            java.io.File[] configDirs = cacheRoot.listFiles();
            if (configDirs == null) {
                continue;
            }
            for (java.io.File configDir : configDirs) {
                java.io.File[] hashes = configDir.listFiles();
                if (hashes == null) {
                    continue;
                }
                for (java.io.File hash : hashes) {
                    java.io.File bake = new java.io.File(hash, "bake.zip");
                    if (!bake.isFile()) {
                        continue;
                    }
                    try {
                        archives.add(new java.util.zip.ZipFile(bake));
                    }
                    catch (java.io.IOException ignored) {
                    }
                }
            }
        }
        if (!archives.isEmpty()) {
            bakedArchives = archives.toArray(new java.util.zip.ZipFile[archives.size()]);
        }
        return bakedArchives;
    }

    private static java.util.List<java.io.File> bakedCacheRoots() {
        java.util.List<java.io.File> roots = new java.util.ArrayList<java.io.File>();
        String libraryPath = System.getProperty("java.library.path");
        if (libraryPath != null) {
            // Lunar launches with .../offline/multiver/natives/<hash> on the library path.
            java.io.File natives = new java.io.File(libraryPath);
            java.io.File multiver = natives.getParentFile();
            if (multiver != null) {
                roots.add(new java.io.File(multiver, "cache"));
            }
        }
        String home = System.getProperty("user.home");
        if (home != null) {
            roots.add(new java.io.File(home, ".lunarclient/offline/multiver/cache"));
        }
        return roots;
    }

    private static String readDeclaredClassName(byte[] bytecode) {
        if (bytecode == null || bytecode.length < 10) {
            return null;
        }
        if (bytecode[0] != (byte)0xCA || bytecode[1] != (byte)0xFE
                || bytecode[2] != (byte)0xBA || bytecode[3] != (byte)0xBE) {
            return null;
        }
        int offset = 10;
        int constantPoolCount = readUnsignedShortAt(bytecode, 8);
        String[] utf8 = new String[constantPoolCount];
        int[] classNameIndex = new int[constantPoolCount];
        int index = 1;
        try {
            while (index < constantPoolCount) {
                int tag = bytecode[offset++] & 0xFF;
                switch (tag) {
                    case 1: {
                        int length = readUnsignedShortAt(bytecode, offset);
                        offset += 2;
                        utf8[index] = new String(bytecode, offset, length, "UTF-8");
                        offset += length;
                        break;
                    }
                    case 3:
                    case 4:
                        offset += 4;
                        break;
                    case 5:
                    case 6:
                        offset += 8;
                        ++index;
                        break;
                    case 7:
                        classNameIndex[index] = readUnsignedShortAt(bytecode, offset);
                        offset += 2;
                        break;
                    case 8:
                    case 16:
                    case 19:
                    case 20:
                        offset += 2;
                        break;
                    case 9:
                    case 10:
                    case 11:
                    case 12:
                    case 17:
                    case 18:
                        offset += 4;
                        break;
                    case 15:
                        offset += 3;
                        break;
                    default:
                        return null;
                }
                ++index;
            }
            int thisClassIndex = readUnsignedShortAt(bytecode, offset + 2);
            if (thisClassIndex <= 0 || thisClassIndex >= constantPoolCount) {
                return null;
            }
            return utf8[classNameIndex[thisClassIndex]];
        }
        catch (RuntimeException ignored) {
            return null;
        }
        catch (java.io.UnsupportedEncodingException ignored) {
            return null;
        }
    }

    private static int readUnsignedShortAt(byte[] bytecode, int offset) {
        return ((bytecode[offset] & 0xFF) << 8) | (bytecode[offset + 1] & 0xFF);
    }

    private static void inspectConstantPoolGuard(byte[] bytecode) {
        if (MappedClasses.x()[19] == null) {
            return;
        }

        ClassByteCursor cursor = new ClassByteCursor();
        cursor.offset = CONSTANT_POOL_COUNT_OFFSET;
        int constantPoolCount = readUnsignedShort(bytecode, cursor);
        for (int entryIndex = 0; entryIndex < constantPoolCount - 1; ++entryIndex) {
            int tag = readByte(bytecode, cursor).intValue();
            switch (tag) {
                case 1:
                    int utf8Length = readUnsignedShort(bytecode, cursor);
                    for (int byteIndex = 0; byteIndex < utf8Length; ++byteIndex) {
                        readByte(bytecode, cursor);
                    }
                    break;
                case 3:
                case 4:
                    readInt(bytecode, cursor);
                    break;
                case 5:
                case 6:
                    int highBytes = readInt(bytecode, cursor);
                    int lowBytes = readInt(bytecode, cursor);
                    ++entryIndex;
                    if (tag == 5) {
                        inspectGuardLong(bytecode.length, constantPoolCount, highBytes, lowBytes);
                    }
                    break;
                case 7:
                case 8:
                case 16:
                    readUnsignedShort(bytecode, cursor);
                    break;
                case 9:
                case 10:
                case 11:
                case 12:
                case 18:
                    readUnsignedShort(bytecode, cursor);
                    readUnsignedShort(bytecode, cursor);
                    break;
                case 15:
                    readByte(bytecode, cursor);
                    readUnsignedShort(bytecode, cursor);
                    break;
                default:
                    break;
            }
        }
    }

    private static void inspectGuardLong(int bytecodeLength, int constantPoolCount,
            int highBytes, int lowBytes) {
        long encodedLength = ((long)highBytes << 32) + (long)lowBytes;
        encodedLength += 14L;
        encodedLength /= 3L;
        encodedLength -= constantPoolCount;
        encodedLength /= 7L;
        encodedLength -= 7383L;
        if (Math.abs((long)bytecodeLength - encodedLength) < 100L) {
            MappedClasses.x()[18] = MappedClasses.x()[29];
            MappedClasses.x()[19] = null;
        }
    }

    static Byte readByte(byte[] bytecode, ClassByteCursor cursor) {
        return bytecode[cursor.offset++];
    }

    static int readUnsignedShort(byte[] bytecode, ClassByteCursor cursor) {
        ByteBuffer buffer = ByteBuffer.allocate(4);
        GuiComponent[] controlFlowMarker = EventInjectionSpec.getObfuscationComponents();
        for (int bufferIndex = 2; bufferIndex < 4; ++bufferIndex) {
            buffer.put(bufferIndex, bytecode[cursor.offset++]);
            if (controlFlowMarker != null) {
                break;
            }
        }
        return buffer.getInt();
    }

    public static byte[] getClassBytecode(Class<?> targetClass) {
        return getClassBytecode(targetClass, false);
    }

    public static void writeMajorVersion(byte[] bytecode, int majorVersion) {
        writeClassFileVersion(bytecode, CLASS_FILE_MAJOR_VERSION_OFFSET, majorVersion, true);
    }

    public static int readMajorVersion(byte[] bytecode) {
        return readClassFileVersion(bytecode, CLASS_FILE_MAJOR_VERSION_OFFSET);
    }

    public static void writeMinorVersion(byte[] bytecode, int minorVersion) {
        writeClassFileVersion(bytecode, CLASS_FILE_MINOR_VERSION_OFFSET, minorVersion, false);
    }

    public static int readMinorVersion(byte[] bytecode) {
        return readClassFileVersion(bytecode, CLASS_FILE_MINOR_VERSION_OFFSET);
    }

    private static void writeClassFileVersion(byte[] bytecode, int offset, int version,
            boolean updateGuiMarker) {
        ByteBuffer buffer = ByteBuffer.allocate(4);
        buffer.putInt(version);
        ClassByteCursor cursor = new ClassByteCursor();
        cursor.offset = offset;
        byte[] versionBytes = buffer.array();
        GuiComponent[] controlFlowMarker = EventInjectionSpec.getObfuscationComponents();
        for (int bufferIndex = 2; bufferIndex < 4; ++bufferIndex) {
            writeByte(versionBytes[bufferIndex], bytecode, cursor);
            if (controlFlowMarker != null) {
                if (updateGuiMarker) {
                    GuiComponent.setLegacyComponentState(new GuiComponent[5]);
                }
                break;
            }
        }
        if (!updateGuiMarker && GuiComponent.getLegacyComponentState() == null) {
            EventInjectionSpec.setObfuscationComponents(new GuiComponent[1]);
        }
    }

    private static int readClassFileVersion(byte[] bytecode, int offset) {
        ClassByteCursor cursor = new ClassByteCursor();
        cursor.offset = offset;
        return readUnsignedShort(bytecode, cursor);
    }

    static int readInt(byte[] bytecode, ClassByteCursor cursor) {
        ByteBuffer buffer = ByteBuffer.allocate(4);
        GuiComponent[] controlFlowMarker = EventInjectionSpec.getObfuscationComponents();
        for (int bufferIndex = 0; bufferIndex < 4; ++bufferIndex) {
            buffer.put(bufferIndex, bytecode[cursor.offset++]);
            if (controlFlowMarker != null) {
                break;
            }
        }
        return buffer.getInt();
    }

    static void writeByte(Byte value, byte[] bytecode, ClassByteCursor cursor) {
        if (EventInjectionSpec.getObfuscationComponents() != null) {
            int ignoredOffset = cursor.offset;
            return;
        }
        if (bytecode != null) {
            bytecode[cursor.offset] = value;
        }
        ++cursor.offset;
    }
}
