package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPostAttack;
import gg.vape.event.impl.EventPostTick;
import gg.vape.event.impl.EventRender2D;
import gg.vape.event.impl.EventRender3D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.larp.LarpGfx;
import gg.vape.module.render.larp.LarpGfx.Cam;
import gg.vape.module.render.larp.LarpGfx.V3;
import gg.vape.module.render.larp.LarpParticles;
import gg.vape.module.render.larp.LarpParticles.Params;
import gg.vape.unmap.ModeSelection;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import java.awt.Color;
import org.lwjgl.opengl.GL11;

/**
 * Ported 1:1 from LarpClient HitFXModule + gd + f1 + e (Heavy polyhedron) + y ($100 curved bill) + cf (screen impact).
 */
public class HitFX extends Mod {
    private final ModeSelection cleanOpt = new ModeSelection("Clean");
    private final ModeSelection energyOpt = new ModeSelection("Energy");
    private final ModeSelection sparkOpt = new ModeSelection("Spark");
    private final ModeSelection petalOpt = new ModeSelection("Petal");
    private final ModeSelection heavyOpt = new ModeSelection("Heavy");
    private final ModeSelection cashOpt = new ModeSelection("Cash");
    private final ModeSelection bloomOpt = new ModeSelection("Bloom");

    private final ModeSelection starType = new ModeSelection("Star");
    private final ModeSelection sparkType = new ModeSelection("Spark");
    private final ModeSelection glowType = new ModeSelection("Glow");
    private final ModeSelection circleType = new ModeSelection("Circle");
    private final ModeSelection triangleType = new ModeSelection("Triangle");
    private final ModeSelection streakType = new ModeSelection("Streak");
    private final ModeSelection texturedType = new ModeSelection("Textured");

    private final ModeValue preset;
    private final BooleanValue screenImpact;
    private final NumberValue ringThickness;
    private final ModeValue particleType;
    private final NumberValue amount;
    private final NumberValue size;
    private final NumberValue lifetime;
    private final NumberValue maximum;
    private final NumberValue distance;
    private final BooleanValue themeColors;
    private final ColorValue color;
    private final ColorValue gradient;
    private final BooleanValue bloom;
    private final BooleanValue particles;
    private final BooleanValue hitRings;
    private final NumberValue ringSize;
    private final NumberValue ringSpeed;
    private final BooleanValue entityHitColor;
    private final BooleanValue hitTrails;
    private final NumberValue ringFade;
    private final NumberValue bloomCount;
    private final NumberValue bloomSize;
    private final NumberValue bloomLifetime;
    private final NumberValue bloomSpread;
    private final NumberValue bloomGravity;
    private final NumberValue bloomFadeSpeed;
    private final BooleanValue bloomColorAnimation;

    private final LarpParticles emitter = new LarpParticles();
    private double lastScreenImpactSec = -100.0;
    private int lastScreenImpactCol = LarpGfx.THEME_A;

