package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPostTick;
import gg.vape.event.impl.EventRender3D;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.larp.LarpGfx;
import gg.vape.module.render.larp.LarpGfx.Cam;
import gg.vape.module.render.larp.LarpGfx.V3;
import gg.vape.module.render.larp.LarpGhostEcho;
import gg.vape.module.render.larp.LarpParticles;
import gg.vape.module.render.larp.LarpParticles.Params;
import gg.vape.module.render.larp.LarpTrails;
import gg.vape.module.render.larp.LarpTrails.BodyTrails;
import gg.vape.module.render.larp.LarpTrails.RibbonSet;
import gg.vape.module.render.larp.LarpTrails.RibbonStyle;
import gg.vape.unmap.ModeSelection;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.value.ValueCondition;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.WorldClient;
import java.awt.Color;
import java.util.Collection;
import java.util.Random;

/** LarpClient movement trails adapted to the legacy renderer. */
public class PlayerTrail extends Mod {
    private final ModeSelection ribbonOpt = new ModeSelection("Ribbon");
    private final ModeSelection glowOpt = new ModeSelection("Glow");
    private final ModeSelection cometOpt = new ModeSelection("Comet");
    private final ModeSelection ghostOpt = new ModeSelection("Ghost Echo");
    private final ModeSelection helixOpt = new ModeSelection("Helix");
    private final ModeSelection stardustOpt = new ModeSelection("Stardust");

    private final ModeSelection linearOpt = new ModeSelection("LINEAR");
    private final ModeSelection smoothOpt = new ModeSelection("SMOOTH");
    private final ModeSelection inOutOpt = new ModeSelection("FADE_IN_OUT");
    private final ModeSelection holdOpt = new ModeSelection("HOLD_FADE");
    private final ModeSelection quickOpt = new ModeSelection("QUICK_FADE");

    private final ModeSelection constOpt = new ModeSelection("CONSTANT");
    private final ModeSelection taperTailOpt = new ModeSelection("TAPER_TAIL");
    private final ModeSelection taperBothOpt = new ModeSelection("TAPER_BOTH");
    private final ModeSelection headHeavyOpt = new ModeSelection("HEAD_HEAVY");

    private final ModeValue style, alphaCurve, widthCurve, ghostStyle, ghostFade;
    private final BooleanValue player, entities, projectiles, fullBody, bloom, smoothing, particles;
    private final NumberValue width, lifetime, density, snapshotInterval, ghostLifetime, maximumGhosts, ghostOpacity;
    private final ColorValue color, gradient;

    private final LarpGhostEcho ghosts = new LarpGhostEcho();
    private Object activeWorld;
    private Object activePlayer;
    private final BodyTrails trails = new BodyTrails();
    private final RibbonSet projRibbons = new RibbonSet();
    private final LarpParticles emitter = new LarpParticles();
    private final Random rnd = new Random();

