package gg.vape.kazimhook;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Local file storage for KazimHook profiles and generated share codes.
 *
 * <p>Everything lives under {@code %APPDATA%\KazimHook} (falling back to
 * {@code ~/.kazimhook} when {@code APPDATA} is unavailable):</p>
 * <pre>
 *   KazimHook/
 *     profiles/&lt;name&gt;.json          saved configuration documents
 *     share/&lt;name&gt;.kazimcode.txt    the last share code written for a name
 *     kazimhook.log                  optional human-readable notes
 * </pre>
 *
 * <p>No network access happens anywhere in this class: saving and sharing is
 * local-first by design.</p>
 */
public final class KazimHookStore {
    public static final String DOCUMENT_FORMAT = "kazimhook-profile";
    public static final int DOCUMENT_FORMAT_VERSION = 1;

    private final File root;
    private final File profilesDirectory;
    private final File shareDirectory;

    public KazimHookStore() {
        this(defaultRoot());
    }

    public KazimHookStore(File root) {
        this.root = root;
        this.profilesDirectory = new File(root, "profiles");
        this.shareDirectory = new File(root, "share");
    }

    public static File defaultRoot() {
        String appData = System.getenv("APPDATA");
        File base;
        if (appData != null && !appData.trim().isEmpty()) {
            base = new File(appData);
        }
        else {
            base = new File(System.getProperty("user.home", "."));
        }
        return new File(base, "KazimHook");
    }

    public File getRoot() {
        return this.root;
    }

    public File getProfilesDirectory() {
        return this.profilesDirectory;
    }

    public File getShareDirectory() {
        return this.shareDirectory;
    }

    public void ensureDirectories() throws IOException {
        Files.createDirectories(this.profilesDirectory.toPath());
        Files.createDirectories(this.shareDirectory.toPath());
    }

    /** File-system safe file name for a display name. */
    public static String slug(String name) {
        String source = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        StringBuilder builder = new StringBuilder(source.length());
        boolean lastDash = false;
        for (int index = 0; index < source.length(); index++) {
            char character = source.charAt(index);
            boolean keep = (character >= 'a' && character <= 'z')
                    || (character >= '0' && character <= '9')
                    || character == '.' || character == '_' || character == '-';
            if (keep) {
                builder.append(character);
                lastDash = false;
            }
            else if (!lastDash) {
                builder.append('-');
                lastDash = true;
            }
        }
        String slug = builder.toString();
        while (slug.startsWith("-") || slug.startsWith(".")) {
            slug = slug.substring(1);
        }
        while (slug.endsWith("-") || slug.endsWith(".")) {
            slug = slug.substring(0, slug.length() - 1);
        }
        if (slug.length() > 48) {
            slug = slug.substring(0, 48);
        }
        if (slug.isEmpty()) {
            slug = "profile-" + System.currentTimeMillis();
        }
        return slug;
    }

    public File profileFile(String name) {
        return new File(this.profilesDirectory, slug(name) + ".json");
    }

    /** Resolves a stored profile by display name or file slug, or null. */
    public File resolve(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        File direct = profileFile(name);
        if (direct.isFile()) {
            return direct;
        }
        String wanted = name.trim().toLowerCase(Locale.ROOT);
        for (StoredProfile stored : list()) {
            if (stored.getDisplayName().toLowerCase(Locale.ROOT).equals(wanted)
                    || stored.getSlug().equals(wanted)) {
                return stored.getFile();
            }
        }
        return null;
    }

    public JsonObject read(File file) throws IOException {
        byte[] bytes = Files.readAllBytes(file.toPath());
        try {
            JsonElement parsed = new JsonParser().parse(new String(bytes, StandardCharsets.UTF_8));
            if (parsed == null || !parsed.isJsonObject()) {
                throw new IOException("stored profile is not a JSON object: " + file.getName());
            }
            return parsed.getAsJsonObject();
        }
        catch (JsonSyntaxException malformed) {
            throw new IOException("stored profile is not valid JSON: " + file.getName());
        }
    }