    public HitFX() {
        super("HitFX", -16711936, Category.RENDER, "Add particles and rings to hits");

        this.preset = ModeValue.create((Object) this, "Preset", this.cleanOpt,
                this.cleanOpt, this.energyOpt, this.sparkOpt, this.petalOpt, this.heavyOpt, this.cashOpt, this.bloomOpt);
        this.screenImpact = BooleanValue.create(this, "Screen Impact", false, "Brief subtle exposure and edge pulse");
        this.ringThickness = NumberValue.create(this, "Ring Thickness", "#.###", "m", 0.01, 0.045, 0.2, 0.005, "Shockwave width");
        this.particleType = ModeValue.create((Object) this, "Particle Type", this.starType,
                this.starType, this.sparkType, this.glowType, this.circleType, this.triangleType, this.streakType, this.texturedType);
        this.amount = NumberValue.create(this, "Amount", "#", "", 1.0, 18.0, 100.0, 1.0, "Burst density");
        this.size = NumberValue.create(this, "Size", "#.##", "m", 0.02, 0.08, 0.3, 0.01, "World-space particle size");
        this.lifetime = NumberValue.create(this, "Lifetime", "#.##", "s", 0.2, 0.8, 4.0, 0.1, "Seconds");
        this.maximum = NumberValue.create(this, "Maximum", "#", "", 100.0, 1000.0, 2000.0, 100.0, "HitFX particle limit");
        this.distance = NumberValue.create(this, "Distance", "#", "m", 8.0, 64.0, 128.0, 8.0, "Render distance");
        this.themeColors = BooleanValue.create(this, "Theme Colors", true, "Use the current theme palette");
        this.color = ColorValue.create(this, "Color", new Color(0xFF, 0x33, 0x76));
        this.gradient = ColorValue.create(this, "Gradient", new Color(0x32, 0x96, 0xFF));
        this.bloom = BooleanValue.create(this, "Bloom", true, "Submit glow mask");
        this.particles = BooleanValue.create(this, "Particles", true, "Emit particles");
        this.hitRings = BooleanValue.create(this, "Hit Rings", true, "Expanding surface or airborne impact rings");
        this.ringSize = NumberValue.create(this, "Ring Size", "#.##", "m", 0.2, 0.8, 2.0, 0.1, "Final radius");
        this.ringSpeed = NumberValue.create(this, "Ring Speed", "#.##", "x", 0.5, 1.0, 3.0, 0.1, "Expansion multiplier");
        this.entityHitColor = BooleanValue.create(this, "Entity Hit Color", false, "Tint hurt entity models");
        this.hitTrails = BooleanValue.create(this, "Hit Trails", true, "Additional streaks on impact");
        this.ringFade = NumberValue.create(this, "Ring Fade", "#.##", "s", 0.2, 0.7, 3.0, 0.1, "Ring lifetime in seconds");
        this.bloomCount = NumberValue.create(this, "Bloom Count", "#", "", 3.0, 15.0, 30.0, 1.0, "Soft sprites per impact");
        this.bloomSize = NumberValue.create(this, "Bloom Size", "#.##", "m", 0.05, 0.25, 0.5, 0.01, "Full sprite width in blocks");
        this.bloomLifetime = NumberValue.create(this, "Bloom Lifetime", "#.##", "s", 0.5, 1.5, 3.0, 0.1, "Seconds before the sprites expire");
        this.bloomSpread = NumberValue.create(this, "Bloom Spread", "#.##", "", 0.02, 0.08, 0.15, 0.01, "Initial travel in blocks per tick");
        this.bloomGravity = NumberValue.create(this, "Bloom Gravity", "#.###", "", 0.005, 0.015, 0.03, 0.001, "Downward acceleration per tick");
        this.bloomFadeSpeed = NumberValue.create(this, "Bloom Fade Speed", "#.##", "x", 0.3, 1.0, 2.0, 0.1, "Higher values fade faster");
        this.bloomColorAnimation = BooleanValue.create(this, "Bloom Color Animation", false, "Cycle each sprite through rainbow colors");

        this.addValue(
                this.preset, this.particleType, this.themeColors, this.color, this.gradient,
                this.amount, this.size, this.lifetime, this.maximum, this.distance,
                this.bloom, this.particles, this.hitRings, this.ringSize, this.ringSpeed,
                this.ringThickness, this.ringFade, this.hitTrails, this.screenImpact,
                this.entityHitColor, this.bloomCount, this.bloomSize, this.bloomLifetime,
                this.bloomSpread, this.bloomGravity, this.bloomFadeSpeed, this.bloomColorAnimation
        );
    }

    @Override
    public void onEnable() { this.emitter.clear(); }

    @Override
    public void onDisable() { this.emitter.clear(); }

    private static double now() { return System.nanoTime() / 1.0E9; }

    private int startCol() {
        return this.themeColors.getValue() ? LarpGfx.THEME_A : (LarpGfx.argb(this.color.getDisplayColor()) | 0xFF000000);
    }

    private int endCol() {
        return this.themeColors.getValue() ? LarpGfx.THEME_F : (LarpGfx.argb(this.gradient.getDisplayColor()) | 0xFF000000);
    }

