package gg.vape.module.render;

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
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.control.SharedModuleControlClaims;
import gg.vape.module.render.hud.FreeLookHudModule;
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

/**
 * Freelook: while the bind is held the camera turns freely around the player
 * while the body keeps facing where it did, so nothing about the aim changes
 * server-side.
 *
 * <p>The camera is driven through the player's own render rotation, which is
 * what the renderer reads back for the world pass. That is why the state machine
 * runs on the renderer's per-frame events and not on the game tick: the tick is
 * too coarse for mouse movement, and on 1.8.9 the tick-based render event is not
 * even installed.</p>
 */
public class FreeLook
extends Mod {
    private static final long MODULE_ID = 0x5F4EE1004C000001L;

    private static final ModeOption HOLD = new ModeOption("Hold");
    private static final ModeOption TOGGLE = new ModeOption("Toggle");
    private static final ModeOption THIRD_PERSON = new ModeOption("3rd Person");
    private static final ModeOption FIRST_PERSON = new ModeOption("1st Person");
    private static final ModeOption FORWARD = new ModeOption("Forward");
    private static final ModeOption BACKWARD = new ModeOption("Backward");

    public final ModeValue activationMode;
    public final ModeValue perspectiveMode;
    public final ModeValue startingPositionMode;
    public final BooleanValue customSensitivity;
    public final NumberValue sensitivity;

    private static boolean active;
    private static float renderYaw;
    private static float renderPitch;
    private static float savedYaw;
    private static float savedPitch;
    private static float yawOffset;
    private static float pitchOffset;

    private boolean running;
    private int savedPerspective = -1;
    private double mouseLastX;
    private double mouseLastY;
    private double mouseDX;
    private double mouseDY;
    private EntityLivingBase renderPlayer;

    public FreeLook() {
        super("Freelook", (int)MODULE_ID, Category.RENDER,
                "Hold the bind to look around freely.\nYour body keeps facing the server-side direction.");
        this.activationMode = ModeValue.create(this, "Activate", HOLD, HOLD, TOGGLE);
        this.perspectiveMode = ModeValue.create(this, "Perspective", THIRD_PERSON,
                THIRD_PERSON, FIRST_PERSON);
        this.startingPositionMode = ModeValue.create(this, "Starting Position",
                FORWARD, FORWARD, BACKWARD);
        this.customSensitivity = BooleanValue.create(this, "Custom Sensitivity", false,
                "Use a sensitivity other than the game's own");
        this.sensitivity = NumberValue.create(this, "Sensitivity", "#.####", "",
                0.001, 0.12, 1.0, 0.001);
        this.customSensitivity.addDependentValues(this.sensitivity);
        this.addValue(this.activationMode, this.perspectiveMode, this.startingPositionMode,
                this.customSensitivity, this.sensitivity);
    }

    // ------------------------------------------------------------------
    // bind handling
    // ------------------------------------------------------------------

    @Override
    public void onBindActivated() {
        if (Minecraft.currentScreen().isNotNull()) {
            return;
        }
        if (!this.isEnabled()) {
            this.setEnabled(true);
        }
        if (ForgeVersion.MC_1_16_5.d()) {
            this.mouseLastX = Minecraft.s().R();
            this.mouseLastY = Minecraft.s().b();
        }
        if (this.activationMode.getValue() == TOGGLE) {
            this.running = !this.running;
            if (!this.running) {
                this.stop();
            } else {
                this.initializeIfReady();
            }
        } else {
            this.running = true;
            this.initializeIfReady();
        }
    }

    @Override
    public void onDisable() {
        this.running = false;
        this.stop();
    }

    private void initializeIfReady() {
        if (active) {
            return;
        }
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNull() || Minecraft.theWorld().isNull()) {
            return;
        }
        this.renderPlayer = player;
        savedYaw = player.J();
        savedPitch = player.V();
        renderYaw = savedYaw + (this.startingPositionMode.getValue() == FORWARD ? 0.0f : 180.0f);
        renderPitch = savedPitch;
        this.mouseDX = 0.0;
        this.mouseDY = 0.0;
        this.savedPerspective = Minecraft.gameSettings().x();
        active = true;
        FreeLookHudModule.syncFromFreeLook(true, savedYaw, savedPitch, renderYaw, renderPitch);
    }

    private void updateHoldState() {
        if (this.activationMode.getValue() != HOLD) {
            return;
        }
        if (Minecraft.currentScreen().isNotNull() || Minecraft.thePlayer().isNull()) {
            if (this.running) {
                this.running = false;
                this.stop();
            }
            return;
        }
        boolean held = this.getBind().areBoundInputsDown();
        if (held && !this.running) {
            this.running = true;
            if (ForgeVersion.MC_1_16_5.d()) {
                this.mouseLastX = Minecraft.s().R();
                this.mouseLastY = Minecraft.s().b();
            }
            this.initializeIfReady();
        } else if (!held && this.running) {
            this.running = false;
            this.stop();
        }
    }

    @EventHandler
    public void onPostTick(EventPostTick event) {
        this.updateHoldState();
    }

    // ------------------------------------------------------------------
    // camera drive
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreMouseUpdate(EventPreEntityRendererMouseUpdate event) {
        if (!ForgeVersion.MC_1_21_4.d()) {
            this.advance();
        }
        if (!this.running || !active) {
            return;
        }
        this.applyCamera();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreRenderTick(EventPreRenderTick event) {
        this.renderPlayer = event.getThePlayer();
        this.updateHoldState();
        if (ForgeVersion.MC_1_21_4.d()) {
            this.advance();
        } else if (this.running) {
            if (!active) {
                this.initializeIfReady();
            } else {
                savedYaw = FreeLookHudModule.getRealSavedYaw();
                savedPitch = FreeLookHudModule.getRealSavedPitch();
                this.restoreBody();
            }
        }
    }

    @EventHandler
    public void onPostRenderTick(EventPostRenderTick event) {
        if (this.running && active) {
            this.restoreBody();
        }
    }

    @EventHandler
    public void onPostMouseUpdate(EventPostEntityRendererMouseUpdate event) {
        if (this.running && active) {
            this.restoreBody();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreRenderWorldPass(EventPreRenderWorldPass event) {
        if (!this.running || !active) {
            return;
        }
        if (RotationManager.INSTANCE.hasAdaptiveController()
                && Vape.INSTANCE.getClientSettings().thirdPersonAimView.getEffectiveValue().booleanValue()) {
            return;
        }
        this.restoreBody();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPostRenderWorldPass(EventPostRenderWorldPass event) {
        if (!this.running || !active) {
            return;
        }
        if (RotationManager.INSTANCE.hasAdaptiveController()
                && Vape.INSTANCE.getClientSettings().thirdPersonAimView.getEffectiveValue().booleanValue()) {
            return;
        }
        this.applyCamera();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onRenderPlayerPre(EventRenderPlayerPre event) {
        if (!this.running || !active) {
            return;
        }
        if (RotationManager.INSTANCE.hasAdaptiveController()
                && Vape.INSTANCE.getClientSettings().thirdPersonAimView.getEffectiveValue().booleanValue()) {
            return;
        }
        this.restoreBody();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onRenderPlayerPost(EventRenderPlayerPost event) {
        if (!this.running || !active) {
            return;
        }
        if (RotationManager.INSTANCE.hasAdaptiveController()
                && Vape.INSTANCE.getClientSettings().thirdPersonAimView.getEffectiveValue().booleanValue()) {
            return;
        }
        this.applyCamera();
    }

    /** One frame of the freelook state machine. */
    private void advance() {
        if (!this.running) {
            return;
        }
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNull() || Minecraft.theWorld().isNull()) {
            return;
        }
        this.renderPlayer = player;
        if (!active) {
            this.initializeIfReady();
            return;
        }
        savedYaw = FreeLookHudModule.getRealSavedYaw();
        savedPitch = FreeLookHudModule.getRealSavedPitch();
        int wanted = this.perspectiveMode.getValue() == FIRST_PERSON ? 0 : 1;
        int current = Minecraft.gameSettings().x();
        if (current != wanted && (current == 0 || current == this.savedPerspective)) {
            Minecraft.gameSettings().I(wanted);
        }
        if (Minecraft.currentScreen().isNotNull()) {
            this.mouseDX = 0.0;
            this.mouseDY = 0.0;
            return;
        }
        this.readMouseDelta();
        double mult = this.sensitivityValue() * 0.15;
        float deltaYaw = (float)(this.mouseDX * mult);
        float deltaPitch = (float)(this.mouseDY * mult);
        renderYaw += deltaYaw;
        renderPitch -= deltaPitch;
        renderPitch = MathUtil.clamp(renderPitch, -90.0f, 90.0f);
        FreeLookHudModule.syncFromFreeLook(true, savedYaw, savedPitch, renderYaw, renderPitch);
    }

    private double sensitivityValue() {
        if (this.customSensitivity.getEffectiveValue().booleanValue()) {
            return (Double)this.sensitivity.getValue();
        }
        double f = (double)Minecraft.gameSettings().y() * 0.6 + 0.2;
        return f * f * f * 8.0;
    }

    private void readMouseDelta() {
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

    /** Writes the view rotation onto the entity the renderer reads. */
    private void applyCamera() {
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

    /** Puts the real body rotation back so the model never looks wrong. */
    private void restoreBody() {
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNull() || Minecraft.theWorld().isNull()) {
            return;
        }
        savedYaw = FreeLookHudModule.getRealSavedYaw();
        savedPitch = FreeLookHudModule.getRealSavedPitch();
        player.H(savedYaw);
        player.D(savedYaw);
        player.z(savedYaw);
        player.o(savedYaw);
        player.C(savedPitch);
        player.l(savedPitch);
    }

    private void stop() {
        if (active) {
            active = false;
            this.restoreBody();
            FreeLookHudModule.syncFromFreeLook(false, savedYaw, savedPitch, renderYaw, renderPitch);
        }
        if (this.savedPerspective != -1) {
            Minecraft.gameSettings().I(this.savedPerspective);
            this.savedPerspective = -1;
        }
        this.renderPlayer = null;
    }

    public static boolean isFreelooking() {
        return active;
    }

    public static float getFreelookYaw() {
        return renderYaw;
    }

    public static float getFreelookPitch() {
        return renderPitch;
    }
}
