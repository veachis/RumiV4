package gg.vape.module.render.hud;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.EventPriority;
import gg.vape.event.impl.EventPostEntityRendererMouseUpdate;
import gg.vape.event.impl.EventPostRenderTick;
import gg.vape.event.impl.EventPostRenderWorldPass;
import gg.vape.event.impl.EventPostTick;
import gg.vape.event.impl.EventPreEntityRendererMouseUpdate;
import gg.vape.event.impl.EventPreRenderTick;
import gg.vape.event.impl.EventPreRenderWorldPass;
import gg.vape.event.impl.EventRenderPlayerPost;
import gg.vape.event.impl.EventRenderPlayerPre;
import gg.vape.event.impl.EventTickBase;
import gg.vape.module.control.SharedModuleControlClaims;
import gg.vape.rotation.RotationManager;
import gg.vape.unmap.ModeOption;
import gg.vape.unmap.ModeSelection;
import gg.vape.utils.MathUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.EntityLivingBase;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.ForgeVersion;
import gg.vape.wrapper.impl.Minecraft;

public class FreeLookHudModule
extends HudModule {
    private static float savedPitch;
    private final ModeOption holdMode = new ModeOption("Hold");
    private final ModeOption forwardMode;
    private static float renderPitch;
    private static float originalYaw;
    private final ModeOption thirdPersonMode;
    private final NumberValue sensitivity;
    private static boolean active;
    private double mouseDY;
    private EntityLivingBase renderPlayer;
    private final ModeOption toggleMode = new ModeOption("Toggle");
    private static float savedYaw;
    private double mouseLastY;
    private final BooleanValue customSensitivity;
    private final ModeOption firstPersonMode;
    private static float renderYaw;
    private boolean enabled = false;
    public final ModeValue startingPositionMode;
    private static float originalPitch;
    private static float pitchOffset;
    private static float yawOffset;
    private double mouseLastX;
    public final ModeValue activationMode = ModeValue.create((Object)this, "Activate Freelook", this.holdMode, this.holdMode, this.toggleMode);
    public final ModeValue perspectiveMode;
    private final ModeOption backwardMode;
    private int savedPerspective = -1;
    private double mouseDX;


    public static float getRenderYaw() {
        return renderPitch;
    }

    public static float getRealSavedYaw() {
        return savedYaw;
    }

    public static float getRealSavedPitch() {
        return savedPitch;
    }

    public static float getRealRenderYaw() {
        return renderYaw;
    }

    public static float getRealRenderPitch() {
        return renderPitch;
    }

    public static void syncFromFreeLook(boolean isActive, float sYaw, float sPitch, float rYaw, float rPitch) {
        active = isActive;
        savedYaw = sYaw;
        savedPitch = sPitch;
        renderYaw = rYaw;
        renderPitch = rPitch;
    }

    @EventHandler
    public void onPostRenderTick(EventPostRenderTick event) {
        if (!this.enabled && !active) {
            return;
        }
        this.restorePlayerView();
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onPreRenderWorldPass(EventPreRenderWorldPass event) {
        this.applyWorldRotation();
    }

    private double getSensitivity() {
        if (!this.customSensitivity.getEffectiveValue().booleanValue()) {
            double f = (double)Minecraft.gameSettings().y() * 0.6 + 0.2;
            return f * f * f * 8.0;
        }
        return (Double)this.sensitivity.getValue();
    }

    private void applyRenderRotation() {
        if (!this.enabled) {
            return;
        }
        if (RotationManager.INSTANCE.hasAdaptiveController() && Vape.INSTANCE.getClientSettings().thirdPersonAimView.getEffectiveValue().booleanValue()) {
            return;
        }
        this.applyCameraRotation();
    }

    @Override
    public void onBindActivated() {
        if (!this.isEnabled() || Minecraft.currentScreen().isNotNull()) {
            return;
        }
        if (ForgeVersion.MC_1_16_5.d()) {
            this.mouseLastX = Minecraft.s().R();
            this.mouseLastY = Minecraft.s().b();
        }
        if (this.activationMode.getValue() == this.toggleMode) {
            EventTickBase.POST_TICK_EXECUTOR.execute(this::toggleFreelook);
        }
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onRenderPlayerPost(EventRenderPlayerPost event) {
        this.applyRenderRotation();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreMouseUpdate(EventPreEntityRendererMouseUpdate event) {
        // EventPreRenderTick is only injected from 1.21.4 onwards. Older versions
        // (1.8.9 included) never receive it, so this renderer event is the only
        // per-frame drive point there. On 1.21.4+ the tick handler drives the
        // state machine instead, which keeps the mouse delta from being applied
        // twice per frame.
        reportRenderEventOnce();
        if (!ForgeVersion.MC_1_21_4.d()) {
            this.updateFreelookState();
        }
        if (!active) {
            return;
        }
        if (!this.enabled) {
            return;
        }
        if (Minecraft.currentScreen().isNotNull()) {
            return;
        }
        this.applyCameraRotation();
    }

    /** Proves the per-frame renderer event reaches this module at all. */
    private static boolean renderEventReported;

    private static void reportRenderEventOnce() {
        if (renderEventReported) {
            return;
        }
        renderEventReported = true;
        try {
            Vape.debugLog("[KazimHook] freelook: render event alive (modern="
                    + ForgeVersion.MC_1_21_4.d() + ")");
        }
        catch (Throwable ignored) {
            // diagnostics must never break the render loop
        }
    }

    /** Reports the hold bind once, so a live test can be read from the log. */
    private boolean bindReported;

    private void reportBindState() {
        if (this.bindReported || !this.enabled) {
            return;
        }
        this.bindReported = true;
        try {
            Vape.debugLog("[KazimHook] freelook: bind engaged, boundInputs="
                    + this.getBind().getBoundInputs());
        }
        catch (Throwable ignored) {
            // diagnostics must never break the render loop
        }
    }

    /**
     * Freelook drives the camera through the player's render rotation, so the
     * game's own perspective setting is only a convenience. Servers and clients
     * (Lunar on Hypixel) block that setting, and fighting the block makes the
     * camera stutter, so the third-person switch is only applied when the
     * setting is still ours to change.
     */
    private boolean canChangePerspective() {
        if (this.savedPerspective == -1) {
            return false;
        }
        int current = Minecraft.gameSettings().x();
        return current == 0 || current == this.savedPerspective;
    }

    /**
     * One-shot diagnostic so a live test can be read from the log: it proves the
     * per-frame drive reached the module and shows which version hook fed it.
     */
    private static boolean driveReported;

    private static void reportDriveOnce() {
        if (driveReported) {
            return;
        }
        driveReported = true;
        try {
            Vape.debugLog("[KazimHook] freelook drive active; modernTick="
                    + ForgeVersion.MC_1_21_4.d());
        }
        catch (Throwable ignored) {
            // diagnostics must never break the render loop
        }
    }

    /** Advances the freelook camera for the current frame. */
    private void updateFreelookState() {
        if (!this.enabled) {
            return;
        }
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNull() || Minecraft.theWorld().isNull()) {
            return;
        }
        this.renderPlayer = player;
        if (!active) {
            reportDriveOnce();
            originalYaw = this.renderPlayer.J();
            originalPitch = this.renderPlayer.V();
            this.savedPerspective = Minecraft.gameSettings().x();
            yawOffset = ((ModeSelection)this.startingPositionMode.getValue()).equals(this.forwardMode) ? 0.0f : 180.0f;
            pitchOffset = 0.0f;
            this.mouseDX = 0.0;
            this.mouseDY = 0.0;
            savedYaw = originalYaw;
            savedPitch = originalPitch;
            renderYaw = savedYaw + yawOffset;
            renderPitch = savedPitch;
            active = true;
            return;
        }
        int perspective = ((ModeSelection)this.perspectiveMode.getValue()).equals(this.firstPersonMode) ? 0 : 1;
        if (Minecraft.gameSettings().x() != perspective && this.canChangePerspective()) {
            Minecraft.gameSettings().I(perspective);
        }
        if (Minecraft.currentScreen().isNotNull()) {
            this.mouseDX = 0.0;
            this.mouseDY = 0.0;
            return;
        }
        this.updateMouseDelta();
        double mult = this.getSensitivity() * 0.15;
        float deltaYaw = (float)(this.mouseDX * mult);
        float deltaPitch = (float)(this.mouseDY * mult);
        renderYaw += deltaYaw;
        renderPitch -= deltaPitch;
        renderPitch = MathUtil.clamp(renderPitch, -90.0f, 90.0f);
    }

    @EventHandler
    public void onPostTick(EventPostTick event) {
        if (this.activationMode.getValue() != this.holdMode) {
            return;
        }
        if (Minecraft.currentScreen().isNotNull()) {
            return;
        }
        if (Minecraft.thePlayer().isNull()) {
            return;
        }
        this.enabled = this.getBind().areBoundInputsDown();
        if (!this.enabled) {
            active = false;
            if (this.savedPerspective == -1) {
                return;
            }
            Minecraft.gameSettings().I(this.savedPerspective);
            this.savedPerspective = -1;
            this.restorePlayerView();
        }
    }

    @EventHandler
    public void onPostMouseUpdate(EventPostEntityRendererMouseUpdate event) {
        if (!this.enabled) {
            return;
        }
        this.restorePlayerView();
    }

    public static boolean isActive() {
        return active;
    }

    private void toggleFreelook() {
        this.enabled = !this.enabled;
        if (!this.enabled) {
            active = false;
            if (this.savedPerspective == -1) {
                return;
            }
            Minecraft.gameSettings().I(this.savedPerspective);
            this.savedPerspective = -1;
            this.restorePlayerView();
        }
    }

    private void restorePlayerView() {
        EntityPlayerSP entityPlayerSP = Minecraft.thePlayer();
        if (entityPlayerSP.isNull() || Minecraft.theWorld().isNull()) {
            return;
        }
        entityPlayerSP.H(savedYaw);
        entityPlayerSP.D(savedYaw);
        entityPlayerSP.z(savedYaw);
        entityPlayerSP.o(savedYaw);
        entityPlayerSP.C(savedPitch);
        entityPlayerSP.l(savedPitch);
    }

    public void capturePlayerRotation(float yaw, float pitch) {
        savedYaw = yaw;
        savedPitch = pitch;
    }

    public static float getRenderPitch() {
        return renderYaw;
    }

    private void applyWorldRotation() {
        if (!this.enabled) {
            return;
        }
        if (RotationManager.INSTANCE.hasAdaptiveController() && Vape.INSTANCE.getClientSettings().thirdPersonAimView.getEffectiveValue().booleanValue()) {
            return;
        }
        this.restorePlayerView();
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onRenderPlayerPre(EventRenderPlayerPre event) {
        this.applyWorldRotation();
    }

    private void applyCameraRotation() {
        if (SharedModuleControlClaims.renderPass.isRenderBlocked()) {
            return;
        }
        if (this.renderPlayer == null || this.renderPlayer.isNull()) {
            return;
        }
        this.renderPlayer.H(renderYaw);
        this.renderPlayer.D(renderYaw);
        this.renderPlayer.C(renderPitch);
        this.renderPlayer.l(renderPitch);
    }

    public static float getSavedPitch() {
        return savedYaw;
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onPostRenderWorldPass(EventPostRenderWorldPass event) {
        this.applyRenderRotation();
    }

    public FreeLookHudModule() {
        super("Freelook", HudModuleGroup.GAME, "freelook2");
        this.customSensitivity = BooleanValue.create(this, "Use Custom Sensitivity", false, "Enable to set a separate sensitivity from Minecraft using a slider");
        this.sensitivity = NumberValue.create(this, "Sensitivity", "#.#", "", 0.001, 0.5, 1.0);
        this.thirdPersonMode = new ModeOption("3rd Person");
        this.firstPersonMode = new ModeOption("1st Person");
        this.perspectiveMode = ModeValue.create((Object)this, "Perspective", this.thirdPersonMode, this.thirdPersonMode, this.firstPersonMode);
        this.forwardMode = new ModeOption("Forward");
        this.backwardMode = new ModeOption("Backward");
        this.startingPositionMode = ModeValue.create((Object)this, "Starting Position", this.forwardMode, this.forwardMode, this.backwardMode);
        this.setSuffix("Freely rotates your perspective");
        this.setShowKeybindSetting(true);
        this.addValue(this.activationMode, this.startingPositionMode, this.customSensitivity, this.sensitivity);
        this.customSensitivity.addDependentValues(this.sensitivity);
    }

    public static float getSavedYaw() {
        return savedPitch;
    }

    private void updateMouseDelta() {
        if (ForgeVersion.MC_1_16_5.d()) {
            double curX = Minecraft.s().R();
            double curY = Minecraft.s().b();
            this.mouseDX = curX - this.mouseLastX;
            this.mouseDY = curY - this.mouseLastY;
            this.mouseLastX = curX;
            this.mouseLastY = curY;
            return;
        }
        this.mouseDX = Minecraft.s().d();
        this.mouseDY = Minecraft.s().z();
    }

    @EventHandler
    public void onPreRenderTick(EventPreRenderTick event) {
        this.renderPlayer = event.getThePlayer();
        if (ForgeVersion.MC_1_21_4.d()) {
            this.updateFreelookState();
        } else if (this.enabled && active) {
            this.restorePlayerView();
        }
    }
}