    private int cleanShape() {
        String s = this.particleType.getValue().getName();
        if (s.equals("Spark")) return LarpGfx.SH_P;
        if (s.equals("Glow")) return LarpGfx.SH_F;
        if (s.equals("Circle")) return LarpGfx.SH_X;
        if (s.equals("Triangle")) return LarpGfx.SH_S;
        if (s.equals("Streak")) return LarpGfx.SH_E;
        if (s.equals("Textured")) return LarpGfx.SH_G;
        return LarpGfx.SH_L; // Star
    }

    /** HitFXModule.Z: emit a configured layer into LarpParticles. */
    private void emitLayer(V3 pt, V3 impactDir, double targetW, double targetH, double groundY,
                           int shape, int atlas, double count, double sMin, double sMax,
                           double lMin, double lMax, double spd, double grav, double wob, boolean additive) {
        boolean isStreak = shape == LarpGfx.SH_P || shape == LarpGfx.SH_E;
        boolean isGlow = shape == LarpGfx.SH_F;
        int c1 = this.startCol();
        int c2 = this.endCol();

        Params k = new Params();
        k.maxPerSource = this.maximum.getValue().intValue();
        k.range = this.distance.getValue();
        k.source = 1;
        k.atlas = atlas;
        k.bounceGround = shape == LarpGfx.SH_N;
        k.groundY = groundY;
        k.delay = (isGlow || isStreak) ? 0.0 : 0.025;
        k.spawnMode = isGlow ? 1 : 2;
        k.extX = k.extZ = Math.max(0.08, targetW * 0.45);
        k.extY = Math.min(0.4, targetH * 0.22);
        k.velY0 = shape == LarpGfx.SH_M ? 0.65 : (shape == LarpGfx.SH_EE ? 0.35 : 0.15);
        k.color1 = isStreak ? LarpGfx.mix(c1, -1, 0.65) : LarpGfx.withAlpha(c1, isGlow ? 0.52 : 0.92);
        k.color2 = LarpGfx.withAlpha(c2, isGlow ? 0.16 : 0.65);
        if (shape == LarpGfx.SH_M) {
            k.color1 = -1;
            k.color2 = -1;
        }
        k.bloom = this.bloom.getValue() && additive;
        k.xzMul = isStreak ? 0.65 : 1.0;
        double d12 = isStreak ? spd * 0.95 : 0.0;
        k.velX1 = impactDir.x * d12;
        k.velY1 = impactDir.y * d12;
        k.velZ0 = impactDir.z * d12;
        k.shape = shape;
        k.count = (int) Math.round(count);
        k.sizeMin = sMin;
        k.sizeMax = sMax;
        k.lifeMin = lMin;
        k.lifeMax = lMax;
        k.speed = isStreak ? spd * 0.3 : spd;
        k.gravity = grav;
        k.wobble = wob;
        k.additive = additive;
        k.drag = isStreak ? 2.4 : (shape == LarpGfx.SH_EE ? 0.8 : 1.4);
        k.spinRange = shape == LarpGfx.SH_M ? 3.2 : (shape == LarpGfx.SH_EE ? 2.1 : (shape == LarpGfx.SH_N ? 5.0 : 3.0));
        k.alphaCurve = isGlow ? 4 : 3;
        k.sizeCurve = isGlow ? 3 : (isStreak ? 1 : 0);
        this.emitter.emit(pt.x, pt.y, pt.z, k);
    }

