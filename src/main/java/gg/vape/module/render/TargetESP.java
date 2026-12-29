package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventRender3D;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.combat.SilentAura;
import gg.vape.unmap.ModeOption;
import gg.vape.utils.RotationUtil;
import gg.vape.utils.render.RenderUtils;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.*;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

public class TargetESP extends Mod {
    private final ModeOption shapeRing = new ModeOption("EnergyRing");
    private final ModeOption shapeCrown = new ModeOption("CrownHalo");
    private final ModeOption shapeSpiral = new ModeOption("VortexHelix");
    private final ModeOption shapeCylinder = new ModeOption("VolumetricCapsule");
    private final ModeOption shapeRunic = new ModeOption("ArcaneRune");

    public final ModeValue shape;
    public final ColorValue auraColor;
    public final BooleanValue rainbow;
    public final NumberValue radius;
    public final NumberValue animSpeed;
    public final BooleanValue onlyOnHover;
    public final NumberValue maxDistance;
    public final BooleanValue glowBloom;

    private EntityLivingBase currentTarget = null;

    public TargetESP() {
        super("TargetESP", -16711936, Category.RENDER, "Displays high-end volumetric, filled 3D animated aura geometries around targets.");
        this.shape = ModeValue.create(this, "Aura Shape", this.shapeRing, this.shapeRing, this.shapeCrown, this.shapeSpiral, this.shapeCylinder, this.shapeRunic);
        this.auraColor = ColorValue.create(this, "Aura Color", new Color(0, 210, 255, 230));
        this.rainbow = BooleanValue.create(this, "Rainbow Mode", false, "Cycles dynamic rainbow chroma colors.");
        this.radius = NumberValue.create(this, "Radius", "#.##", "m", 0.40, 0.85, 1.80, 0.05, "Diameter of the aura effect.");
        this.animSpeed = NumberValue.create(this, "Animation Speed", "#.#", "x", 1.0, 3.5, 8.0, 0.5, "Rotation and pulsation speed.");
        this.onlyOnHover = BooleanValue.create(this, "Only On Hover", false, "Only shows when aiming mouse / crosshair towards the entity.");
        this.maxDistance = NumberValue.create(this, "Max Range", "#.#", "m", 3.0, 8.0, 20.0, 0.5, "Maximum distance to detect targets.");
        this.glowBloom = BooleanValue.create(this, "Soft Glow Bloom", true, "Adds soft volumetric gradient layers for bloom effect.");

        this.addValue(this.shape, this.auraColor, this.rainbow, this.radius, this.animSpeed, this.onlyOnHover, this.maxDistance, this.glowBloom);
    }

    private boolean isValidEspTarget(EntityLivingBase candidate, EntityPlayerSP thePlayer) {
        if (candidate == null || candidate.isNull()) return false;
        if (candidate.equals(thePlayer)) return false;
        if (candidate.M$src$Z$ff28xj() || candidate.w$src$F$15l9epb() <= 0.0f) return false;
        // Mobs exclusion: only target actual player entities
        if (!candidate.isInstance(MappedClasses.Yl)) return false;
        // Friends exclusion: ignore anyone on friends list
        try {
            if (Vape.INSTANCE.getFriendManager().isFriend(candidate)) {
                return false;
            }
        } catch (Throwable ignored) {}
        return true;
    }