    public PlayerTrail() {
        super("Player Trail", -16711936, Category.RENDER, "Leave fading trails and player copies");
        this.style = ModeValue.create((Object) this, "Style", this.ribbonOpt, this.ribbonOpt, this.glowOpt, this.cometOpt, this.ghostOpt, this.helixOpt, this.stardustOpt);
        this.snapshotInterval = NumberValue.create(this, "Snapshot Interval", "#.#", "s", 0.1, 1.2, 4.0, 0.1, "Seconds between frozen poses");
        this.ghostLifetime = NumberValue.create(this, "Ghost Lifetime", "#.#", "s", 0.3, 2.4, 8.0, 0.1, "Seconds until fully faded");
        this.maximumGhosts = NumberValue.create(this, "Maximum Ghosts", "#", "", 1.0, 6.0, 12.0, 1.0, "Hard snapshot limit");
        this.ghostOpacity = NumberValue.create(this, "Ghost Opacity", "#.##", "", 0.05, 0.45, 0.9, 0.05, "Starting opacity");
        ModeSelection original = new ModeSelection("Original");
        this.ghostStyle = ModeValue.create(this, "Ghost Style", original, original, new ModeSelection("Theme Tint"),
                new ModeSelection("Custom Tint"), new ModeSelection("Hologram"), new ModeSelection("Silhouette"));
        ModeSelection smooth = new ModeSelection("Smooth");
        this.ghostFade = ModeValue.create(this, "Ghost Fade", smooth, smooth, new ModeSelection("Linear"));
        this.alphaCurve = ModeValue.create((Object) this, "Alpha Curve", this.linearOpt, this.linearOpt, this.smoothOpt, this.inOutOpt, this.holdOpt, this.quickOpt);
        this.widthCurve = ModeValue.create((Object) this, "Width Curve", this.taperTailOpt, this.constOpt, this.taperTailOpt, this.taperBothOpt, this.headHeavyOpt);
        this.player = BooleanValue.create(this, "Player", true, "Trail behind yourself");
        this.entities = BooleanValue.create(this, "Entities", false, "Nearby living entities");
        this.projectiles = BooleanValue.create(this, "Projectiles", true, "Arrows and projectiles");
        this.fullBody = BooleanValue.create(this, "Full Body", true, "Span the whole body instead of a low band at the feet");
        this.width = NumberValue.create(this, "Width", "#.##", "m", 0.02, 0.12, 0.6, 0.01, "Strand thickness");
        this.lifetime = NumberValue.create(this, "Lifetime", "#.#", "s", 0.2, 1.2, 5.0, 0.1, "Seconds");
        this.bloom = BooleanValue.create(this, "Bloom", true, "Submit glow mask");
        this.smoothing = BooleanValue.create(this, "Smoothing", true, "Smooth trail curves");
        this.color = ColorValue.create(this, "Color", new Color(0xFF, 0x33, 0x76));
        this.gradient = ColorValue.create(this, "Gradient", new Color(0x32, 0x96, 0xFF));
        this.particles = BooleanValue.create(this, "Trail Particles", true, "Style particles shed from the whole body while moving");
        this.density = NumberValue.create(this, "Particle Density", "#.##", "x", 0.25, 1.0, 3.0, 0.05, "Particles per block travelled");
        this.addValue(this.style, this.alphaCurve, this.widthCurve, this.player, this.entities, this.projectiles, this.fullBody, this.width, this.lifetime,
                this.bloom, this.smoothing, this.color, this.gradient, this.particles, this.density,
                this.snapshotInterval, this.ghostLifetime, this.maximumGhosts, this.ghostOpacity, this.ghostStyle, this.ghostFade);
        this.style.whenEqualTo(this.ghostOpt).applyTo(this.snapshotInterval, this.ghostLifetime,
                this.maximumGhosts, this.ghostOpacity, this.ghostStyle, this.ghostFade);
        this.style.whenNotEqualTo(this.ghostOpt).applyTo(this.alphaCurve, this.player, this.entities,
                this.projectiles, this.fullBody, this.width, this.lifetime, this.smoothing, this.gradient);
        new ValueCondition().require(this.style, mode -> !mode.equals(this.ghostOpt)
                && !mode.equals(this.cometOpt) && !mode.equals(this.stardustOpt)).applyTo(this.widthCurve);
        this.particles.whenEqualTo(true).applyTo(this.density);
        new ValueCondition().require(this.style, mode -> !mode.equals(this.ghostOpt)
                || (!"Original".equals(this.ghostStyle.getValue().getName())
                        && !"Theme Tint".equals(this.ghostStyle.getValue().getName())))
                .applyTo(this.color);
        this.style.addChangeListener(value -> this.clearAll());
        this.emitter.defaultRange = 64.0;
    }

    @Override
    public void onEnable() { this.clearAll(); }

    @Override
    public void onDisable() { this.clearAll(); }

    private void clearAll() {
        this.ghosts.clear();
        this.trails.clear();
        this.projRibbons.clear();
        this.emitter.clear();
        this.activeWorld = null;
        this.activePlayer = null;
    }

