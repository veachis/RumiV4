package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPreTick;
import gg.vape.event.impl.EventRender3D;
import gg.vape.mapping.mappings.MEntityPlayer;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.hud.FreeLookHudModule;
import gg.vape.unmap.ImageParser$Format;
import gg.vape.utils.render.GlImageTexture;
import gg.vape.utils.render.GuiRenderPrimitives;
import gg.vape.utils.render.OpenGlBackendHolder;
import gg.vape.utils.render.RenderUtils;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.ActiveRenderInfo;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.ForgeVersion;
import gg.vape.wrapper.impl.GlStateManager;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RenderManager;
import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import org.lwjgl.opengl.GL11;

public class CustomCape
extends Mod {
    private final ColorValue capeColor;
    private final ColorValue iconColor;
    private final NumberValue scale;
    private final NumberValue emblemSize;
    private final NumberValue emblemYOffset;
    private final BooleanValue wavePhysics;
    private final BooleanValue invertIcon;
    public final BooleanValue flipH;
    private final BooleanValue thirdPersonOnly;

    private GlImageTexture capeTexture;
    private boolean textureLoadAttempted;

    // 20 TPS tick-synchronized chasing coordinates
    private double prevChasingX;
    private double prevChasingY;
    private double prevChasingZ;
    private double chasingX;
    private double chasingY;
    private double chasingZ;
    private boolean chasingInitialized;

    public CustomCape() {
        super("CustomCape", -16711936, Category.RENDER, "Renders an authentic black 3D cape on your player's back with an upright centered blue emblem.");
        this.capeColor = ColorValue.create(this, "Cape Color", new Color(18, 18, 22, 255));
        this.iconColor = ColorValue.create(this, "Icon Color", new Color(255, 255, 255, 255));
        this.scale = NumberValue.create(this, "Scale", "#.##", "x", 0.6, 1.0, 1.5, 0.05);
        this.emblemSize = NumberValue.create(this, "Emblem Size", "#.##", "x", 0.4, 0.78, 1.3, 0.05);
        this.emblemYOffset = NumberValue.create(this, "Icon Y Offset", "#.##", "", -0.3, 0.0, 0.3, 0.02);
        this.wavePhysics = BooleanValue.create(this, "Wave Physics", true, "Animates authentic cape wind and walk sway.");
        this.invertIcon = BooleanValue.create(this, "Invert Icon", false, "Flips the emblem vertically if needed.");
        this.flipH = BooleanValue.create(this, "Flip Horizontal", false, "Flips the emblem horizontally if needed.");
        this.thirdPersonOnly = BooleanValue.create(this, "Third Person Only", true, "Only renders when in third person or FreeLook.");

        this.addValue(
                this.capeColor,
                this.iconColor,
                this.scale,
                this.emblemSize,
                this.emblemYOffset,
                this.wavePhysics,
                this.invertIcon,
                this.flipH,
                this.thirdPersonOnly
        );
    }

    private GlImageTexture ensureCapeTexture() {
        if (this.capeTexture != null) {
            return this.capeTexture;
        }
        if (this.textureLoadAttempted) {
            return null;
        }
        this.textureLoadAttempted = true;
        try {
            InputStream stream = CustomCape.class.getResourceAsStream("/textures/custom_cape.png");
            if (stream == null) {
                stream = CustomCape.class.getResourceAsStream("/resources/textures/custom_cape.png");
            }
            if (stream == null) {
                byte[] bytes = Vape.readResource("textures/custom_cape.png");
                if (bytes != null && bytes.length > 0) {
                    stream = new ByteArrayInputStream(bytes);
                }
            }
            if (stream != null) {
                this.capeTexture = new GlImageTexture(stream, 9729, 33071, ImageParser$Format.RGBA);
            }
        }
        catch (Throwable t) {
            Vape.logThrowable(t);
        }
        return this.capeTexture;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        try {
            gg.vape.discord.DiscordRpcService.INSTANCE.start();
        } catch (Throwable ignored) {}
    }

    @EventHandler
    public void onTick(EventPreTick event) {
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player == null || player.isNull()) {
            return;
        }
        double px = player.z();
        double py = player.N();
        double pz = player.h();

        if (!this.chasingInitialized) {
            this.chasingInitialized = true;
            this.prevChasingX = this.chasingX = px;
            this.prevChasingY = this.chasingY = py;
            this.prevChasingZ = this.chasingZ = pz;
            return;
        }

        this.prevChasingX = this.chasingX;
        this.prevChasingY = this.chasingY;
        this.prevChasingZ = this.chasingZ;

        double d0 = px - this.chasingX;
        double d1 = py - this.chasingY;
        double d2 = pz - this.chasingZ;
        double maxDelta = 10.0;

        if (d0 > maxDelta) this.chasingX = this.prevChasingX = px;
        if (d1 > maxDelta) this.chasingY = this.prevChasingY = py;
        if (d2 > maxDelta) this.chasingZ = this.prevChasingZ = pz;
        if (d0 < -maxDelta) this.chasingX = this.prevChasingX = px;
        if (d1 < -maxDelta) this.chasingY = this.prevChasingY = py;
        if (d2 < -maxDelta) this.chasingZ = this.prevChasingZ = pz;

        this.chasingX += d0 * 0.25;
        this.chasingY += d1 * 0.25;
        this.chasingZ += d2 * 0.25;
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        EntityPlayerSP player = event.getThePlayer();
        if (player == null || player.isNull() || event.getWorld().isNull()) {
            return;
        }
        if (this.thirdPersonOnly.getEffectiveValue().booleanValue()
                && Minecraft.gameSettings().x() == 0
                && !FreeLookHudModule.isActive()) {
            return;
        }
        GlImageTexture texture = this.ensureCapeTexture();
        if (texture == null) {
            return;
        }

        float partialTicks = event.getTicks();
        double camX = RenderManager.getInterpolatedRenderPosX();
        double camY = RenderManager.getInterpolatedRenderPosY();
        double camZ = RenderManager.getInterpolatedRenderPosZ();

        double prevPosX = player.M();
        double prevPosY = player.W();
        double prevPosZ = player.m$src$D$fwnne5();
        double posX = player.z();
        double posY = player.N();
        double posZ = player.h();

        double interpX = prevPosX + (posX - prevPosX) * (double)partialTicks - camX;
        double interpY = prevPosY + (posY - prevPosY) * (double)partialTicks - camY;
        double interpZ = prevPosZ + (posZ - prevPosZ) * (double)partialTicks - camZ;

        if (ForgeVersion.MC_1_16_5.d() && !GuiRenderPrimitives.d() && Minecraft.gameSettings().x() != 0) {
            ActiveRenderInfo renderInfo = Minecraft.m$src$Lgg_vape_wrapper_impl_EntityRenderer_$13begmf().l();
            interpX += camX - renderInfo.o().getX();
            interpY += camY - renderInfo.o().getY();
            interpZ += camZ - renderInfo.o().getZ();
        }

        boolean sneaking = player.P();

        float prevBodyYaw = player.S$src$F$151gtcb();
        float curBodyYaw = player.W$src$F$153nzpr();
        float bodyYaw = prevBodyYaw + (curBodyYaw - prevBodyYaw) * partialTicks;

        double cPrevX = this.prevChasingX;
        double cPrevY = this.prevChasingY;
        double cPrevZ = this.prevChasingZ;
        double cX = this.chasingX;
        double cY = this.chasingY;
        double cZ = this.chasingZ;

        try {
            MEntityPlayer mPlayer = Vape.INSTANCE.getMappings().hd;
            Object obj = player.getObject();
            double testX = MEntityPlayer.v(mPlayer, obj);
            if (testX != 0.0) {
                cPrevX = MEntityPlayer.l(mPlayer, obj);
                cPrevY = MEntityPlayer.F(mPlayer, obj);
                cPrevZ = MEntityPlayer.s(mPlayer, obj);
                cX = testX;
                cY = MEntityPlayer.S(mPlayer, obj);
                cZ = MEntityPlayer.q(mPlayer, obj);
            }
        }
        catch (Throwable ignored) {
        }

        double d0 = cPrevX + (cX - cPrevX) * (double)partialTicks - (prevPosX + (posX - prevPosX) * (double)partialTicks);
        double d1 = cPrevY + (cY - cPrevY) * (double)partialTicks - (prevPosY + (posY - prevPosY) * (double)partialTicks);
        double d2 = cPrevZ + (cZ - cPrevZ) * (double)partialTicks - (prevPosZ + (posZ - prevPosZ) * (double)partialTicks);

        double yawRad = (double)bodyYaw * Math.PI / 180.0;
        double sinYaw = Math.sin(yawRad);
        double cosYaw = -Math.cos(yawRad);

        float pitchSwing = (float)d1 * 10.0f;
        if (pitchSwing < -6.0f) pitchSwing = -6.0f;
        if (pitchSwing > 32.0f) pitchSwing = 32.0f;

        float forwardSwing = (float)(d0 * sinYaw + d2 * cosYaw) * 100.0f;
        float sideSwing = (float)(d0 * cosYaw - d2 * sinYaw) * 100.0f;

        if (forwardSwing < 0.0f) forwardSwing = 0.0f;
        if (forwardSwing > 165.0f) forwardSwing = 165.0f;

        // Vanilla Cape formula: base angle + motion swing + height swing
        float tilt = 6.0f + forwardSwing / 2.0f + pitchSwing;
        if (sneaking) {
            tilt += 22.0f;
        }
        if (tilt < 4.0f) {
            tilt = 4.0f;
        }
        if (tilt > 82.0f) {
            tilt = 82.0f;
        }

        float roll = sideSwing / 4.0f;
        float yawOffset = -sideSwing / 4.0f;
        if (roll < -6.0f) roll = -6.0f;
        if (roll > 6.0f) roll = 6.0f;
        if (yawOffset < -6.0f) yawOffset = -6.0f;
        if (yawOffset > 6.0f) yawOffset = 6.0f;

        if (this.wavePhysics.getEffectiveValue().booleanValue()) {
            double waveTime = (double)System.currentTimeMillis() / 750.0;
            tilt += (float)(Math.sin(waveTime) * 1.5);
            roll += (float)(Math.cos(waveTime * 0.7) * 1.0);
        }

        float scaleFactor = ((Double)this.scale.getValue()).floatValue();
        float capeWidth = 0.625f * scaleFactor;
        float capeHeight = 1.000f * scaleFactor;
        float halfW = capeWidth / 2.0f;
        float thickness = 0.055f * scaleFactor;

        Color clothColor = this.capeColor.getMutableColor();
        Color emblemColor = this.iconColor.getMutableColor();
        Color trimColor = new Color(
                Math.max(0, clothColor.getRed() - 8),
                Math.max(0, clothColor.getGreen() - 8),
                Math.max(0, clothColor.getBlue() - 8),
                clothColor.getAlpha()
        );

        // 1. Setup camera FIRST before touching matrices
        event.getEntityRenderer().B(0.0);

        int previousTexture = GL11.glGetInteger(32873);
        boolean blendEnabled = GL11.glIsEnabled(3042);
        boolean cullEnabled = GL11.glIsEnabled(2884);
        boolean depthEnabled = GL11.glIsEnabled(2929);
        boolean lightingEnabled = GL11.glIsEnabled(2896);
        boolean texture2dEnabled = GL11.glIsEnabled(3553);

        if (!blendEnabled) {
            GlStateManager.enableBlend();
        }
        GL11.glBlendFunc(770, 771);

        // Proper depth testing: player body in front occludes the cape in 3D
        if (!depthEnabled) {
            GL11.glEnable(2929);
        }
        GL11.glDepthMask(true);

        if (cullEnabled) {
            GL11.glDisable(2884);
        }
        if (lightingEnabled) {
            GlStateManager.disableLighting();
        }

        // 2. Position at player feet, rotate by bodyYaw (180 - bodyYaw matches Minecraft entity coordinates)
        OpenGlBackendHolder.backend.pushMatrix();

        OpenGlBackendHolder.backend.translate(interpX, interpY, interpZ);
        OpenGlBackendHolder.backend.rotate(180.0f - bodyYaw, 0.0f, 1.0f, 0.0f);

        // 3. Anchor at shoulders on the back of torso (+Z is back of torso)
        // In 1.8.9, sneaking torso leans forward ~28 deg from hips
        // shoulderY = 1.30 and backZ = 0.07 keeps cape anchored accurately on back surface without sinking into body
        double shoulderY = sneaking ? 1.30 : 1.375;
        double backZ = sneaking ? 0.07 : 0.125;
        OpenGlBackendHolder.backend.translate(0.0, shoulderY, backZ);

        // 4. Dynamic cape swing away from player spine (-tilt swings -Y towards +Z)
        OpenGlBackendHolder.backend.rotate(-tilt, 1.0f, 0.0f, 0.0f);
        OpenGlBackendHolder.backend.rotate(roll, 0.0f, 0.0f, 1.0f);
        OpenGlBackendHolder.backend.rotate(yawOffset, 0.0f, 1.0f, 0.0f);

        GL11.glDisable(3553);

        // 5. Front/Inner face (facing player's back, z = 0)
        GL11.glColor4f(clothColor.getRed() / 255.0f, clothColor.getGreen() / 255.0f, clothColor.getBlue() / 255.0f, clothColor.getAlpha() / 255.0f);
        GL11.glBegin(7);
        GL11.glVertex3f(-halfW, 0.0f, 0.0f);
        GL11.glVertex3f(halfW, 0.0f, 0.0f);
        GL11.glVertex3f(halfW, -capeHeight, 0.0f);
        GL11.glVertex3f(-halfW, -capeHeight, 0.0f);
        GL11.glEnd();

        // 6. Outer back face (facing backward/camera, z = thickness)
        GL11.glColor4f(clothColor.getRed() / 255.0f, clothColor.getGreen() / 255.0f, clothColor.getBlue() / 255.0f, clothColor.getAlpha() / 255.0f);
        GL11.glBegin(7);
        GL11.glVertex3f(-halfW, 0.0f, thickness);
        GL11.glVertex3f(halfW, 0.0f, thickness);
        GL11.glVertex3f(halfW, -capeHeight, thickness);
        GL11.glVertex3f(-halfW, -capeHeight, thickness);
        GL11.glEnd();

        // 7. Side trim faces
        GL11.glColor4f(trimColor.getRed() / 255.0f, trimColor.getGreen() / 255.0f, trimColor.getBlue() / 255.0f, trimColor.getAlpha() / 255.0f);
        GL11.glBegin(7);
        // Top edge
        GL11.glVertex3f(-halfW, 0.0f, 0.0f);
        GL11.glVertex3f(halfW, 0.0f, 0.0f);
        GL11.glVertex3f(halfW, 0.0f, thickness);
        GL11.glVertex3f(-halfW, 0.0f, thickness);

        // Bottom edge
        GL11.glVertex3f(-halfW, -capeHeight, 0.0f);
        GL11.glVertex3f(-halfW, -capeHeight, thickness);
        GL11.glVertex3f(halfW, -capeHeight, thickness);
        GL11.glVertex3f(halfW, -capeHeight, 0.0f);

        // Left edge (-halfW)
        GL11.glVertex3f(-halfW, 0.0f, 0.0f);
        GL11.glVertex3f(-halfW, 0.0f, thickness);
        GL11.glVertex3f(-halfW, -capeHeight, thickness);
        GL11.glVertex3f(-halfW, -capeHeight, 0.0f);

        // Right edge (+halfW)
        GL11.glVertex3f(halfW, 0.0f, 0.0f);
        GL11.glVertex3f(halfW, -capeHeight, 0.0f);
        GL11.glVertex3f(halfW, -capeHeight, thickness);
        GL11.glVertex3f(halfW, 0.0f, thickness);
        GL11.glEnd();

        // 8. Centered Upright Emblem on Outer Back Face (z = thickness + 0.0018f)
        // Standing at +Z facing -Z: -X is left, +X is right.
        // U=0 (left) maps to -emblemW / 2.0f, U=1 (right) maps to +emblemW / 2.0f so text is readable
        GL11.glEnable(3553);
        texture.bind();
        RenderUtils.w(emblemColor);

        float emblemScale = ((Double)this.emblemSize.getValue()).floatValue();
        float emblemW = halfW * 1.55f * emblemScale;
        float emblemH = emblemW * ((float)texture.height / (float)texture.width);
        float yShift = ((Double)this.emblemYOffset.getValue()).floatValue() * scaleFactor;

        float emblemCenterY = -0.38f * scaleFactor + yShift;
        float topY = emblemCenterY + emblemH / 2.0f;
        float bottomY = emblemCenterY - emblemH / 2.0f;
        float zLayer = thickness + 0.0018f;

        boolean invertVertical = this.invertIcon.getEffectiveValue().booleanValue();
        boolean flipHorizontal = this.flipH.getEffectiveValue().booleanValue();
        float vTop = invertVertical ? 1.0f : 0.0f;
        float vBottom = invertVertical ? 0.0f : 1.0f;
        // Default (flipHorizontal == false) matches the un-mirrored readable orientation
        float uLeft = flipHorizontal ? 1.0f : 0.0f;
        float uRight = flipHorizontal ? 0.0f : 1.0f;

        GL11.glBegin(7);
        GL11.glTexCoord2f(uLeft, vTop);
        GL11.glVertex3f(-emblemW / 2.0f, topY, zLayer);
        GL11.glTexCoord2f(uRight, vTop);
        GL11.glVertex3f(emblemW / 2.0f, topY, zLayer);
        GL11.glTexCoord2f(uRight, vBottom);
        GL11.glVertex3f(emblemW / 2.0f, bottomY, zLayer);
        GL11.glTexCoord2f(uLeft, vBottom);
        GL11.glVertex3f(-emblemW / 2.0f, bottomY, zLayer);
        GL11.glEnd();

        GlStateManager.bindTexture(previousTexture);
        if (!texture2dEnabled) {
            GL11.glDisable(3553);
        }
        if (lightingEnabled) {
            GlStateManager.enableLighting();
        }
        if (cullEnabled) {
            GL11.glEnable(2884);
        }
        if (!depthEnabled) {
            GL11.glDisable(2929);
        }
        if (!blendEnabled) {
            GlStateManager.disableBlend();
        }
        GL11.glColor4f(1.0f, 1.0f, 1.0f, 1.0f);

        OpenGlBackendHolder.backend.popMatrix();
        event.getEntityRenderer().O(0.0);
    }
}