    private EntityLivingBase findTarget(EntityPlayerSP thePlayer) {
        double maxDist = ((Double) this.maxDistance.getValue()).doubleValue();

        // 1. Priority 1: Entity directly under crosshair (mc.objectMouseOver)
        try {
            RayTraceResult mouseOver = Minecraft.p$src$Lgg_vape_wrapper_impl_RayTraceResult_$5rw6n0();
            if (mouseOver != null && mouseOver.isNotNull() && mouseOver.getEntity() != null) {
                Entity ent = mouseOver.getEntity();
                if (ent.isNotNull() && ent.isInstance(MappedClasses.Yl)) {
                    EntityLivingBase living = new EntityLivingBase(ent.getObject());
                    if (this.isValidEspTarget(living, thePlayer) && thePlayer.getDistanceToEntity(living) <= maxDist) {
                        return living;
                    }
                }
            }
        } catch (Throwable ignored) {}

        // 2. Priority 2: 3D View Vector Raytrace along player gaze
        try {
            EntityLivingBase rayHit = RotationUtil.b(maxDist, 0.45f, thePlayer, thePlayer);
            if (rayHit != null && this.isValidEspTarget(rayHit, thePlayer)) {
                return rayHit;
            }
        } catch (Throwable ignored) {}

        // 3. Priority 3: Scan all entities, pick closest to crosshair center
        EntityLivingBase bestInView = null;
        double bestAngle = this.onlyOnHover.getEffectiveValue() ? 16.0 : 50.0;
        try {
            World world = Minecraft.theWorld();
            if (world != null && world.isNotNull()) {
                List list = new ArrayList(world.z());
                for (Object obj : list) {
                    if (obj == null) continue;
                    Entity entity = new Entity(obj);
                    if (!entity.isInstance(MappedClasses.Yl)) continue;

                    EntityLivingBase living = new EntityLivingBase(obj);
                    if (!this.isValidEspTarget(living, thePlayer)) continue;
                    if (thePlayer.getDistanceToEntity(living) > maxDist) continue;

                    int angle = RotationUtil.a(thePlayer, living);
                    if (angle < bestAngle) {
                        bestAngle = angle;
                        bestInView = living;
                    }
                }
            }
        } catch (Throwable ignored) {}

        if (bestInView != null) {
            return bestInView;
        }

        // 4. Fallback to SilentAura target if not looking at anyone and onlyOnHover is off
        if (!this.onlyOnHover.getEffectiveValue()) {
            SilentAura sa = Vape.INSTANCE.getModManager().getMod(SilentAura.class);
            if (sa != null && sa.isEnabled() && sa.getTarget() != null && this.isValidEspTarget(sa.getTarget(), thePlayer)) {
                return sa.getTarget();
            }
        }

        return null;
    }

    private double getAngleTo(EntityPlayerSP player, Entity target) {
        double dx = target.z() - player.z();
        double dz = target.h() - player.h();
        double yawTo = Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
        double diff = Math.abs(wrapDegrees(yawTo - player.p()));
        return diff;
    }

    private double wrapDegrees(double value) {
        value = value % 360.0;
        if (value >= 180.0) value -= 360.0;
        if (value < -180.0) value += 360.0;
        return value;
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        if (!this.isEnabled()) return;
        EntityPlayerSP thePlayer = Minecraft.thePlayer();
        if (thePlayer == null || thePlayer.isNull()) return;

        EntityLivingBase target = findTarget(thePlayer);
        if (target == null || target.isNull()) {
            this.currentTarget = null;
            return;
        }
        this.currentTarget = target;

        float partialTicks = event.getTicks();
        double interpX = target.f() + (target.z() - target.f()) * partialTicks;
        double interpY = target.H() + (target.N() - target.H()) * partialTicks;
        double interpZ = target.R() + (target.h() - target.R()) * partialTicks;

        double renderX = interpX - RenderManager.getInterpolatedRenderPosX();
        double renderY = interpY - RenderManager.getInterpolatedRenderPosY();
        double renderZ = interpZ - RenderManager.getInterpolatedRenderPosZ();

        float rad = ((Double) this.radius.getValue()).floatValue();
        double speed = ((Double) this.animSpeed.getValue()).doubleValue();
        double time = (System.currentTimeMillis() % 100000L) / 1000.0 * speed;

        Color col = this.auraColor.getMutableColor();
        if (this.rainbow.getEffectiveValue()) {
            float hue = (float) ((System.currentTimeMillis() % 4000L) / 4000.0);
            col = Color.getHSBColor(hue, 0.85f, 1.0f);
        }

        event.getEntityRenderer().B(0.0);
        GL11.glPushMatrix();
        GL11.glTranslated(renderX, renderY, renderZ);

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDepthMask(false);
        GL11.glShadeModel(GL11.GL_SMOOTH);

        String sel = this.shape.getValue().getName();
        switch (sel) {
            case "CrownHalo":
                renderCrown(rad, time, col);
                break;
            case "VortexHelix":
                renderSpiral(rad, time, col);
                break;
            case "VolumetricCapsule":
                renderCylinder(rad, time, col);
                break;
            case "ArcaneRune":
                renderRunic(rad, time, col);
                break;
            case "EnergyRing":
            default:
                renderFloatingRing(rad, time, col);
                break;
        }

        GL11.glShadeModel(GL11.GL_FLAT);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1.0f, 1.0f, 1.0f, 1.0f);