    private int styleIndex() {
        String s = this.style.getValue().getName();
        if (s.equals("Glow")) return LarpTrails.GLOW;
        if (s.equals("Comet")) return LarpTrails.COMET;
        if (s.equals("Helix")) return LarpTrails.HELIX;
        if (s.equals("Stardust")) return LarpTrails.STARDUST;
        return LarpTrails.RIBBON;
    }

    private static int indexOf(String v, String... all) {
        for (int i = 0; i < all.length; i++) if (all[i].equals(v)) return i;
        return 0;
    }

    @EventHandler
    public void onTick(EventPostTick event) {
        EntityPlayerSP me = Minecraft.thePlayer();
        WorldClient world = Minecraft.theWorld();
        if (me.isNull() || world.isNull() || me.isDead()) {
            this.clearAll();
            return;
        }
        if (this.activeWorld != world.getObject() || this.activePlayer != me.getObject()) {
            this.clearAll();
            this.activeWorld = world.getObject();
            this.activePlayer = me.getObject();
        }
        if (this.style.getValue().equals(this.ghostOpt)) {
            this.ghosts.interval = this.snapshotInterval.getValue();
            this.ghosts.lifetime = this.ghostLifetime.getValue();
            this.ghosts.maxGhosts = this.maximumGhosts.getValue().intValue();
            this.ghosts.opacity = this.ghostOpacity.getValue();
            this.ghosts.style = this.ghostStyle.getValue().getName();
            this.ghosts.fade = this.ghostFade.getValue().getName();
            this.ghosts.bloom = this.bloom.getValue();
            this.ghosts.color = LarpGfx.argb(this.color.getDisplayColor());
            this.ghosts.tick();
            this.emitter.tick(1.0);
            if (this.particles.getValue()) {
                this.trails.headColor = LarpGfx.argb(this.color.getDisplayColor()) | 0xFF000000;
                this.trails.tailColor = LarpGfx.argb(this.gradient.getDisplayColor()) | 0xFF000000;
                this.shed(me, new V3(me.getPosX(), me.getPosY(), me.getPosZ()), me.isSneaking() ? 1.65 : 1.8, 0.6, 1.0);
            }
            return;
        }

        int st = this.styleIndex();
        int curveW = st == LarpTrails.COMET ? 3 : (st == LarpTrails.STARDUST ? 1 : indexOf(this.widthCurve.getValue().getName(),
                "CONSTANT", "TAPER_TAIL", "TAPER_BOTH", "HEAD_HEAVY"));
        this.trails.style = st;
        this.trails.alphaCurve = indexOf(this.alphaCurve.getValue().getName(), "LINEAR", "SMOOTH", "FADE_IN_OUT", "HOLD_FADE", "QUICK_FADE");
        this.trails.widthCurve = curveW;
        this.trails.width = this.width.getValue();
        this.trails.lifetime = this.lifetime.getValue();
        this.trails.glow = this.bloom.getValue();
        this.trails.smoothing = this.smoothing.getValue();
        this.trails.headColor = LarpGfx.argb(this.color.getDisplayColor()) | 0xFF000000;
        this.trails.tailColor = LarpGfx.argb(this.gradient.getDisplayColor()) | 0xFF000000;

        this.trails.tick();
        this.projRibbons.shimmer = st != LarpTrails.RIBBON;
        this.projRibbons.def = new RibbonStyle(this.trails.lifetime, this.trails.width, this.trails.headColor, this.trails.tailColor,
                this.trails.glow, this.trails.smoothing, st != LarpTrails.RIBBON, curveW, this.trails.alphaCurve);
        this.projRibbons.tick();
        this.emitter.tick(1.0);

        if (this.player.getValue()) this.follow(me, 1.0, true);

        if (this.entities.getValue() || this.projectiles.getValue()) {
            int nEnt = 0, nProj = 0;
            Collection<?> loaded = world.z();
            for (Object o : loaded) {
                if (o == null) continue;
                Entity e = new Entity(o);
                if (e.equals(me)) continue;
                double dx = e.getPosX() - me.getPosX(), dy = e.getPosY() - me.getPosY(), dz = e.getPosZ() - me.getPosZ();
                if (dx * dx + dy * dy + dz * dz > 2304.0) continue;
                if (this.entities.getValue() && e.isEntityLivingBase() && nEnt < 15) {
                    this.follow(e, 0.35, false);
                    nEnt++;
                    continue;
                }
                if (this.projectiles.getValue() && nProj < 31 && (e.isInstance(MappedClasses.lv) || e.isInstance(MappedClasses.uv) || e.isInstance(MappedClasses.F))) {
                    this.projRibbons.add(e.getEntityId(), new V3(e.getPosX(), e.getPosY() + 0.15, e.getPosZ()));
                    nProj++;
                }
            }
        }
    }