    @EventHandler
    public void onPostAttack(EventPostAttack event) {
        Entity target = event.getTarget();
        EntityPlayerSP me = Minecraft.thePlayer();
        if (target == null || target.isNull() || me.isNull()) return;

        double tx = target.getPosX();
        double ty = target.getPosY();
        double tz = target.getPosZ();
        double targetW = 0.6;
        double targetH = Math.max(0.8, target.getEyeHeight() / 0.85);
        V3 hitPt = new V3(tx, ty + targetH * 0.55, tz);
        V3 ringPt = new V3(tx, ty + 0.035, tz);
        V3 impactDir = new V3(tx - me.getPosX(), (ty + targetH * 0.5) - (me.getPosY() + me.getEyeHeight()), tz - me.getPosZ()).norm();

        this.emitter.limit = Math.min(2048, this.maximum.getValue().intValue());
        this.emitter.defaultRange = this.distance.getValue();

        String pName = this.preset.getValue().getName();
        double d6 = this.amount.getValue() / 18.0;
        double d5 = this.size.getValue() / 0.08;
        double d4 = this.lifetime.getValue() / 0.8;
        boolean isHeavy = pName.equals("Heavy");
        boolean isPetal = pName.equals("Petal");
        boolean isEnergy = pName.equals("Energy");
        boolean isSpark = pName.equals("Spark");
        boolean isBloom = pName.equals("Bloom");
        boolean isCash = pName.equals("Cash");
        int atlas = isEnergy ? 3 : 0;

        if (this.particles.getValue()) {
            if (isBloom) {
                Params b = new Params();
                b.maxPerSource = this.maximum.getValue().intValue();
                b.range = this.distance.getValue();
                b.source = 1;
                b.atlas = 1; // bloom.png
                b.spawnMode = 0;
                b.shape = LarpGfx.SH_F;
                b.count = this.bloomCount.getValue().intValue();
                b.sizeMin = b.sizeMax = this.bloomSize.getValue() * 0.5;
                b.lifeMin = b.lifeMax = this.bloomLifetime.getValue();
                b.color1 = b.color2 = this.startCol();
                b.bloom = this.bloom.getValue();
                b.additive = true;
                b.speed = this.bloomSpread.getValue() * 20.0;
                b.xzMul = 1.0;
                b.velY0 = 0.0;
                b.gravity = this.bloomGravity.getValue() * 400.0;
                b.drag = -Math.log(0.98) * 20.0;
                b.wobble = 0.0;
                b.noSwirlMotion = true;
                b.rainbow = !this.themeColors.getValue() && this.bloomColorAnimation.getValue();
                b.alphaCurve = 0;
                b.alphaPow = this.bloomFadeSpeed.getValue();
                b.sizeCurve = 0;
                b.spinMin = Math.toRadians(20.0);
                b.spinRange = Math.toRadians(80.0);
                this.emitter.emit(tx, ty + targetH * 0.5 + 0.1, tz, b);
            } else if (isCash) {
                this.emitLayer(hitPt, impactDir, targetW, targetH, ty,
                        LarpGfx.SH_M, 0, 18.0 * d6, 0.17 * d5, 0.25 * d5, 0.9 * d4, 1.5 * d4, 1.25, 1.15, 0.22, false);
            } else {
                // Soft core glow sprites
                this.emitLayer(hitPt, impactDir, targetW, targetH, ty,
                        LarpGfx.SH_F, atlas, (isEnergy ? 10 : (isSpark || isPetal ? 4 : 6)) * d6,
                        0.065 * d5, 0.13 * d5, 0.3 * d4, 0.6 * d4, 0.35, 0.05, 0.35, true);
                // Fast spark streaks
                this.emitLayer(hitPt, impactDir, targetW, targetH, ty,
                        LarpGfx.SH_P, atlas, (isPetal ? 6 : (isSpark ? 36 : (isHeavy ? 18 : (isEnergy ? 12 : 8)))) * d6,
                        0.018 * d5, 0.04 * d5, 0.28 * d4, 0.55 * d4, isHeavy ? 4.2 : 3.2, 0.8, 0.08, true);
                // Primary accent layer (Petal, Heavy shards, Energy diamonds, Spark streaks, or Clean shape)
                int mainShape = isPetal ? LarpGfx.SH_EE : (isHeavy ? LarpGfx.SH_N : (isEnergy ? LarpGfx.SH_T : (isSpark ? LarpGfx.SH_E : this.cleanShape())));
                double mainCount = (isPetal ? 52 : (isHeavy ? 38 : (isEnergy ? 34 : (isSpark ? 14 : 36)))) * d6;
                double sMin = (isSpark ? 0.025 : (isHeavy ? 0.07 : 0.045)) * d5;
                double sMax = (isSpark ? 0.065 : (isHeavy ? 0.14 : 0.09)) * d5;
                double lMin = (isSpark ? 0.35 : 0.65) * d4;
                double lMax = (isSpark ? 0.7 : 1.2) * d4;
                double spd = isPetal ? 0.65 : (isHeavy ? 1.8 : 1.1);
                double grav = isPetal ? 0.15 : (isHeavy ? 1.5 : 0.45);
                double wob = isPetal ? 0.35 : (isEnergy ? 0.4 : 0.1);
                this.emitLayer(hitPt, impactDir, targetW, targetH, ty,
                        mainShape, atlas, mainCount, sMin, sMax, lMin, lMax, spd, grav, wob, !isHeavy);
            }
        }

        if (this.particles.getValue() && this.hitTrails.getValue() && !isBloom) {
            this.emitLayer(hitPt, impactDir, targetW, targetH, ty,
                    LarpGfx.SH_E, atlas, 6.0 * d6, 0.025 * d5, 0.055 * d5, 0.25 * d4, 0.5 * d4, 3.0, 0.1, 0.0, true);
        }

        if (this.hitRings.getValue()) {
            Params r = new Params();
            r.maxPerSource = this.maximum.getValue().intValue();
            r.range = this.distance.getValue();
            r.source = 1;
            r.atlas = atlas;
            r.color1 = this.startCol();
            r.color2 = this.endCol();
            r.bloom = this.bloom.getValue();
            r.spawnMode = 0;
            r.shape = LarpGfx.SH_D;
            r.count = 1;
            r.lifeMin = r.lifeMax = this.ringFade.getValue();
            r.ringMaxRadius = this.ringSize.getValue() * this.ringSpeed.getValue();
            r.ringThickness = this.ringThickness.getValue();
            r.ringNormal = new V3(0.0, 1.0, 0.0);
            r.additive = true;
            r.alphaCurve = 4;
            this.emitter.emit(ringPt.x, ringPt.y, ringPt.z, r);
            if (isHeavy || isEnergy) {
                r.delay = 0.075;
                r.ringMaxRadius *= 1.25;
                this.emitter.emit(ringPt.x, ringPt.y + 0.005, ringPt.z, r);
            }
        }

        if (this.screenImpact.getValue()) {
            this.lastScreenImpactSec = now();
            this.lastScreenImpactCol = this.startCol();
        }
    }