        GL11.glPopMatrix();
        event.getEntityRenderer().O(0.0);
    }

    // 1. Shaded Energy Ring: Filled volumetric quad-strip ribbon + gradient glow halo
    private void renderFloatingRing(float rad, double time, Color col) {
        float r = col.getRed() / 255.0f;
        float g = col.getGreen() / 255.0f;
        float b = col.getBlue() / 255.0f;

        float hoverY = (float) (Math.sin(time * 2.2) * 0.45 + 1.05);
        float ribbonHalfH = 0.065f;

        // Volumetric soft vertical light curtain
        if (this.glowBloom.getEffectiveValue()) {
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int deg = 0; deg <= 360; deg += 10) {
                double angle = Math.toRadians(deg);
                double cos = Math.cos(angle) * rad;
                double sin = Math.sin(angle) * rad;

                GL11.glColor4f(r, g, b, 0.45f);
                GL11.glVertex3d(cos, hoverY, sin);

                GL11.glColor4f(r, g, b, 0.0f);
                GL11.glVertex3d(cos, hoverY - 0.55, sin);
            }
            GL11.glEnd();

            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int deg = 0; deg <= 360; deg += 10) {
                double angle = Math.toRadians(deg);
                double cos = Math.cos(angle) * rad;
                double sin = Math.sin(angle) * rad;

                GL11.glColor4f(r, g, b, 0.45f);
                GL11.glVertex3d(cos, hoverY, sin);

                GL11.glColor4f(r, g, b, 0.0f);
                GL11.glVertex3d(cos, hoverY + 0.35, sin);
            }
            GL11.glEnd();
        }

        // Main rotating energy ribbon (thick filled quad strip)
        GL11.glPushMatrix();
        GL11.glTranslatef(0.0f, hoverY, 0.0f);
        GL11.glRotated(time * 50.0, 0.0, 1.0, 0.0);
        GL11.glRotated(14.0 * Math.sin(time * 1.5), 1.0, 0.0, 0.0);

        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int deg = 0; deg <= 360; deg += 8) {
            double angle = Math.toRadians(deg);
            double cos = Math.cos(angle) * rad;
            double sin = Math.sin(angle) * rad;

            GL11.glColor4f(r, g, b, 0.90f);
            GL11.glVertex3d(cos, ribbonHalfH, sin);

            GL11.glColor4f(Math.min(1.0f, r + 0.3f), Math.min(1.0f, g + 0.3f), Math.min(1.0f, b + 0.3f), 0.95f);
            GL11.glVertex3d(cos, -ribbonHalfH, sin);
        }
        GL11.glEnd();

        // Orbiting glowing mana gems
        for (int i = 0; i < 4; i++) {
            double beadAngle = Math.toRadians(i * 90.0 + time * 120.0);
            double bx = Math.cos(beadAngle) * (rad * 1.05f);
            double bz = Math.sin(beadAngle) * (rad * 1.05f);

            GL11.glPushMatrix();
            GL11.glTranslated(bx, 0.0, bz);
            GL11.glRotated(time * 180.0, 0.0, 1.0, 1.0);
            drawFilledDiamond(0.08f, 0.12f, Color.WHITE, col);
            GL11.glPopMatrix();
        }
        GL11.glPopMatrix();

        // Inner counter-rotating resonance ring
        GL11.glPushMatrix();
        GL11.glTranslatef(0.0f, hoverY, 0.0f);
        GL11.glRotated(-time * 65.0, 0.0, 1.0, 0.0);
        GL11.glRotated(-12.0 * Math.cos(time * 1.5), 0.0, 0.0, 1.0);

        float innerRad = rad * 0.78f;
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int deg = 0; deg <= 360; deg += 10) {
            double angle = Math.toRadians(deg);
            double cos = Math.cos(angle) * innerRad;
            double sin = Math.sin(angle) * innerRad;

            GL11.glColor4f(1.0f, 1.0f, 1.0f, 0.85f);
            GL11.glVertex3d(cos, ribbonHalfH * 0.6f, sin);

            GL11.glColor4f(r, g, b, 0.70f);
            GL11.glVertex3d(cos, -ribbonHalfH * 0.6f, sin);
        }
        GL11.glEnd();
        GL11.glPopMatrix();
    }

    // 2. Crown Halo: 3D filled polygon crown hovering above head
    private void renderCrown(float rad, double time, Color col) {
        float r = col.getRed() / 255.0f;
        float g = col.getGreen() / 255.0f;
        float b = col.getBlue() / 255.0f;

        float headY = 2.15f + (float) (Math.sin(time * 2.8) * 0.08);

        GL11.glPushMatrix();
        GL11.glTranslatef(0.0f, headY, 0.0f);
        GL11.glRotated(time * 40.0, 0.0, 1.0, 0.0);

        int points = 8;
        float spikeH = 0.28f;
        float baseH = -0.06f;

        // Filled crown teeth (triangle fan / triangle strip with solid body)
        for (int i = 0; i < points; i++) {
            double a1 = Math.toRadians(i * (360.0 / points));
            double aMid = Math.toRadians((i + 0.5) * (360.0 / points));
            double a2 = Math.toRadians((i + 1) * (360.0 / points));

            double x1 = Math.cos(a1) * rad;
            double z1 = Math.sin(a1) * rad;
            double xMid = Math.cos(aMid) * (rad * 1.15f);
            double zMid = Math.sin(aMid) * (rad * 1.15f);
            double x2 = Math.cos(a2) * rad;
            double z2 = Math.sin(a2) * rad;

            GL11.glBegin(GL11.GL_TRIANGLES);
            // Front face
            GL11.glColor4f(r, g, b, 0.85f);
            GL11.glVertex3d(x1, baseH, z1);
            GL11.glColor4f(1.0f, 1.0f, 1.0f, 0.95f);
            GL11.glVertex3d(xMid, spikeH, zMid);
            GL11.glColor4f(r, g, b, 0.85f);
            GL11.glVertex3d(x2, baseH, z2);
            GL11.glEnd();
        }

        // Circular base band (thick filled band)
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int deg = 0; deg <= 360; deg += 10) {
            double angle = Math.toRadians(deg);
            double cos = Math.cos(angle) * rad;
            double sin = Math.sin(angle) * rad;

            GL11.glColor4f(r, g, b, 0.95f);
            GL11.glVertex3d(cos, baseH + 0.05f, sin);
            GL11.glColor4f(Math.min(1.0f, r + 0.2f), Math.min(1.0f, g + 0.2f), Math.min(1.0f, b + 0.2f), 0.90f);
            GL11.glVertex3d(cos, baseH, sin);
        }
        GL11.glEnd();

        // Hovering central gem above the crown
        GL11.glPushMatrix();
        GL11.glTranslatef(0.0f, spikeH + 0.15f, 0.0f);
        GL11.glRotated(time * 120.0, 0.0, 1.0, 0.0);
        drawFilledDiamond(0.12f, 0.20f, Color.WHITE, col);
        GL11.glPopMatrix();

        GL11.glPopMatrix();
    }

    // 3. Vortex Helix: Ascending double-spiral energy ribbon wrapping the entity
    private void renderSpiral(float rad, double time, Color col) {
        float r = col.getRed() / 255.0f;
        float g = col.getGreen() / 255.0f;
        float b = col.getBlue() / 255.0f;

        float totalHeight = 2.1f;
        int segments = 80;
        float ribbonWidth = 0.06f;

        for (int strand = 0; strand < 2; strand++) {
            double strandOffset = strand * Math.PI;

            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int i = 0; i <= segments; i++) {
                float frac = (float) i / (float) segments;
                float y = frac * totalHeight;
                double angle = frac * Math.PI * 4.5 + time * 3.5 + strandOffset;

                float currentRad = rad * (1.0f + 0.2f * (float) Math.sin(frac * Math.PI));
                double cos = Math.cos(angle) * currentRad;
                double sin = Math.sin(angle) * currentRad;

                float alpha = (float) Math.sin(frac * Math.PI) * 0.85f;
                GL11.glColor4f(r, g, b, alpha);
                GL11.glVertex3d(cos, y + ribbonWidth, sin);

                GL11.glColor4f(Math.min(1.0f, r + 0.4f), Math.min(1.0f, g + 0.4f), Math.min(1.0f, b + 0.4f), alpha * 1.1f);
                GL11.glVertex3d(cos, y - ribbonWidth, sin);
            }
            GL11.glEnd();
        }
    }

    // 4. Volumetric Capsule: Sleek modern vertical glowing cylinder with smooth alpha fade
    private void renderCylinder(float rad, double time, Color col) {
        float r = col.getRed() / 255.0f;
        float g = col.getGreen() / 255.0f;
        float b = col.getBlue() / 255.0f;

        float h = 2.05f;

        // Smooth vertical cylindrical gradient
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int deg = 0; deg <= 360; deg += 10) {
            double angle = Math.toRadians(deg);
            double cos = Math.cos(angle) * rad;
            double sin = Math.sin(angle) * rad;

            GL11.glColor4f(r, g, b, 0.45f);
            GL11.glVertex3d(cos, h, sin);

            GL11.glColor4f(r, g, b, 0.05f);
            GL11.glVertex3d(cos, 0.02, sin);
        }
        GL11.glEnd();

        // Scanning glowing beam moving up and down the capsule
        float scanY = (float) ((Math.sin(time * 3.0) * 0.5 + 0.5) * (h - 0.2) + 0.1);
        float scanH = 0.08f;

        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int deg = 0; deg <= 360; deg += 8) {
            double angle = Math.toRadians(deg);
            double cos = Math.cos(angle) * (rad * 1.02f);
            double sin = Math.sin(angle) * (rad * 1.02f);

            GL11.glColor4f(1.0f, 1.0f, 1.0f, 0.95f);
            GL11.glVertex3d(cos, scanY + scanH, sin);

            GL11.glColor4f(r, g, b, 0.90f);
            GL11.glVertex3d(cos, scanY - scanH, sin);
        }
        GL11.glEnd();
    }

    // 5. Arcane Rune: Arcane summoning seal on the ground with concentric rotating rings
    private void renderRunic(float rad, double time, Color col) {
        float r = col.getRed() / 255.0f;
        float g = col.getGreen() / 255.0f;
        float b = col.getBlue() / 255.0f;

        float groundY = 0.04f;

        // Outer rotating runic disc
        GL11.glPushMatrix();
        GL11.glTranslatef(0.0f, groundY, 0.0f);
        GL11.glRotated(time * 25.0, 0.0, 1.0, 0.0);

        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int deg = 0; deg <= 360; deg += 8) {
            double angle = Math.toRadians(deg);
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);

            GL11.glColor4f(r, g, b, 0.75f);
            GL11.glVertex3d(cos * rad, 0.0, sin * rad);

            GL11.glColor4f(r, g, b, 0.20f);
            GL11.glVertex3d(cos * (rad * 0.82f), 0.0, sin * (rad * 0.82f));
        }
        GL11.glEnd();

        // Hexagram / Star of David inscribed in circle
        int starPoints = 6;
        float starRad = rad * 0.80f;
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int tri = 0; tri < 2; tri++) {
            double offset = tri * Math.PI / 3.0;
            for (int k = 0; k < 3; k++) {
                double a1 = offset + k * (2.0 * Math.PI / 3.0);
                double a2 = offset + ((k + 1) % 3) * (2.0 * Math.PI / 3.0);

                GL11.glColor4f(1.0f, 1.0f, 1.0f, 0.65f);
                GL11.glVertex3d(0.0, 0.005, 0.0);
                GL11.glColor4f(r, g, b, 0.85f);
                GL11.glVertex3d(Math.cos(a1) * starRad, 0.005, Math.sin(a1) * starRad);
                GL11.glVertex3d(Math.cos(a2) * starRad, 0.005, Math.sin(a2) * starRad);
            }
        }
        GL11.glEnd();

        // Inner counter-rotating core
        GL11.glRotated(-time * 50.0, 0.0, 1.0, 0.0);
        float coreRad = rad * 0.38f;
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int deg = 0; deg <= 360; deg += 12) {
            double angle = Math.toRadians(deg);
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);

            GL11.glColor4f(1.0f, 1.0f, 1.0f, 0.90f);
            GL11.glVertex3d(cos * coreRad, 0.01, sin * coreRad);

            GL11.glColor4f(r, g, b, 0.30f);
            GL11.glVertex3d(0.0, 0.01, 0.0);
        }
        GL11.glEnd();

        GL11.glPopMatrix();
    }

    // Helper: Draws a 3D faceted diamond with apex and base
    private static void drawFilledDiamond(float width, float height, Color topColor, Color baseColor) {
        float rTop = topColor.getRed() / 255.0f;
        float gTop = topColor.getGreen() / 255.0f;
        float bTop = topColor.getBlue() / 255.0f;

        float rBase = baseColor.getRed() / 255.0f;
        float gBase = baseColor.getGreen() / 255.0f;
        float bBase = baseColor.getBlue() / 255.0f;

        float halfH = height / 2.0f;

        // Top pyramid
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < 4; i++) {
            double a1 = Math.toRadians(i * 90.0);
            double a2 = Math.toRadians((i + 1) * 90.0);

            GL11.glColor4f(rTop, gTop, bTop, 0.95f);
            GL11.glVertex3d(0.0, halfH, 0.0);

            GL11.glColor4f(rBase, gBase, bBase, 0.90f);
            GL11.glVertex3d(Math.cos(a1) * width, 0.0, Math.sin(a1) * width);
            GL11.glVertex3d(Math.cos(a2) * width, 0.0, Math.sin(a2) * width);
        }
        // Bottom pyramid
        for (int i = 0; i < 4; i++) {
            double a1 = Math.toRadians(i * 90.0);
            double a2 = Math.toRadians((i + 1) * 90.0);

            GL11.glColor4f(rTop, gTop, bTop, 0.95f);
            GL11.glVertex3d(0.0, -halfH, 0.0);

            GL11.glColor4f(rBase, gBase, bBase, 0.90f);
            GL11.glVertex3d(Math.cos(a2) * width, 0.0, Math.sin(a2) * width);
            GL11.glVertex3d(Math.cos(a1) * width, 0.0, Math.sin(a1) * width);
        }
        GL11.glEnd();
    }
}