    private void follow(Entity e, double factor, boolean self) {
        double h = this.fullBody.getValue() ? (e.isSneaking() ? 1.65 : (self ? 1.8 : Math.max(0.6, e.getEyeHeight() / 0.9))) : 0.3;
        double w = 0.6;
        V3 pos = new V3(e.getPosX(), e.getPosY(), e.getPosZ());
        this.trails.feed(e.getEntityId(), pos, h, w);
        if (this.particles.getValue()) this.shed(e, pos, h, w, factor);
    }

    // PlayerTrailModule.a / q / D
    private void shed(Entity e, V3 pos, double height, double width, double factor) {
        V3 prev = new V3(e.getPrevPosX(), e.getPrevPosY(), e.getPrevPosZ());
        double dist = pos.dist(prev);
        if (dist > 4.0) { prev = pos; dist = 0.0; }
        int st = this.styleIndex();
        double per;
        switch (st) {
            case LarpTrails.GLOW: per = 8.0; break;
            case LarpTrails.STARDUST: per = 12.0; break;
            case LarpTrails.COMET: per = 9.0; break;
            case LarpTrails.HELIX: per = 6.0; break;
            default: per = 4.0;
        }
        double extra = st == LarpTrails.STARDUST ? 0.12 : 0.0;
        double d7 = (per * dist + extra) * this.density.getValue() * factor;
        int count = (int) d7 + (rnd.nextDouble() < d7 - (double) (int) d7 ? 1 : 0);
        if (count == 0) return;

        Params p = this.params(st, height);
        p.extX = p.extZ = 0.6 * 1.15;
        double vm = st == LarpTrails.COMET ? 7.0 : (st == LarpTrails.STARDUST ? 1.2 : 3.0);
        p.velX1 = (prev.x - pos.x) * vm;
        p.velZ0 = (prev.z - pos.z) * vm;
        double off = st == LarpTrails.COMET ? 0.55 : 0.5;
        for (int i = 0; i < Math.min(count, 24); i++) {
            p.shape = this.pickShape(st, rnd.nextDouble());
            V3 at = prev.lerp(pos, rnd.nextDouble()).add(0.0, height * off, 0.0);
            this.emitter.emit(at.x, at.y, at.z, p);
        }
    }

    private int pickShape(int st, double r) {
        if (this.style.getValue().equals(this.ghostOpt)) return r < 0.6 ? LarpGfx.SH_T : LarpGfx.SH_F;
        switch (st) {
            case LarpTrails.GLOW: return r < 0.72 ? LarpGfx.SH_F : LarpGfx.SH_P;
            case LarpTrails.STARDUST: return r < 0.5 ? LarpGfx.SH_L : (r < 0.75 ? LarpGfx.SH_T : LarpGfx.SH_F);
            case LarpTrails.COMET: return r < 0.6 ? LarpGfx.SH_E : (r < 0.85 ? LarpGfx.SH_P : LarpGfx.SH_L);
            case LarpTrails.HELIX: return r < 0.5 ? LarpGfx.SH_T : LarpGfx.SH_F;
            default: return r < 0.7 ? LarpGfx.SH_X : LarpGfx.SH_F;
        }
    }