    /** Writes the document atomically (temp file + replace). */
    public void write(JsonObject document, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null) {
            Files.createDirectories(parent.toPath());
        }
        File temp = new File(target.getAbsolutePath() + ".tmp");
        Files.write(temp.toPath(), document.toString().getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
            return;
        }
        catch (AtomicMoveNotSupportedException unsupported) {
            // fall through to the non-atomic replace below
        }
        catch (FileAlreadyExistsException exists) {
            // Windows refuses to atomically replace; delete then move
        }
        Files.deleteIfExists(target.toPath());
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
        }
        catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Writes the document into the profiles directory, returning the file. */
    public File writeProfile(String name, JsonObject document) throws IOException {
        ensureDirectories();
        File target = profileFile(name);
        write(document, target);
        return target;
    }

    public File writeShareCode(String name, String code) throws IOException {
        ensureDirectories();
        File target = new File(this.shareDirectory, slug(name) + ".kazimcode.txt");
        Files.write(target.toPath(), code.getBytes(StandardCharsets.UTF_8));
        return target;
    }

    public List<StoredProfile> list() {
        File[] files = this.profilesDirectory.listFiles();
        if (files == null || files.length == 0) {
            return Collections.emptyList();
        }
        List<StoredProfile> stored = new ArrayList<StoredProfile>();
        for (File file : files) {
            if (!file.isFile() || !file.getName().toLowerCase(Locale.ROOT).endsWith(".json")) {
                continue;
            }
            String fallbackName = file.getName().substring(0, file.getName().length() - 5);
            try {
                JsonObject document = read(file);
                JsonElement nameElement = document.get("name");
                String displayName = nameElement != null && nameElement.isJsonPrimitive()
                        ? nameElement.getAsString() : fallbackName;
                long updatedAt = readLong(document, "updatedAt", file.lastModified());
                String clientVersion = readString(document, "clientVersion");
                stored.add(new StoredProfile(file, displayName, fallbackName, updatedAt,
                        file.length(), clientVersion, true));
            }
            catch (IOException unreadable) {
                stored.add(new StoredProfile(file, fallbackName, fallbackName,
                        file.lastModified(), file.length(), null, false));
            }
        }
        Collections.sort(stored, new Comparator<StoredProfile>() {
            @Override
            public int compare(StoredProfile first, StoredProfile second) {
                return Long.compare(second.getUpdatedAt(), first.getUpdatedAt());
            }
        });
        return stored;
    }

    public boolean delete(String name) {
        File file = resolve(name);
        if (file == null) {
            return false;
        }
        try {
            return Files.deleteIfExists(file.toPath());
        }
        catch (IOException failure) {
            return false;
        }
    }

    private static long readLong(JsonObject object, String key, long fallback) {
        JsonElement element = object.get(key);
        if (element != null && element.isJsonPrimitive()) {
            try {
                return element.getAsLong();
            }
            catch (RuntimeException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static String readString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }

    /** One stored profile file. */
    public static final class StoredProfile {
        private final File file;
        private final String displayName;
        private final String slug;
        private final long updatedAt;
        private final long sizeBytes;
        private final String clientVersion;
        private final boolean readable;

        StoredProfile(File file, String displayName, String slug, long updatedAt,
                      long sizeBytes, String clientVersion, boolean readable) {
            this.file = file;
            this.displayName = displayName;
            this.slug = slug;
            this.updatedAt = updatedAt;
            this.sizeBytes = sizeBytes;
            this.clientVersion = clientVersion;
            this.readable = readable;
        }

        public File getFile() {
            return this.file;
        }

        public String getDisplayName() {
            return this.displayName;
        }

        public String getSlug() {
            return this.slug;
        }

        public long getUpdatedAt() {
            return this.updatedAt;
        }

        public long getSizeBytes() {
            return this.sizeBytes;
        }

        public String getClientVersion() {
            return this.clientVersion;
        }

        public boolean isReadable() {
            return this.readable;
        }
    }
}
