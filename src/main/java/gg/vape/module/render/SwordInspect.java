package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventKeyPress;
import gg.vape.event.impl.EventPreTick;
import gg.vape.event.impl.EventRenderItemInFirstPerson;
import gg.vape.input.KeyboardInput;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.knife.BedrockKnifeModel;
import gg.vape.module.render.knife.KnifeManager;
import gg.vape.unmap.ModeOption;
import gg.vape.utils.ItemStackScoreUtil;
import gg.vape.utils.MathUtil;
import gg.vape.utils.render.OpenGlBackendHolder;
import gg.vape.value.BooleanValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.mapping.mappings.MRenderManager;
import gg.vape.wrapper.impl.*;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Method;
import java.util.Random;

public class SwordInspect extends Mod {
    // Knife models & skins
    private final ModeOption knifeKarambit = new ModeOption("Karambit");
    private final ModeOption knifeKarambitObsidian = new ModeOption("Karambit Obsidian");
    private final ModeOption knifeButterfly = new ModeOption("Butterfly");
    private final ModeOption knifeButterflyEmerald = new ModeOption("Butterfly Emerald");
    private final ModeOption knifeButterflySnowfall = new ModeOption("Butterfly Snowfall");
    private final ModeOption knifeM9 = new ModeOption("M9 Bayonet");
    private final ModeOption knifeM9Sapphire = new ModeOption("M9 Sapphire");
    private final ModeOption knifeM9Autotronic = new ModeOption("M9 Autotronic");
    private final ModeOption knifeM9Emerald = new ModeOption("M9 Emerald");
    private final ModeOption knifeBayonet = new ModeOption("Bayonet");
    private final ModeOption knifeBayonetAutotronic = new ModeOption("Bayonet Autotronic");
    private final ModeOption knifeStiletto = new ModeOption("Stiletto");
    private final ModeOption knifeStilettoTT = new ModeOption("Stiletto Tiger Tooth");
    private final ModeOption knifeStilettoSapphire = new ModeOption("Stiletto Sapphire");
    private final ModeOption knifeTalon = new ModeOption("Talon");
    private final ModeOption knifeSkeleton = new ModeOption("Skeleton");
    private final ModeOption knifeDefault = new ModeOption("Default Sword");

    // Inspect tricks
    private final ModeOption modeRandom = new ModeOption("Random");
    private final ModeOption modeSpin = new ModeOption("Spin");
    private final ModeOption modeFlip = new ModeOption("Flip");
    private final ModeOption modeBarrelRoll = new ModeOption("Barrel Roll");
    private final ModeOption modeTwirl = new ModeOption("Twirl");
    private final ModeOption modeToss = new ModeOption("Toss");
    private final ModeOption modeButterfly = new ModeOption("Butterfly");

    // Keys
    private final ModeOption keyF = new ModeOption("F");
    private final ModeOption keyR = new ModeOption("R");
    private final ModeOption keyG = new ModeOption("G");
    private final ModeOption keyC = new ModeOption("C");
    private final ModeOption keyV = new ModeOption("V");
    private final ModeOption keyX = new ModeOption("X");
    private final ModeOption keyZ = new ModeOption("Z");

    public final ModeValue knifeModel;
    public final BooleanValue alwaysCustomModel;
    public final ModeValue trickMode;
    public final ModeValue triggerKey;
    public final BooleanValue swordsOnly;
    public final BooleanValue playSounds;
    public final NumberValue speed;
    public final BooleanValue holdToLoop;

    private static final String[] ALL_TRICKS = new String[]{
            "Spin", "Flip", "Barrel Roll", "Twirl", "Toss", "Butterfly"
    };

    private final Random random = new Random();
    private long inspectStartTime = -1L;
    private long inspectDuration = 900L;
    private String activeTrick = "Spin";
    private boolean soundPlayedStart = false;
    private boolean soundPlayedEnd = false;
    private boolean wasKeyDown = false;

