package gg.vape.ui.click.frame.impl.profile;

import gg.vape.Vape;
import gg.vape.kazimhook.KazimHookProfiles;
import gg.vape.kazimhook.KazimHookShareCode;
import gg.vape.notification.NotificationManager;
import gg.vape.ui.click.GuiMouseEvent;
import gg.vape.ui.click.component.GuiComponent;
import gg.vape.ui.click.component.input.SmallTextInputComponent;
import gg.vape.utils.ClipboardUtil;
import java.util.List;

/**
 * Export / import controls for the local KazimHook store, shown inside the
 * client's profile screen.
 *
 * <p>Export captures the active configuration into
 * {@code %APPDATA%\KazimHook\profiles} and copies a {@code KAZIMHOOK_XX_}
 * encrypted code to the clipboard (and into the field below, so it can be
 * copied by hand). Import reads a pasted code — or the clipboard — and applies
 * the configuration it carries.</p>
 */
public class KazimHookProfilePanelComponent
extends GuiComponent {
    private final ProfileCreateActionButtonComponent exportButton;
    private final ProfileCreateActionButtonComponent importButton;
    private final ProfileCreateActionButtonComponent loadButton;
    private final ProfileCreateActionButtonComponent deleteButton;
    private final SmallTextInputComponent codeInput;

    public KazimHookProfilePanelComponent() {
        this.exportButton = new ProfileCreateActionButtonComponent(
                "Export", true, false, 0.65, null, "newcopy", 0.65, null, J.l);
        this.importButton = new ProfileCreateActionButtonComponent(
                "Import", true, false, 0.65, null, "newadd", 0.65, null, J.l);
        this.loadButton = new ProfileCreateActionButtonComponent(
                "Load", true, false, 0.65, null, "newedit", 0.65, null, J.l);
        this.deleteButton = new ProfileCreateActionButtonComponent(
                "Delete", true, false, 0.65, null, "newtrash", 0.65, null, J.l);
        this.codeInput = new SmallTextInputComponent("Paste KAZIMHOOK_XX_ code");
        this.exportButton.addClickListener(this::exportActive);
        this.importButton.addClickListener(this::importFromFieldOrClipboard);
        this.loadButton.addClickListener(this::loadLocal);
        this.deleteButton.addClickListener(this::deleteActive);
        this.exportButton.w("Save to %APPDATA%\\KazimHook and copy an encrypted share code");
        this.importButton.w("Import the pasted (or clipboard) share code and apply it");
        this.loadButton.w("Reload the config saved under the active profile's name");
        this.deleteButton.w("Delete the currently selected profile");
        this.addChildren(this.exportButton, this.importButton, this.loadButton, this.deleteButton,
                this.codeInput);
    }

    /**
     * Builds the panel, falling back to a harmless placeholder if anything goes
     * wrong. The profile screen must keep working even if this feature cannot
     * initialise on a given client build.
     */
    public static GuiComponent createSafely() {
        try {
            return new KazimHookProfilePanelComponent();
        }
        catch (Throwable failure) {
            try {
                Vape.debugLog("[KazimHook] export/import panel unavailable: " + failure);
            }
            catch (Throwable ignored) {
                // nothing else to do
            }
            return new GuiComponent() {
            };
        }
    }

    /** First time the panel is laid out we confirm it reached the screen. */
    private static boolean panelReported;

    private static void reportPanelOnce() {
        if (panelReported) {
            return;
        }
        panelReported = true;
        try {
            Vape.debugLog("[KazimHook] export/import panel shown; store = "
                    + KazimHookProfiles.INSTANCE.getStore().getRoot().getAbsolutePath());
        }
        catch (Throwable ignored) {
            // diagnostics must never break the profile screen
        }
    }

    private void exportActive() {
        try {
            String code = KazimHookProfiles.INSTANCE.exportActiveToClipboard();
            this.codeInput.setText(code);
            notify("exported — encrypted code copied (" + code.length() + " characters)");
        }
        catch (Throwable failure) {
            notify("export failed: " + describe(failure));
        }
    }

    private void importFromFieldOrClipboard() {
        try {
            String code = this.codeInput.getText();
            if (!KazimHookShareCode.looksLikeCode(code)) {
                code = ClipboardUtil.getText();
            }
            if (!KazimHookShareCode.looksLikeCode(code)) {
                notify("paste a KAZIMHOOK_XX_ code into the field first");
                return;
            }
            String name = KazimHookProfiles.INSTANCE.importFromCode(code);
            ProfilesSettingsFrame.refreshProfileList();
            notify("imported '" + name + "' and applied it");
        }
        catch (Throwable failure) {
            notify("import failed: " + describe(failure));
        }
    }

    private void loadLocal() {
        try {
            String name = KazimHookProfiles.INSTANCE.loadSavedForActive();
            ProfilesSettingsFrame.refreshProfileList();
            notify("loaded local config '" + name + "'");
        }
        catch (Throwable failure) {
            notify("load failed: " + describe(failure));
        }
    }

    private void deleteActive() {
        try {
            gg.vape.config.Profile active = Vape.INSTANCE.getProfilesManager().getActiveProfile();
            if (active == null) {
                notify("no active profile selected");
                return;
            }
            String deletedName = active.getName();
            Vape.INSTANCE.getProfilesManager().removeProfile(active);
            ProfilesSettingsFrame.refreshProfileList();
            notify("deleted profile '" + deletedName + "'");
        }
        catch (Throwable failure) {
            notify("delete failed: " + describe(failure));
        }
    }

    private static void notify(String message) {
        try {
            NotificationManager notifications = Vape.INSTANCE.getNotificationManager();
            if (notifications != null) {
                notifications.showInfo("KazimHook", message, 7000L);
            }
        }
        catch (Throwable ignored) {
            // notifications are cosmetic
        }
    }

    private static String describe(Throwable failure) {
        if (failure == null) {
            return "unknown error";
        }
        return failure.getMessage() == null ? failure.toString() : failure.getMessage();
    }

    @Override
    public void H() {
        reportPanelOnce();
        double x = this.G$src$D$1b2f02a();
        double y = this.n();
        double gap = 3.0;
        double rowGap = 2.0;
        double inset = 5.0;
        double total = Math.max(96.0, this.A() - inset * 2.0);
        double buttonWidth = (total - gap) / 2.0;
        double buttonHeight = 14.0;

        this.exportButton.K(x + inset);
        this.exportButton.S(y);
        this.importButton.K(x + inset + buttonWidth + gap);
        this.importButton.S(y);

        double row2Y = y + buttonHeight + rowGap;
        this.loadButton.K(x + inset);
        this.loadButton.S(row2Y);
        this.deleteButton.K(x + inset + buttonWidth + gap);
        this.deleteButton.S(row2Y);

        for (ProfileCreateActionButtonComponent button : new ProfileCreateActionButtonComponent[]{
                this.exportButton, this.importButton, this.loadButton, this.deleteButton}) {
            button.o(buttonWidth);
            button.Y(buttonHeight);
            button.setTextScale(0.65);
            button.setIconScale(0.65);
        }

        double row3Y = row2Y + buttonHeight + rowGap;
        this.codeInput.K(x + inset);
        this.codeInput.S(row3Y);
        this.codeInput.o(total);
        this.codeInput.Y(18.0);
    }

    @Override
    public double C() {
        return 52.0;
    }

    @Override
    public double x() {
        return 110.0;
    }

    @Override
    public void g(GuiMouseEvent event) {
    }
}