    private Params params(int st, double height) {
        int n = this.trails.headColor, n2 = this.trails.tailColor;
        Params t = new Params();
        t.maxPerSource = 3 * 0 + (int) Math.round(140.0 + 260.0 * this.density.getValue());
        t.source = 3;
        t.count = 1;
        t.spawnMode = 3;
        t.extY = height;
        t.additive = true;
        t.bloom = this.bloom.getValue();
        t.color1 = LarpGfx.mulAlpha(n, 0.9);
        t.color2 = LarpGfx.mulAlpha(n2, 0.25);
        t.swirl = 0.0;
        t.xzMul = 1.0;
        t.velX0 = 0.0; t.velY1 = 0.0;
        t.spinRange = 3.0;
        switch (st) {
            case LarpTrails.HELIX:
                t.sizeMin = 0.02; t.sizeMax = 0.045; t.lifeMin = 0.5; t.lifeMax = 0.9; t.speed = 0.45; t.velY0 = 0.05;
                t.gravity = -0.05; t.drag = 1.4; t.wobble = 0.15; t.swirl = 3.2; t.xzMul = 1.2; t.alphaCurve = 2; t.sizeCurve = 3;
                break;
            case LarpTrails.COMET:
                t.extY = height * 0.5;
                t.sizeMin = 0.018; t.sizeMax = 0.038; t.lifeMin = 0.25; t.lifeMax = 0.55; t.speed = 0.9; t.velY0 = 0.2;
                t.gravity = 0.7; t.drag = 1.8; t.wobble = 0.1; t.alphaCurve = 4; t.sizeCurve = 1;
                t.color2 = LarpGfx.mulAlpha(LarpGfx.mix(n, n2, 0.6), 0.3);
                break;
            case LarpTrails.GLOW:
                t.sizeMin = 0.025; t.sizeMax = 0.06; t.lifeMin = 0.45; t.lifeMax = 0.95; t.speed = 0.18; t.velY0 = 0.45;
                t.gravity = -0.35; t.drag = 1.6; t.wobble = 0.4; t.alphaCurve = 2; t.sizeCurve = 1;
                break;
            case LarpTrails.STARDUST:
                t.sizeMin = 0.016; t.sizeMax = 0.05; t.lifeMin = 0.8; t.lifeMax = 1.7; t.speed = 0.06; t.velY0 = 0.02;
                t.gravity = -0.03; t.drag = 2.5; t.wobble = 0.15; t.spinRange = 1.2; t.alphaCurve = 3; t.sizeCurve = 4;
                t.color1 = LarpGfx.mulAlpha(LarpGfx.mix(n, -1, 0.35), 0.95);
                t.color2 = LarpGfx.mulAlpha(n2, 0.35);
                break;
            default:
                t.sizeMin = 0.02; t.sizeMax = 0.045; t.lifeMin = 0.55; t.lifeMax = 1.0; t.speed = 0.06; t.velY0 = 0.08;
                t.gravity = -0.04; t.drag = 2.0; t.wobble = 0.25; t.alphaCurve = 2; t.sizeCurve = 1;
        }
        return t;
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        if (Minecraft.thePlayer().isNull() || Minecraft.theWorld().isNull()) return;
        if (!this.style.getValue().equals(this.ghostOpt) && this.trails.isEmpty()
                && this.projRibbons.isEmpty() && this.emitter.size() == 0) return;

        event.getEntityRenderer().B(0.0);
        try {
            float partial = event.getTicks();
            double time = System.nanoTime() / 1.0E9 % 3600.0;
            Cam cam = LarpGfx.camera();
            LarpGfx.beginWorld();
            try {
                if (this.style.getValue().equals(this.ghostOpt)) {
                    this.ghosts.render(cam, partial, time);
                } else {
                    this.trails.render(cam, partial, time);
                    this.projRibbons.render(cam, partial, time);
                }
                this.emitter.render(cam, partial, time);
            } finally {
                LarpGfx.endWorld();
            }
        } finally {
            event.getEntityRenderer().O(0.0);
        }
    }
}