    public SwordInspect() {
        super("SwordInspect", -16711936, Category.RENDER, "Inspect your weapon with smooth CS-style spin, flip, toss, and butterfly tricks with custom 3D knife models.");
        this.knifeModel = ModeValue.create(this, "Knife Skin", this.knifeKarambit,
                this.knifeKarambit, this.knifeKarambitObsidian,
                this.knifeButterfly, this.knifeButterflyEmerald, this.knifeButterflySnowfall,
                this.knifeM9, this.knifeM9Sapphire, this.knifeM9Autotronic, this.knifeM9Emerald,
                this.knifeBayonet, this.knifeBayonetAutotronic,
                this.knifeStiletto, this.knifeStilettoTT, this.knifeStilettoSapphire,
                this.knifeTalon, this.knifeSkeleton, this.knifeDefault
        );
        this.alwaysCustomModel = BooleanValue.create(this, "Always Custom Knife", true, "Always display the custom 3D knife model in hand (idle, attack, block).");
        this.trickMode = ModeValue.create(this, "Trick", this.modeRandom, this.modeRandom, this.modeSpin, this.modeFlip, this.modeBarrelRoll, this.modeTwirl, this.modeToss, this.modeButterfly);
        this.triggerKey = ModeValue.create(this, "Trigger Key", this.keyF, this.keyF, this.keyR, this.keyG, this.keyC, this.keyV, this.keyX, this.keyZ);
        this.swordsOnly = BooleanValue.create(this, "Swords Only", true, "Only inspect/replace when holding a sword.");
        this.playSounds = BooleanValue.create(this, "Sounds", true, "Play subtle click and swish sounds during inspect.");
        this.speed = NumberValue.create(this, "Speed", "#.#", "x", 0.5, 1.0, 2.5, 0.1);
        this.holdToLoop = BooleanValue.create(this, "Hold To Loop", true, "Keep inspecting while the key is held down.");

        this.addValue(this.knifeModel, this.alwaysCustomModel, this.trickMode, this.triggerKey, this.swordsOnly, this.playSounds, this.speed, this.holdToLoop);

        // Auto-enable so player can inspect and see knife immediately upon injection
        this.setEnabled(true);
    }

    @Override
    public void onFinishModuleInitialization() {
        if (!this.isEnabled()) {
            this.setEnabled(true);
        }
    }

    private int getTargetLwjglKeyCode() {
        String key = this.triggerKey.getValue().getName();
        switch (key) {
            case "R": return 19;
            case "G": return 34;
            case "C": return 46;
            case "V": return 47;
            case "X": return 45;
            case "Z": return 44;
            case "F":
            default: return 33;
        }
    }

    private int getTargetVkKeyCode() {
        String key = this.triggerKey.getValue().getName();
        switch (key) {
            case "R": return 82;
            case "G": return 71;
            case "C": return 67;
            case "V": return 86;
            case "X": return 88;
            case "Z": return 90;
            case "F":
            default: return 70;
        }
    }

