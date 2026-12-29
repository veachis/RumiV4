package gg.vape.kazimhook;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.vape.Vape;
import gg.vape.config.Profile;
import gg.vape.manager.client.ProfilesManager;
import gg.vape.notification.NotificationManager;
import gg.vape.utils.ClipboardUtil;
import gg.vape.utils.RenderThreadTaskQueue;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Local (off-cloud) profile save / share / import for the client.
 *
 * <p>This is an additive layer next to the stock {@code ProfilesManager}: the
 * active configuration is captured exactly the same way a normal profile save
 * captures it, but the result is written to {@code %APPDATA%\KazimHook} and is
 * never uploaded anywhere. Sharing produces a self-contained code that starts
 * with {@code KAZIMHOOK_XX_} followed by the encrypted, compressed document;
 * importing the code recreates the profile and applies it.</p>
 *
 * <p>Threading: methods named {@code command*} are safe from any thread (they
 * hop to the client thread when the GUI/profile system must be touched and to
 * a short-lived worker for IO and cryptography). The plain methods must run on
 * the client thread.</p>
 */
public final class KazimHookProfiles {
    public static final KazimHookProfiles INSTANCE = new KazimHookProfiles();

    private static final String NOTIFICATION_TITLE = "KazimHook";
    private static final long NOTIFICATION_DURATION_MS = 7000L;
    private static final int LIST_TEXT_LIMIT = 220;
    private static final String CLIENT_VERSION = "4.21";

    private final KazimHookStore store = new KazimHookStore();

    private KazimHookProfiles() {
    }

    public KazimHookStore getStore() {
        return this.store;
    }

    /** Called once during client start-up. */
    public void initialize() {
        try {
            this.store.ensureDirectories();
            Vape.debugLog("[KazimHook] local profile directory: "
                    + this.store.getProfilesDirectory().getAbsolutePath());
        }
        catch (IOException failure) {
            Vape.logThrowable(failure);
        }
    }

    /** Automatically loads the saved profile from disk on startup if available. */
    public void autoLoadOnStartup() {
        try {
            this.store.ensureDirectories();
            ProfilesManager manager = Vape.INSTANCE.getProfilesManager();
            if (manager == null) {
                return;
            }
            List<KazimHookStore.StoredProfile> profiles = (List<KazimHookStore.StoredProfile>)this.store.list();
            if (profiles == null || profiles.isEmpty()) {
                return;
            }
            boolean hadLoadedProfiles = !manager.getProfiles().isEmpty();
            if (!hadLoadedProfiles) {
                Profile firstLoaded = null;
                for (int i = 0; i < profiles.size(); ++i) {
                    File file = profiles.get(i).getFile();
                    if (file == null || !file.exists()) continue;
                    try {
                        JsonObject doc = this.store.read(file);
                        Profile loaded = this.applyDocument(doc, i == 0);
                        if (firstLoaded == null) {
                            firstLoaded = loaded;
                        }
                    }
                    catch (Throwable ignored) {
                    }
                }
                if (firstLoaded != null) {
                    gg.vape.config.PublicProfileSettings.setSelectedProfile(Vape.INSTANCE.getPublicProfileSettings(), firstLoaded);
                    Vape.debugLog("[KazimHook] auto-loaded profile from profiles dir: " + firstLoaded.getName());
                }
            } else {
                for (KazimHookStore.StoredProfile stored : profiles) {
                    File file = stored.getFile();
                    if (file == null || !file.exists()) continue;
                    try {
                        JsonObject doc = this.store.read(file);
                        String name = readString(doc, "name");
                        if (name != null && manager.getProfileByName(name.trim()) == null) {
                            this.applyDocument(doc, false);
                        }
                    }
                    catch (Throwable ignored) {
                    }
                }
            }
        }
        catch (Throwable failure) {
            Vape.logThrowable(failure);
        }
    }

    // ------------------------------------------------------------------
    // client-thread building blocks
    // ------------------------------------------------------------------