    @EventHandler
    public void onTick(EventPostTick event) {
        if (Minecraft.thePlayer().isNull() || Minecraft.theWorld().isNull()) {
            this.emitter.clear();
            return;
        }
        this.emitter.tick(1.0);
    }

    @EventHandler
    public void onRender2D(EventRender2D event) {
        if (!this.screenImpact.getValue()) return;
        double d = Math.max(0.0, 1.0 - (now() - this.lastScreenImpactSec) / 0.24);
        d *= d;
        if (d <= 0.001) return;

        int col = LarpGfx.withAlpha(this.lastScreenImpactCol, d * 0.22);
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        LarpGfx.color(col);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(0.0f, 0.0f);
        GL11.glVertex2f(0.0f, (float) event.getDisplayHeight());
        GL11.glVertex2f((float) event.getDisplayWidth(), (float) event.getDisplayHeight());
        GL11.glVertex2f((float) event.getDisplayWidth(), 0.0f);
        GL11.glEnd();
        GL11.glPopAttrib();
        GL11.glPopMatrix();
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        if (this.emitter.size() == 0 || Minecraft.thePlayer().isNull()) return;

        event.getEntityRenderer().B(0.0);
        try {
            float partial = event.getTicks();
            double time = now() % 3600.0;
            Cam cam = LarpGfx.camera();
            LarpGfx.beginWorld();
            try {
                this.emitter.render(cam, partial, time);
            } finally {
                LarpGfx.endWorld();
            }
        } finally {
            event.getEntityRenderer().O(0.0);
        }
    }
}