    private boolean isTriggerKeyDown() {
        if (Minecraft.currentScreen().isNotNull()) {
            return false;
        }
        int lwjgl = this.getTargetLwjglKeyCode();
        int vk = this.getTargetVkKeyCode();
        try {
            if (Keyboard.isCreated() && Keyboard.isKeyDown(lwjgl)) {
                return true;
            }
        } catch (Throwable ignored) {}
        try {
            if (KeyboardInput.isKeyDown(vk) || KeyboardInput.isKeyDown(lwjgl)) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public boolean isInspecting() {
        if (!this.isEnabled() || this.inspectStartTime < 0L) {
            return false;
        }
        long elapsed = System.currentTimeMillis() - this.inspectStartTime;
        return elapsed >= 0L && elapsed < this.inspectDuration;
    }

    public void startInspect() {
        if (!this.canInspect()) {
            return;
        }

        String selected = this.trickMode.getValue().getName();
        if ("Random".equalsIgnoreCase(selected)) {
            this.activeTrick = ALL_TRICKS[this.random.nextInt(ALL_TRICKS.length)];
        } else {
            this.activeTrick = selected;
        }

        long baseMs;
        switch (this.activeTrick) {
            case "Flip": baseMs = 1000L; break;
            case "Toss": baseMs = 1150L; break;
            case "Butterfly": baseMs = 1250L; break;
            case "Barrel Roll": baseMs = 950L; break;
            case "Twirl": baseMs = 1000L; break;
            case "Spin":
            default: baseMs = 900L; break;
        }

        float speedMultiplier = ((Double)this.speed.getValue()).floatValue();
        if (speedMultiplier <= 0.1f) speedMultiplier = 1.0f;
        this.inspectDuration = (long)(baseMs / speedMultiplier);

        this.inspectStartTime = System.currentTimeMillis();
        this.soundPlayedStart = false;
        this.soundPlayedEnd = false;

        Vape.debugLog("[SwordInspect] Inspect started: trick=" + this.activeTrick + " knife=" + this.knifeModel.getValue().getName());

        if (this.playSounds.getEffectiveValue()) {
            this.playClickSound(0.35f, 1.6f);
            this.soundPlayedStart = true;
        }
    }

    private boolean canInspect() {
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player == null || player.isNull() || Minecraft.currentScreen().isNotNull()) {
            return false;
        }
        ItemStack held = player.getHeldItemHand();
        if (held == null || held.isNull() || held.getItem() == null || held.getItem().isNull()) {
            return false;
        }
        if (this.swordsOnly.getEffectiveValue()) {
            return this.isSword(held);
        }
        return true;
    }

    private boolean isSword(ItemStack held) {
        if (held == null || held.isNull() || held.getItem() == null || held.getItem().isNull()) {
            return false;
        }
        try {
            if (ItemStackScoreUtil.h(held.getItem())) {
                return true;
            }
        } catch (Throwable ignored) {}
        try {
            String name = held.getItem().toString().toLowerCase();
            if (name.contains("sword")) {
                return true;
            }
        } catch (Throwable ignored) {}
        try {
            String unloc = held.getItem().A();
            if (unloc != null && unloc.toLowerCase().contains("sword")) {
                return true;
            }
        } catch (Throwable ignored) {}
        try {
            String displayName = held.getItem().getItemStackDisplayName(held);
            if (displayName != null && displayName.toLowerCase().contains("sword")) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    @EventHandler
    public void onKeyPress(EventKeyPress event) {
        if (!this.isEnabled() || Minecraft.currentScreen().isNotNull()) {
            return;
        }
        int targetLwjgl = this.getTargetLwjglKeyCode();
        int targetVk = this.getTargetVkKeyCode();
        if (event.getKey() == targetLwjgl || event.getKey() == targetVk) {
            if (event.isDown()) {
                if (this.canInspect()) {
                    this.startInspect();
                }
            }
        }
    }

    @EventHandler
    public void onTick(EventPreTick event) {
        if (!this.isEnabled()) {
            this.inspectStartTime = -1L;
            return;
        }

        // Direct hardware polling
        boolean isDown = this.isTriggerKeyDown();
        if (isDown && !this.wasKeyDown) {
            if (this.canInspect()) {
                this.startInspect();
            }
        }
        this.wasKeyDown = isDown;

        if (this.isInspecting()) {
            EntityPlayerSP player = Minecraft.thePlayer();
            if (player.isNotNull() && player.L(0.0f) > 0.05f) {
                this.inspectStartTime = -1L;
                return;
            }

            long elapsed = System.currentTimeMillis() - this.inspectStartTime;
            float p = (float)elapsed / (float)this.inspectDuration;

            if (this.playSounds.getEffectiveValue() && !this.soundPlayedEnd && p >= 0.88f) {
                this.playClickSound(0.28f, 1.25f);
                this.soundPlayedEnd = true;
            }

            if (p >= 1.0f) {
                if (this.holdToLoop.getEffectiveValue() && isDown && this.canInspect()) {
                    this.startInspect();
                } else {
                    this.inspectStartTime = -1L;
                }
            }
        }
    }

    @EventHandler
    public void onRenderItemInFirstPerson(EventRenderItemInFirstPerson event) {
        if (!this.isEnabled()) {
            return;
        }

        // Instant frame-level key polling
        boolean isDown = this.isTriggerKeyDown();
        if (isDown && !this.wasKeyDown) {
            this.wasKeyDown = true;
            if (this.canInspect()) {
                this.startInspect();
            }
        }

        if (!this.canInspect()) {
            return;
        }

        String selectedKnife = this.knifeModel.getValue().getName();
        boolean isDefault = "Default Sword".equalsIgnoreCase(selectedKnife);
        boolean inspecting = this.isInspecting();

        // If default vanilla sword and not inspecting, let vanilla render
        if (isDefault && !inspecting) {
            return;
        }

        // If alwaysCustomModel is disabled and not inspecting, let vanilla render
        if (!this.alwaysCustomModel.getEffectiveValue() && !inspecting) {
            return;
        }

        ItemRenderer itemRenderer = event.getItemRenderer();
        if (itemRenderer == null || itemRenderer.isNull()) {
            return;
        }

        EntityPlayerSP player = Minecraft.thePlayer();
        float partialTicks = event.partialTicks;
        float swingProgress = player.L(partialTicks);

        // Cancel vanilla sword rendering
        event.setCancelled(true);

        long elapsed = System.currentTimeMillis() - this.inspectStartTime;
        float p = inspecting ? ((float)elapsed / (float)this.inspectDuration) : 0.0f;
        if (p < 0.0f) p = 0.0f;
        if (p > 1.0f) p = 1.0f;

        float equipProgress = 1.0f - (itemRenderer.e() + (itemRenderer.R() - itemRenderer.e()) * partialTicks);
        float pitch = player.D() + (player.V() - player.D()) * partialTicks;
        float yaw = player.j() + (player.J() - player.j()) * partialTicks;

        this.applyViewRotation(pitch, yaw);
        itemRenderer.X(player);
        this.applyCameraLag(player, partialTicks);

        ViewModel vm = Vape.INSTANCE.getModManager().getMod(ViewModel.class);

        // Render player sleeve and arm in first-person camera space
        boolean renderArm = (vm == null || !vm.isEnabled() || vm.showArm.getEffectiveValue());
        if (renderArm) {
            this.renderPlayerArm(player, equipProgress, swingProgress, vm);
        }

        OpenGlBackendHolder.backend.enableCapability(32826);
        GL11.glPushMatrix();

        this.applyItemTransform(equipProgress, swingProgress);

        // Blocking transform if player is right-click blocking and not inspecting
        boolean blocking = player.o$src$Z$1iprrmi() && player.j$src$I$1in0s92() > 0;
        if (!inspecting && blocking) {
            this.applyBlockingTransform();
        }

        // Apply ViewModel offsets & custom swing animations if enabled
        if (vm != null && vm.isEnabled()) {
            vm.applyItemOffsets();
            vm.applyCustomSwing(swingProgress, blocking);
        } else if (swingProgress > 0.0f && !inspecting) {
            // High-impact CS:GO knife slash motion toward crosshair
            float sinSqrt = MathUtil.sin(MathUtil.sqrt(swingProgress) * (float)Math.PI);
            float sinSq = MathUtil.sin(swingProgress * swingProgress * (float)Math.PI);
            GL11.glTranslatef(-0.20f * sinSqrt, 0.12f * sinSqrt, -0.26f * sinSqrt);
            GlStateManager.d(sinSqrt * -50.0f, 1.0f, 0.0f, 0.0f);
            GlStateManager.d(sinSq * -30.0f, 0.0f, 0.0f, 1.0f);
            GlStateManager.d(sinSqrt * 35.0f, 0.0f, 1.0f, 0.0f);
        }

        if (inspecting) {
            this.applyInspectTransform(p, this.activeTrick);
        }

        if (isDefault) {
            itemRenderer.g(player, itemRenderer.k(), ItemRendererBridge.firstPerson());
        } else {
            BedrockKnifeModel model = KnifeManager.INSTANCE.getModel(selectedKnife);
            if (model != null) {
                GL11.glPushMatrix();
                // Orient custom 3D knife naturally pointing forward in player's grip
                GL11.glScalef(1.25f, 1.25f, 1.25f);
                GL11.glTranslatef(0.12f, 0.05f, -0.12f);
                GL11.glRotatef(-35.0f, 0.0f, 1.0f, 0.0f);
                GL11.glRotatef(15.0f, 1.0f, 0.0f, 0.0f);
                GL11.glRotatef(-60.0f, 0.0f, 0.0f, 1.0f);
                model.render();
                GL11.glPopMatrix();
            } else {
                itemRenderer.g(player, itemRenderer.k(), ItemRendererBridge.firstPerson());
            }
        }

        GL11.glPopMatrix();
        OpenGlBackendHolder.backend.disableCapability(32826);
        RenderHelper.s();
    }

    private void renderPlayerArm(EntityPlayerSP player, float equipProgress, float swingProgress, ViewModel vm) {
        try {
            GL11.glPushMatrix();
            if (vm != null && vm.isEnabled()) {
                float ax = ((Double) vm.armX.getValue()).floatValue();
                float ay = ((Double) vm.armY.getValue()).floatValue();
                float az = ((Double) vm.armZ.getValue()).floatValue();
                float as = ((Double) vm.armScale.getValue()).floatValue();
                if (ax != 0.0f || ay != 0.0f || az != 0.0f) {
                    GL11.glTranslatef(ax, ay, az);
                }
                if (as > 0.01f && Math.abs(as - 1.0f) > 0.001f) {
                    GL11.glScalef(as, as, as);
                }
            }
            ItemRenderer.renderArmDirect(player, equipProgress, swingProgress);
            GL11.glPopMatrix();
        } catch (Throwable ignored) {}
    }

    private void applyBlockingTransform() {
        GL11.glTranslatef(-0.35f, 0.15f, 0.0f);
        GlStateManager.d(30.0f, 0.0f, 1.0f, 0.0f);
        GlStateManager.d(-80.0f, 1.0f, 0.0f, 0.0f);
        GlStateManager.d(60.0f, 0.0f, 1.0f, 0.0f);
    }

    private void applyViewRotation(float pitch, float yaw) {
        GL11.glPushMatrix();
        GlStateManager.d(pitch, 1.0f, 0.0f, 0.0f);
        GlStateManager.d(yaw, 0.0f, 1.0f, 0.0f);
        RenderHelper.e();
        GL11.glPopMatrix();
    }

    private void applyCameraLag(EntityPlayerSP player, float partialTicks) {
        float prevPitch = player.n$src$F$1u53eru() + (player.t$src$F$1u8e6c0() - player.n$src$F$1u53eru()) * partialTicks;
        float prevYaw = player.x$src$F$1ualcpg() + (player.q$src$F$1u6qsjx() - player.x$src$F$1ualcpg()) * partialTicks;
        GlStateManager.d((player.V() - prevPitch) * 0.1f, 1.0f, 0.0f, 0.0f);
        GlStateManager.d((player.J() - prevYaw) * 0.1f, 0.0f, 1.0f, 0.0f);
    }

    private void applyItemTransform(float equipProgress, float swingProgress) {
        GL11.glTranslatef(0.56f, -0.52f, -0.72f);
        GL11.glTranslatef(0.0f, equipProgress * -0.6f, 0.0f);
        GlStateManager.d(45.0f, 0.0f, 1.0f, 0.0f);
        float squaredSwing = MathUtil.sin(swingProgress * swingProgress * (float)Math.PI);
        float swingArc = MathUtil.sin(MathUtil.sqrt(swingProgress) * (float)Math.PI);
        GlStateManager.d(squaredSwing * -20.0f, 0.0f, 1.0f, 0.0f);
        GlStateManager.d(swingArc * -20.0f, 0.0f, 0.0f, 1.0f);
        GlStateManager.d(swingArc * -80.0f, 1.0f, 0.0f, 0.0f);
        GL11.glScalef(0.4f, 0.4f, 0.4f);
    }

    private void applyInspectTransform(float p, String trick) {
        // CorzClient cubic easing & rise-settle envelope
        float smooth = p < 0.5f ? 4.0f * p * p * p : 1.0f - (float)Math.pow(-2.0f * p + 2.0f, 3.0) / 2.0f;
        float anticipation = -20.0f * (float)Math.sin(Math.PI * Math.min(1.0f, p / 0.22f));
        float overshoot = 15.0f * (p > 0.68f ? (float)Math.sin(Math.PI * ((p - 0.68f) / 0.32f)) : 0.0f);
        float rise = Math.min(1.0f, p / 0.16f);
        float settle = Math.min(1.0f, (1.0f - p) / 0.20f);
        float envelope = Math.max(0.0f, Math.min(rise, settle));

        // Presentation lift toward center screen
        GL11.glTranslatef(-0.45f * envelope, 0.32f * envelope, -0.35f * envelope);

        switch (trick) {
            case "Spin": {
                float rot = 360.0f * smooth + anticipation + overshoot;
                GlStateManager.d(rot, 0.0f, 1.0f, 0.0f);
                GlStateManager.d(envelope * -25.0f, 1.0f, 0.0f, 0.0f);
                GlStateManager.d(envelope * 15.0f, 0.0f, 0.0f, 1.0f);
                break;
            }
            case "Flip": {
                float rot = 360.0f * smooth + anticipation + overshoot;
                GlStateManager.d(rot, 1.0f, 0.0f, 0.0f);
                GlStateManager.d(envelope * 20.0f, 0.0f, 1.0f, 0.0f);
                GL11.glTranslatef(0.0f, envelope * 0.25f, envelope * -0.15f);
                break;
            }
            case "Barrel Roll": {
                float rot = 360.0f * smooth + anticipation + overshoot;
                GlStateManager.d(rot, 0.0f, 0.0f, 1.0f);
                GlStateManager.d(envelope * -20.0f, 0.0f, 1.0f, 0.0f);
                GL11.glTranslatef(envelope * 0.20f, envelope * 0.10f, 0.0f);
                break;
            }
            case "Twirl": {
                float rot = 360.0f * smooth + anticipation + overshoot;
                GlStateManager.d(rot, 0.0f, 0.0f, 1.0f);
                GlStateManager.d((float)Math.sin(p * Math.PI * 2.0) * 35.0f * envelope, 0.0f, 1.0f, 0.0f);
                break;
            }
            case "Toss": {
                float tossHeight = 4.0f * p * (1.0f - p);
                GL11.glTranslatef(-0.1f * envelope, tossHeight * 1.3f, -tossHeight * 0.35f);
                float rot = 360.0f * smooth + anticipation + overshoot;
                GlStateManager.d(rot, 1.0f, 0.0f, 0.0f);
                break;
            }
            case "Butterfly": {
                float rot = 720.0f * smooth + anticipation + overshoot;
                GlStateManager.d(rot, 0.0f, 1.0f, 0.0f);
                GlStateManager.d(360.0f * smooth * 0.5f, 0.0f, 0.0f, 1.0f);
                GlStateManager.d(envelope * -15.0f, 1.0f, 0.0f, 0.0f);
                GL11.glTranslatef(envelope * -0.15f, envelope * 0.22f, envelope * -0.12f);
                break;
            }
            default: {
                float rot = 360.0f * smooth + anticipation + overshoot;
                GlStateManager.d(rot, 0.0f, 1.0f, 0.0f);
                break;
            }
        }
    }

    private void playClickSound(float volume, float pitch) {
        try {
            EntityPlayerSP player = Minecraft.thePlayer();
            if (player != null && player.isNotNull()) {
                Object handle = player.getObject();
                for (Method m : handle.getClass().getMethods()) {
                    if (m.getName().equals("playSound") && m.getParameterTypes().length == 3) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts[0] == String.class && pts[1] == float.class && pts[2] == float.class) {
                            m.invoke(handle, "random.click", volume, pitch);
                            return;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
    }
}
