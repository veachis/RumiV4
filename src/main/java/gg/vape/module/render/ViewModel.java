package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.EventPriority;
import gg.vape.event.impl.EventRenderItemInFirstPerson;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.unmap.ModeOption;
import gg.vape.utils.MathUtil;
import gg.vape.utils.render.OpenGlBackendHolder;
import gg.vape.value.BooleanValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.GlStateManager;
import gg.vape.wrapper.impl.ItemRenderer;
import gg.vape.wrapper.impl.ItemRendererBridge;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RenderHelper;
import org.lwjgl.opengl.GL11;

public class ViewModel extends Mod {
    // Positioning
    public final NumberValue posX;
    public final NumberValue posY;
    public final NumberValue posZ;

    // Rotation
    public final NumberValue rotPitch;
    public final NumberValue rotYaw;
    public final NumberValue rotRoll;

    // Scale
    public final NumberValue itemScale;

    // Animations
    private final ModeOption animDefault = new ModeOption("Default");
    private final ModeOption anim1_7 = new ModeOption("1.7 BlockHit");
    private final ModeOption animSlash = new ModeOption("CS:GO Slash");
    private final ModeOption animPunch = new ModeOption("Punch");
    private final ModeOption animSlide = new ModeOption("Slide");
    private final ModeOption animExhibition = new ModeOption("Exhibition");
    private final ModeOption animSpin = new ModeOption("Spin");

    public final ModeValue swingStyle;
    public final NumberValue swingSpeed;
    public final NumberValue swingStrength;

    // Arm / Hand
    public final BooleanValue showArm;
    public final NumberValue armScale;
    public final NumberValue armX;
    public final NumberValue armY;
    public final NumberValue armZ;