    /** Captures the active profile and wraps it into a shareable document. */
    public JsonObject buildActiveDocument(String requestedName) {
        ProfilesManager manager = Vape.INSTANCE.getProfilesManager();
        Profile active = manager == null ? null : manager.getActiveProfileOrNull();
        if (active == null) {
            throw new IllegalStateException("there is no active profile to capture");
        }
        active.captureCurrentState();
        JsonObject profileJson = active.toJson(false);
        String displayName = requestedName == null || requestedName.trim().isEmpty()
                ? active.getName() : requestedName.trim();
        if (displayName == null || displayName.trim().isEmpty()) {
            displayName = "Profile " + new SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ROOT)
                    .format(new Date());
        }

        long now = System.currentTimeMillis();
        JsonObject document = new JsonObject();
        document.addProperty("format", KazimHookStore.DOCUMENT_FORMAT);
        document.addProperty("formatVersion", KazimHookStore.DOCUMENT_FORMAT_VERSION);
        document.addProperty("name", displayName);
        document.addProperty("clientVersion", CLIENT_VERSION);
        document.addProperty("createdAt", now);
        document.addProperty("updatedAt", now);
        document.add("profile", profileJson);

        try {
            File existing = this.store.resolve(displayName);
            if (existing != null) {
                JsonObject previous = this.store.read(existing);
                JsonElement createdAt = previous.get("createdAt");
                if (createdAt != null && createdAt.isJsonPrimitive()) {
                    document.addProperty("createdAt", createdAt.getAsLong());
                }
            }
        }
        catch (Exception ignored) {
            // a brand new document is fine
        }
        return document;
    }

    /** Builds a fresh, locally owned {@link Profile} from a document. */
    public Profile createProfileFromDocument(JsonObject document) {
        JsonElement profileElement = document.get("profile");
        if (profileElement == null || !profileElement.isJsonObject()) {
            throw new IllegalArgumentException("this document does not contain a profile");
        }
        JsonObject profileJson = profileElement.getAsJsonObject().deepCopy();
        profileJson.remove("profileId");
        profileJson.remove("uuid");
        profileJson.remove("metadata");

        String name = readString(document, "name");
        if (name == null || name.trim().isEmpty()) {
            name = readString(profileJson, "name");
        }
        if (name == null || name.trim().isEmpty()) {
            name = "Imported " + new SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ROOT)
                    .format(new Date());
        }
        name = name.trim();
        profileJson.addProperty("name", name.length() > 48 ? name.substring(0, 47) : name);
        if (!profileJson.has("version")) {
            profileJson.addProperty("version", CLIENT_VERSION);
        }

        Profile profile = new Profile(name, CLIENT_VERSION, true);
        profile.loadJson(profileJson);
        profile.setLocalId(UUID.randomUUID());
        profile.setDirty(false);
        return profile;
    }

    /** Adds the profile to the client list (or updates existing profile with the same name) and applies it. */
    public Profile applyDocument(JsonObject document, boolean apply) {
        Profile profile = createProfileFromDocument(document);
        ProfilesManager manager = Vape.INSTANCE.getProfilesManager();
        if (manager == null) {
            throw new IllegalStateException("profile manager is not ready yet");
        }
        Profile existing = manager.getProfileByName(profile.getName());
        if (existing != null) {
            UUID preservedId = existing.getLocalId();
            existing.loadJson(profile.toJson(false));
            existing.setLocalId(preservedId);
            existing.setDirty(false);
            if (apply) {
                if (existing.equals(manager.getActiveProfileOrNull())) {
                    manager.resetAllSettings();
                    existing.apply();
                } else {
                    manager.switchProfile(existing);
                }
            }
            return existing;
        }
        try {
            manager.addProfile(profile, false);
        }
        catch (Throwable guiFailure) {
            Vape.logThrowable(guiFailure);
            manager.getProfiles().add(profile);
        }
        if (apply) {
            manager.switchProfile(profile);
        }
        profile.setDirty(false);
        return profile;
    }

    // ------------------------------------------------------------------
    // command surface (thread-safe)
    // ------------------------------------------------------------------

    public void commandSave(String name) {
        runOnClientThread(new Runnable() {
            @Override
            public void run() {
                try {
                    String displayName = saveActiveLocally(name);
                    KazimHookProfiles.notify("saved '" + displayName + "' to "
                            + KazimHookProfiles.this.store.getProfilesDirectory().getAbsolutePath());
                }
                catch (Throwable failure) {
                    notifyFailure("save", failure);
                }
            }
        });
    }

    public void commandShare(String name) {
        runOnClientThread(new Runnable() {
            @Override
            public void run() {
                try {
                    final JsonObject document = buildActiveDocument(name);
                    final String displayName = document.get("name").getAsString();
                    try {
                        KazimHookProfiles.this.store.writeProfile(displayName, document);
                    }
                    catch (IOException ioFailure) {
                        Vape.logThrowable(ioFailure);
                    }
                    runAsync("kazimhook-share", new Runnable() {
                        @Override
                        public void run() {
                            try {
                                String code = KazimHookShareCode.encode(document.toString());
                                ClipboardUtil.setText(code);
                                try {
                                    KazimHookProfiles.this.store.writeShareCode(displayName, code);
                                }
                                catch (IOException ioFailure) {
                                    Vape.logThrowable(ioFailure);
                                }
                                KazimHookProfiles.notify("share code for '" + displayName + "' copied to clipboard ("
                                        + code.length() + " characters)");
                            }
                            catch (Throwable failure) {
                                notifyFailure("share", failure);
                            }
                        }
                    });
                }
                catch (Throwable failure) {
                    notifyFailure("share", failure);
                }
            }
        });
    }

    public void commandLoad(String name) {
        runAsync("kazimhook-load", new Runnable() {
            @Override
            public void run() {
                try {
                    final JsonObject document = readStoredDocument(name);
                    runOnClientThread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Profile profile = applyDocument(document, true);
                                KazimHookProfiles.notify("loaded '" + profile.getName() + "' from local store");
                            }
                            catch (Throwable failure) {
                                notifyFailure("load", failure);
                            }
                        }
                    });
                }
                catch (Throwable failure) {
                    notifyFailure("load", failure);
                }
            }
        });
    }

    public void commandImport(final String optionalCode) {
        runAsync("kazimhook-import", new Runnable() {
            @Override
            public void run() {
                try {
                    String code = optionalCode;
                    String source = "share code";
                    if (code == null || code.trim().isEmpty()) {
                        code = ClipboardUtil.getText();
                        source = "clipboard share code";
                    }
                    if (code == null || !KazimHookShareCode.looksLikeCode(code)) {
                        KazimHookProfiles.notify("clipboard does not contain a KazimHook share code");
                        return;
                    }
                    String json = KazimHookShareCode.decode(code);
                    JsonElement parsed = new JsonParser().parse(json);
                    if (parsed == null || !parsed.isJsonObject()) {
                        KazimHookProfiles.notify("share code payload is not a profile document");
                        return;
                    }
                    final JsonObject document = parsed.getAsJsonObject();
                    final String sourceLabel = source;
                    runOnClientThread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Profile profile = applyDocument(document, true);
                                KazimHookProfiles.notify("imported '" + profile.getName() + "' from " + sourceLabel);
                            }
                            catch (Throwable failure) {
                                notifyFailure("import", failure);
                            }
                        }
                    });
                }
                catch (Throwable failure) {
                    notifyFailure("import", failure);
                }
            }
        });
    }

    public void commandList() {
        try {
            List<KazimHookStore.StoredProfile> stored = this.store.list();
            if (stored.isEmpty()) {
                notify("no locally saved profiles yet (use .kazim save <name>)");
                return;
            }
            StringBuilder builder = new StringBuilder();
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
            for (int index = 0; index < stored.size(); index++) {
                KazimHookStore.StoredProfile profile = stored.get(index);
                String entry = profile.getDisplayName()
                        + " (" + format.format(new Date(profile.getUpdatedAt())) + ")"
                        + (profile.isReadable() ? "" : " [unreadable]");
                if (builder.length() + entry.length() + 2 > LIST_TEXT_LIMIT) {
                    builder.append(", ...");
                    break;
                }
                if (builder.length() > 0) {
                    builder.append(", ");
                }
                builder.append(entry);
            }
            notify(stored.size() + " local profile(s): " + builder);
        }
        catch (Throwable failure) {
            notifyFailure("list", failure);
        }
    }

    public void commandDelete(String name) {
        try {
            if (name == null || name.trim().isEmpty()) {
                notify("usage: .kazim del <name>");
                return;
            }
            if (this.store.delete(name)) {
                notify("deleted local profile '" + name.trim() + "'");
            }
            else {
                notify("no local profile named '" + name.trim() + "'");
            }
        }
        catch (Throwable failure) {
            notifyFailure("delete", failure);
        }
    }

    public void commandDirectory() {
        notify("files live in " + this.store.getRoot().getAbsolutePath());
    }

    /** Reported by {@code .kazim diag}: shows where the command chain stops. */
    public void notifyDiag(String diagnostics) {
        notify(diagnostics);
    }

    // ------------------------------------------------------------------
    // GUI entry points (run on the client thread already)
    // ------------------------------------------------------------------

    /**
     * Captures the active profile, writes it into the local store and returns
     * the encrypted share code after copying it to the clipboard.
     */
    public String exportActiveToClipboard() {
        JsonObject document = this.buildActiveDocument(null);
        String displayName = document.get("name").getAsString();
        try {
            this.store.writeProfile(displayName, document);
        }
        catch (IOException ioFailure) {
            Vape.logThrowable(ioFailure);
        }
        String code = KazimHookShareCode.encode(document.toString());
        ClipboardUtil.setText(code);
        try {
            this.store.writeShareCode(displayName, code);
        }
        catch (IOException ioFailure) {
            Vape.logThrowable(ioFailure);
        }
        return code;
    }

    /** Decodes a share code, applies the profile it carries, returns its name. */
    public String importFromCode(String code) {
        String json = KazimHookShareCode.decode(code);
        JsonElement parsed = new JsonParser().parse(json);
        if (parsed == null || !parsed.isJsonObject()) {
            throw new IllegalArgumentException("share code payload is not a profile document");
        }
        JsonObject document = parsed.getAsJsonObject();
        try {
            String name = document.get("name").getAsString();
            this.store.writeProfile(name, document);
        }
        catch (Exception ignored) {
            // storing the imported copy is best-effort
        }
        Profile profile = this.applyDocument(document, true);
        return profile.getName();
    }

    /** Reloads the local save stored under the active profile's name. */
    public String loadSavedForActive() throws IOException {
        Profile active = Vape.INSTANCE.getProfilesManager() == null
                ? null : Vape.INSTANCE.getProfilesManager().getActiveProfileOrNull();
        String name = active == null ? null : active.getName();
        if (name == null) {
            throw new IllegalStateException("there is no active profile to reload");
        }
        File stored = this.store.resolve(name);
        if (stored == null) {
            throw new IllegalStateException("no local save named '" + name + "'");
        }
        Profile applied = this.applyDocument(this.store.read(stored), true);
        return applied.getName();
    }

    /** Names of the profiles kept in the local store. */
    public java.util.List<String> listSavedNames() {
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (KazimHookStore.StoredProfile stored : (List<KazimHookStore.StoredProfile>)this.store.list()) {
            names.add(stored.getDisplayName());
        }
        return names;
    }

    // ------------------------------------------------------------------
    // synchronous helpers (client thread)
    // ------------------------------------------------------------------

    public String saveActiveLocally(String name) throws IOException {
        JsonObject document = buildActiveDocument(name);
        String displayName = document.get("name").getAsString();
        this.store.writeProfile(displayName, document);
        return displayName;
    }

    public JsonObject readStoredDocument(String name) throws IOException {
        File file = this.store.resolve(name);
        if (file == null) {
            throw new IllegalArgumentException("no local profile named '" + name + "'");
        }
        return this.store.read(file);
    }

    // ------------------------------------------------------------------
    // plumbing
    // ------------------------------------------------------------------

    private static void runOnClientThread(Runnable task) {
        RenderThreadTaskQueue.enqueue(task);
    }

    private static void runAsync(String threadName, Runnable task) {
        Thread worker = new Thread(task, threadName);
        worker.setDaemon(true);
        worker.start();
    }

    private static String readString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }

    private static void notify(String message) {
        try {
            NotificationManager notifications = Vape.INSTANCE.getNotificationManager();
            if (notifications != null) {
                notifications.showInfo(NOTIFICATION_TITLE, message, NOTIFICATION_DURATION_MS);
            }
        }
        catch (Throwable failure) {
            Vape.logThrowable(failure);
        }
    }

    private static void notifyFailure(String action, Throwable failure) {
        String message = failure == null ? "unknown error"
                : (failure.getMessage() == null ? failure.toString() : failure.getMessage());
        notify(action + " failed: " + message);
    }
}