    public ViewModel() {
        super("ViewModel", -16711936, Category.RENDER, "Complete viewmodel manipulation: position, rotation, scale, custom 1.7/CS:GO swing animations and player arm visibility.");

        this.posX = NumberValue.create(this, "Item X", "#.##", "", -1.50, 0.00, 1.50, 0.02, "Horizontal item position offset.");
        this.posY = NumberValue.create(this, "Item Y", "#.##", "", -1.50, 0.00, 1.50, 0.02, "Vertical item position offset.");
        this.posZ = NumberValue.create(this, "Item Z", "#.##", "", -1.50, 0.00, 1.50, 0.02, "Forward/back item position offset.");

        this.rotPitch = NumberValue.create(this, "Item Pitch", "#", "°", -180.0, 0.0, 180.0, 1.0, "Vertical tilt angle.");
        this.rotYaw = NumberValue.create(this, "Item Yaw", "#", "°", -180.0, 0.0, 180.0, 1.0, "Horizontal rotation angle.");
        this.rotRoll = NumberValue.create(this, "Item Roll", "#", "°", -180.0, 0.0, 180.0, 1.0, "Z-axis tilt angle.");

        this.itemScale = NumberValue.create(this, "Item Scale", "#.##", "x", 0.10, 1.00, 2.50, 0.05, "Scale multiplier for held items.");

        this.swingStyle = ModeValue.create(this, "Swing Style", this.anim1_7,
                this.animDefault, this.anim1_7, this.animSlash, this.animPunch, this.animSlide, this.animExhibition, this.animSpin);
        this.swingSpeed = NumberValue.create(this, "Swing Speed", "#.#", "x", 0.2, 1.0, 3.0, 0.1, "Multiplier for the swing animation velocity.");
        this.swingStrength = NumberValue.create(this, "Swing Strength", "#", "%", 0.0, 100.0, 200.0, 5.0, "Swing arc intensity.");

        this.showArm = BooleanValue.create(this, "Render Arm", true, "Renders the player's sleeve and arm holding the weapon.");
        this.armScale = NumberValue.create(this, "Arm Scale", "#.##", "x", 0.50, 1.00, 1.50, 0.05, "Player arm scale multiplier.");
        this.armX = NumberValue.create(this, "Arm X", "#.##", "", -1.00, 0.00, 1.00, 0.02, "Arm horizontal offset.");
        this.armY = NumberValue.create(this, "Arm Y", "#.##", "", -1.00, 0.00, 1.00, 0.02, "Arm vertical offset.");
        this.armZ = NumberValue.create(this, "Arm Z", "#.##", "", -1.00, 0.00, 1.00, 0.02, "Arm depth offset.");

        this.addValue(
                this.posX, this.posY, this.posZ,
                this.rotPitch, this.rotYaw, this.rotRoll,
                this.itemScale,
                this.swingStyle, this.swingSpeed, this.swingStrength,
                this.showArm, this.armScale, this.armX, this.armY, this.armZ
        );
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onRenderItemInFirstPerson(EventRenderItemInFirstPerson event) {
        if (!this.isEnabled()) return;

        SwordInspect inspect = Vape.INSTANCE.getModManager().getMod(SwordInspect.class);
        if (inspect != null && inspect.isEnabled()) {
            boolean inspecting = inspect.isInspecting();
            String knife = inspect.knifeModel.getValue().getName();
            boolean isCustomKnife = !"Default Sword".equalsIgnoreCase(knife);
            // If SwordInspect is actively overriding, let SwordInspect manage rendering
            if (inspecting || (isCustomKnife && inspect.alwaysCustomModel.getEffectiveValue())) {
                return;
            }
        }

        ItemRenderer itemRenderer = event.getItemRenderer();
        if (itemRenderer == null || itemRenderer.isNull()) return;

        EntityPlayerSP player = Minecraft.thePlayer();
        if (player == null || player.isNull()) return;

        float partialTicks = event.partialTicks;
        float equipProgress = 1.0f - (itemRenderer.e() + (itemRenderer.R() - itemRenderer.e()) * partialTicks);
        float swingProgress = player.L(partialTicks);

        boolean blocking = player.o$src$Z$1iprrmi() && player.j$src$I$1in0s92() > 0;
        gg.vape.wrapper.impl.ItemStack currentItem = itemRenderer.k();
        boolean hasItem = currentItem != null && !currentItem.isNull() && currentItem.getObject() != null;

        event.setCancelled(true);

        float pitch = player.D() + (player.V() - player.D()) * partialTicks;
        float yaw = player.j() + (player.J() - player.j()) * partialTicks;

        GL11.glPushMatrix();
        GlStateManager.d(pitch, 1.0f, 0.0f, 0.0f);
        GlStateManager.d(yaw, 0.0f, 1.0f, 0.0f);
        RenderHelper.e();
        GL11.glPopMatrix();

        itemRenderer.X(player);

        float prevPitch = player.n$src$F$1u53eru() + (player.t$src$F$1u8e6c0() - player.n$src$F$1u53eru()) * partialTicks;
        float prevYaw = player.x$src$F$1ualcpg() + (player.q$src$F$1u6qsjx() - player.x$src$F$1ualcpg()) * partialTicks;
        GlStateManager.d((player.V() - prevPitch) * 0.1f, 1.0f, 0.0f, 0.0f);
        GlStateManager.d((player.J() - prevYaw) * 0.1f, 0.0f, 1.0f, 0.0f);

        if (!hasItem) {
            itemRenderer.renderPlayerArm(player, equipProgress, swingProgress);
            RenderHelper.s();
            return;
        }

        if (this.showArm.getEffectiveValue()) {
            GL11.glPushMatrix();
            float ax = ((Double) this.armX.getValue()).floatValue();
            float ay = ((Double) this.armY.getValue()).floatValue();
            float az = ((Double) this.armZ.getValue()).floatValue();
            float as = ((Double) this.armScale.getValue()).floatValue();
            if (ax != 0.0f || ay != 0.0f || az != 0.0f) {
                GL11.glTranslatef(ax, ay, az);
            }
            if (as > 0.01f && Math.abs(as - 1.0f) > 0.001f) {
                GL11.glScalef(as, as, as);
            }
            itemRenderer.renderPlayerArm(player, equipProgress, swingProgress);
            GL11.glPopMatrix();
        }

        OpenGlBackendHolder.backend.enableCapability(32826);
        GL11.glPushMatrix();

        AspectRatio ar = Vape.INSTANCE.getModManager().getMod(AspectRatio.class);
        if (ar != null && ar.isEnabled() && ar.stretchHands.getEffectiveValue()) {
            float arFactor = ar.getStretchFactor();
            if (Math.abs(arFactor - 1.0f) > 0.001f) {
                GL11.glScalef(arFactor, 1.0f, 1.0f);
            }
        }

        // 1. Vanilla base placement
        GL11.glTranslatef(0.56f, -0.52f, -0.72f);
        GL11.glTranslatef(0.0f, equipProgress * -0.6f, 0.0f);
        GlStateManager.d(45.0f, 0.0f, 1.0f, 0.0f);

        // 2. User ViewModel offsets
        this.applyItemOffsets();

        // 3. User Custom Swing animation
        if (blocking) {
            GL11.glTranslatef(-0.35f, 0.15f, 0.0f);
            GlStateManager.d(30.0f, 0.0f, 1.0f, 0.0f);
            GlStateManager.d(-80.0f, 1.0f, 0.0f, 0.0f);
            GlStateManager.d(60.0f, 0.0f, 1.0f, 0.0f);
        }
        this.applyCustomSwing(swingProgress, blocking);

        // 4. Render item
        GL11.glScalef(0.4f, 0.4f, 0.4f);
        itemRenderer.g(player, currentItem, ItemRendererBridge.firstPerson());

        GL11.glPopMatrix();
        OpenGlBackendHolder.backend.disableCapability(32826);
        RenderHelper.s();
    }

    public void applyItemOffsets() {
        if (!this.isEnabled()) return;

        float x = ((Double) this.posX.getValue()).floatValue();
        float y = ((Double) this.posY.getValue()).floatValue();
        float z = ((Double) this.posZ.getValue()).floatValue();
        if (x != 0.0f || y != 0.0f || z != 0.0f) {
            GL11.glTranslatef(x, y, z);
        }

        float pitch = ((Double) this.rotPitch.getValue()).floatValue();
        float yaw = ((Double) this.rotYaw.getValue()).floatValue();
        float roll = ((Double) this.rotRoll.getValue()).floatValue();
        if (pitch != 0.0f) GlStateManager.d(pitch, 1.0f, 0.0f, 0.0f);
        if (yaw != 0.0f) GlStateManager.d(yaw, 0.0f, 1.0f, 0.0f);
        if (roll != 0.0f) GlStateManager.d(roll, 0.0f, 0.0f, 1.0f);

        float s = ((Double) this.itemScale.getValue()).floatValue();
        if (s > 0.01f && Math.abs(s - 1.0f) > 0.001f) {
            GL11.glScalef(s, s, s);
        }
    }

    public void applyCustomSwing(float swingProgress, boolean blocking) {
        if (swingProgress <= 0.0f && !blocking) {
            return;
        }

        float strength = ((Double) this.swingStrength.getValue()).floatValue() / 100.0f;
        float sin1 = MathUtil.sin(swingProgress * (float)Math.PI) * strength;
        float sinSqrt = MathUtil.sin(MathUtil.sqrt(swingProgress) * (float)Math.PI) * strength;
        float sinSq = MathUtil.sin(swingProgress * swingProgress * (float)Math.PI) * strength;

        String style = this.swingStyle.getValue().getName();
        switch (style) {
            case "1.7 BlockHit":
                if (blocking) {
                    GL11.glTranslatef(-0.15f, 0.10f, -0.10f);
                    GlStateManager.d(-sinSqrt * 35.0f, 1.0f, 0.0f, 0.0f);
                    GlStateManager.d(sinSqrt * 30.0f, 0.0f, 0.0f, 1.0f);
                    GlStateManager.d(sinSq * -20.0f, 0.0f, 1.0f, 0.0f);
                } else if (swingProgress > 0.0f) {
                    GlStateManager.d(sinSqrt * -20.0f, 0.0f, 0.0f, 1.0f);
                    GlStateManager.d(sinSqrt * -70.0f, 1.0f, 0.0f, 0.0f);
                    GlStateManager.d(sinSq * -20.0f, 0.0f, 1.0f, 0.0f);
                }
                break;

            case "CS:GO Slash":
                if (swingProgress > 0.0f) {
                    GL11.glTranslatef(-0.25f * sinSqrt, 0.12f * sin1, -0.28f * sinSqrt);
                    GlStateManager.d(sinSqrt * -55.0f, 1.0f, 0.0f, 0.0f);
                    GlStateManager.d(sinSq * -40.0f, 0.0f, 0.0f, 1.0f);
                    GlStateManager.d(sinSqrt * 40.0f, 0.0f, 1.0f, 0.0f);
                }
                break;

            case "Punch":
                if (swingProgress > 0.0f) {
                    GL11.glTranslatef(0.0f, 0.10f * sin1, -0.45f * sinSqrt);
                    GlStateManager.d(sinSqrt * -25.0f, 1.0f, 0.0f, 0.0f);
                    GlStateManager.d(sin1 * 15.0f, 0.0f, 0.0f, 1.0f);
                }
                break;

            case "Slide":
                if (swingProgress > 0.0f) {
                    GL11.glTranslatef(-0.35f * sinSqrt, 0.0f, 0.0f);
                    GlStateManager.d(sinSqrt * -30.0f, 0.0f, 1.0f, 0.0f);
                    GlStateManager.d(sinSq * -20.0f, 0.0f, 0.0f, 1.0f);
                }
                break;

            case "Exhibition":
                if (swingProgress > 0.0f) {
                    GL11.glTranslatef(-0.20f * sinSqrt, 0.22f * sinSqrt, -0.20f * sinSqrt);
                    GlStateManager.d(sinSqrt * -80.0f, 1.0f, 0.0f, 0.0f);
                    GlStateManager.d(sinSqrt * 60.0f, 0.0f, 1.0f, 0.0f);
                    GlStateManager.d(sinSq * -40.0f, 0.0f, 0.0f, 1.0f);
                }
                break;

            case "Spin":
                if (swingProgress > 0.0f) {
                    GlStateManager.d(swingProgress * 360.0f * strength, 0.0f, 0.0f, 1.0f);
                    GL11.glTranslatef(-0.15f * sinSqrt, 0.10f * sinSqrt, -0.15f * sinSqrt);
                }
                break;

            case "Default":
            default:
                if (swingProgress > 0.0f) {
                    GlStateManager.d(sinSq * -20.0f, 0.0f, 1.0f, 0.0f);
                    GlStateManager.d(sinSqrt * -20.0f, 0.0f, 0.0f, 1.0f);
                    GlStateManager.d(sinSqrt * -80.0f, 1.0f, 0.0f, 0.0f);
                }
                break;
        }
    }
}
