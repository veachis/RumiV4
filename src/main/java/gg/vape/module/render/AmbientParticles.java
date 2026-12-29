package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPostTick;
import gg.vape.event.impl.EventRender3D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.larp.LarpGfx;
import gg.vape.module.render.larp.LarpGfx.Cam;
import gg.vape.module.render.larp.LarpGfx.V3;
import gg.vape.module.render.larp.LarpParticles;
import gg.vape.module.render.larp.LarpParticles.Params;
import gg.vape.module.render.larp.LarpTrails.RibbonSet;
import gg.vape.module.render.larp.LarpTrails.RibbonStyle;
import gg.vape.unmap.ModeSelection;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import java.awt.Color;
import java.util.Arrays;
import java.util.Random;

/** Ported 1:1 from LarpClient AmbientParticlesModule + wx engine: flying sparkles and ribbon comets around you. */
public class AmbientParticles extends Mod {
    private final ModeSelection bothOpt = new ModeSelection("Both");
    private final ModeSelection sparklesOpt = new ModeSelection("Sparkles");
    private final ModeSelection cometsOpt = new ModeSelection("Comets");

    private final ModeValue style;
    private final NumberValue radius, height, density, lifetime, speed, vTravel, sTravel, period, maximum, size;
    private final NumberValue cometCount, trailLength, trailWidth, opacity;
    private final BooleanValue themeColors, bloom;
    private final ColorValue color, tailColor;

    // wx state
    private final LarpParticles emitter = new LarpParticles();
    private final RibbonSet ribbons = new RibbonSet();
    private final Random rnd = new Random();
    private final V3[] cur = new V3[32], base = new V3[32], dir = new V3[32], prev = new V3[32];
    private final double[] age = new double[32], phase = new double[32], alpha = new double[32];
    private final int[] ticks = new int[32];
    private V3 lastCenter;
    private double carry;
    private int tickCounter;
    private double cfgRadius, cfgHeight, cfgV, cfgS, cfgP;
    private int cfgComets, cfgMax;
    private boolean cfgSparkles, cfgCometsOn;
    private float partialSeen;

    public AmbientParticles() {
        super("Ambient Particles", -16711936, Category.RENDER, "Add sparkles and comets around you");
        this.style = ModeValue.create((Object) this, "Style", this.bothOpt, this.bothOpt, this.sparklesOpt, this.cometsOpt);
        this.radius = NumberValue.create(this, "Radius", "#", "m", 4.0, 12.0, 32.0, 1.0, "Spawn region in blocks");
        this.height = NumberValue.create(this, "Height", "#", "m", 2.0, 10.0, 24.0, 1.0, "Spawn region height in blocks");
        this.density = NumberValue.create(this, "Density", "#", "/s", 0.0, 160.0, 512.0, 1.0, "Sparkles per second; fills the region on enable");
        this.lifetime = NumberValue.create(this, "Lifetime", "#.##", "s", 1.0, 5.0, 8.0, 0.25, "Sparkle lifetime in seconds");
        this.speed = NumberValue.create(this, "Speed", "#.#", "x", 0.0, 1.5, 6.0, 0.1, "Motion multiplier; zero freezes flight");
        this.vTravel = NumberValue.create(this, "Vertical Travel", "#.##", "m", 0.0, 3.0, 8.0, 0.25, "Peak-to-peak rise and fall in blocks");
        this.sTravel = NumberValue.create(this, "Sideways Travel", "#.##", "m", 0.0, 2.5, 8.0, 0.25, "Peak-to-peak sideways motion in blocks");
        this.period = NumberValue.create(this, "Motion Period", "#.##", "s", 1.0, 5.0, 12.0, 0.25, "Seconds per rise and fall at Speed 1");
        this.maximum = NumberValue.create(this, "Maximum Particles", "#", "", 128.0, 1536.0, 2048.0, 64.0, "Hard ambient sprite limit, independent of combat");
        this.size = NumberValue.create(this, "Size", "#.###", "m", 0.015, 0.05, 0.15, 0.005, "Sparkle radius in blocks");
        this.cometCount = NumberValue.create(this, "Comet Count", "#", "", 0.0, 12.0, 32.0, 1.0, "Maximum simultaneous flying comets");
        this.trailLength = NumberValue.create(this, "Trail Length", "#.##", "s", 0.2, 0.8, 2.0, 0.1, "Comet history in seconds");
        this.trailWidth = NumberValue.create(this, "Trail Width", "#.###", "m", 0.01, 0.025, 0.08, 0.005, "Comet ribbon width in blocks");
        this.themeColors = BooleanValue.create(this, "Theme Colors", true, "Use the current theme palette");
        this.color = ColorValue.create(this, "Color", new Color(0xE8, 0xD9, 0xFF));
        this.tailColor = ColorValue.create(this, "Tail Color", new Color(0x98, 0x54, 0xEA));
        this.opacity = NumberValue.create(this, "Opacity", "#.##", "", 0.1, 0.7, 1.0, 0.05, "Ambient effect strength");
        this.bloom = BooleanValue.create(this, "Bloom", true, "Shared world glow");
        this.addValue(this.style, this.radius, this.height, this.density, this.lifetime, this.speed, this.vTravel, this.sTravel,
                this.period, this.maximum, this.size, this.cometCount, this.trailLength, this.trailWidth, this.themeColors,
                this.color, this.tailColor, this.opacity, this.bloom);
        this.ribbons.shimmer = true;
    }

    @Override
    public void onEnable() { this.reset(); }

    @Override
    public void onDisable() { this.reset(); }

    private void reset() {
        this.emitter.clear();
        this.ribbons.clear();
        Arrays.fill(this.cur, null);
        Arrays.fill(this.base, null);
        Arrays.fill(this.dir, null);
        Arrays.fill(this.prev, null);
        Arrays.fill(this.age, 0.0);
        Arrays.fill(this.phase, 0.0);
        Arrays.fill(this.alpha, 0.0);
        Arrays.fill(this.ticks, 0);
        this.carry = 0.0;
        this.tickCounter = 0;
        this.lastCenter = null;
    }

    private static double envelope(double ageSec, double travel, V3 b, V3 c, double rad, double hgt) {
        double h = Math.hypot(b.x - c.x, b.z - c.z);
        double v = Math.abs(b.y - c.y);
        return LarpGfx.smooth(ageSec / 0.15) * LarpGfx.smooth((12.0 - travel) / 0.35)
                * LarpGfx.smooth((rad * 1.4 - h) / (rad * 0.15)) * LarpGfx.smooth((hgt * 0.7 - v) / (hgt * 0.1));
    }

    private V3 randomPoint(V3 c, double rad, double hgt) {
        double a = rnd.nextDouble() * Math.PI * 2.0;
        double d = Math.sqrt(0.04 + rnd.nextDouble() * 0.96) * rad;
        return c.add(Math.cos(a) * d, (rnd.nextDouble() - 0.5) * hgt, Math.sin(a) * d);
    }

    @EventHandler
    public void onTick(EventPostTick event) {
        EntityPlayerSP p = Minecraft.thePlayer();
        if (p.isNull() || Minecraft.theWorld().isNull()) return;

        String st = this.style.getValue().getName();
        boolean sparkles = !st.equals("Comets");
        boolean comets = !st.equals("Sparkles");
        double rad = this.radius.getValue(), hgt = this.height.getValue();
        double vT = this.vTravel.getValue(), sT = this.sTravel.getValue(), per = this.period.getValue();
        double spd = this.speed.getValue(), op = this.opacity.getValue();
        int cometN = comets ? (int) LarpGfx.clamp(this.cometCount.getValue().intValue(), 0, 32) : 0;
        int maxP = this.maximum.getValue().intValue();
        int headCol = this.themeColors.getValue() ? LarpGfx.THEME_A : LarpGfx.argb(this.color.getDisplayColor());
        int tailCol = this.themeColors.getValue() ? LarpGfx.THEME_F : LarpGfx.argb(this.tailColor.getDisplayColor());
        double sz = this.size.getValue();
        boolean bl = this.bloom.getValue();

        V3 c = new V3(p.getPosX(), p.getPosY() + p.getEyeHeight(), p.getPosZ());

        if (this.lastCenter != null && (c.distSq(this.lastCenter) > 4096.0 || this.cfgSparkles != sparkles || this.cfgCometsOn != comets
                || this.cfgRadius != rad || this.cfgHeight != hgt || this.cfgComets != cometN || this.cfgMax != maxP
                || this.cfgV != vT || this.cfgS != sT || this.cfgP != per)) {
            this.reset();
        }
        boolean first = this.lastCenter == null;
        this.lastCenter = c;
        this.cfgSparkles = sparkles; this.cfgCometsOn = comets; this.cfgRadius = rad; this.cfgHeight = hgt;
        this.cfgComets = cometN; this.cfgMax = maxP; this.cfgV = vT; this.cfgS = sT; this.cfgP = per;
        this.tickCounter++;

        int limit = (int) LarpGfx.clamp(maxP, 128, 2048) - cometN;
        this.emitter.limit = limit;
        this.emitter.tick(spd);
        this.ribbons.tick();

        Params m = new Params();
        m.source = 4;
        m.velY0 = 0.0; m.drag = 0.0; m.gravity = 0.0; m.wobble = 0.0; m.speed = 0.0;
        m.color1 = LarpGfx.withAlpha(headCol, op);
        m.color2 = LarpGfx.withAlpha(tailCol, op * 0.35);
        m.bloom = bl;
        m.range = rad * 2.0 + hgt + 8.0;
        m.maxPerSource = 2048;

        if (sparkles) {
            int room = limit - cometN * 3;
            m.maxPerSource = 2048;
            this.carry += this.density.getValue() * 0.05;
            int spawn = (int) this.carry + (first ? (int) Math.min((double) room, this.density.getValue() * this.lifetime.getValue() * 0.825) : 0);
            this.carry -= (double) (int) this.carry;
            double life = this.lifetime.getValue();
            m.lifeMin = life * 0.65; m.lifeMax = life;
            m.sizeMin = sz * 0.6; m.sizeMax = sz;
            m.alphaCurve = 2; m.sizeCurve = 4;
            m.velX0 = 0.0; m.speed = 0.0;
            m.travelV = vT * 0.5; m.travelS = sT * 0.5; m.period = per;
            m.count = 1;
            int canSpawn = Math.max(0, room - this.emitter.size());
            for (int i = 0; i < Math.min(canSpawn, spawn); i++) {
                m.shape = (this.tickCounter + i) % 3 == 0 ? LarpGfx.SH_L : LarpGfx.SH_F;
                V3 pt = this.randomPoint(c, rad, hgt);
                this.emitter.emit(pt.x, pt.y, pt.z, m);
            }
        }

        double trailLen = this.trailLength.getValue(), trailW = this.trailWidth.getValue();
        for (int n = 0; n < 32; n++) {
            if (n >= cometN) {
                this.prev[n] = null; this.base[n] = null; this.cur[n] = null;
                this.ribbons.remove(n);
                continue;
            }
            if (this.cur[n] == null || Math.hypot(this.base[n].x - c.x, this.base[n].z - c.z) > rad * 1.4
                    || Math.abs(this.base[n].y - c.y) > hgt * 0.7 || this.age[n] > 12.0) {
                this.ribbons.remove(n);
                this.base[n] = this.randomPoint(c, rad, hgt);
                double a = rnd.nextDouble() * Math.PI * 2.0;
                this.dir[n] = new V3(Math.cos(a), (rnd.nextDouble() - 0.5) * 0.4, Math.sin(a));
                this.age[n] = 0.0;
                this.ticks[n] = 0;
                this.prev[n] = null;
                this.phase[n] = rnd.nextDouble() * Math.PI * 2.0;
            } else {
                this.prev[n] = this.cur[n];
            }
            this.ticks[n]++;
            if (spd > 0.0) this.age[n] += 0.05;
            this.phase[n] += 0.05 * spd * Math.PI * 2.0 / per;
            this.base[n] = this.base[n].add(this.dir[n].mul(spd * 0.01));
            double ph = this.phase[n];
            this.cur[n] = this.base[n].add(Math.sin(ph * 0.83) * sT * 0.5, Math.sin(ph) * vT * 0.5, Math.cos(ph * 0.67) * sT * 0.5);
            double env = this.alpha[n] = envelope((double) this.ticks[n] * 0.05, this.age[n], this.base[n], c, rad, hgt);

            RibbonStyle rs = new RibbonStyle(trailLen, trailW, LarpGfx.withAlpha(headCol, op * env), LarpGfx.withAlpha(tailCol, op * 0.3 * env),
                    bl, true, true, 3, 0);
            this.ribbons.add(n, this.cur[n], rs);

            Params h = new Params();
            h.source = 4;
            h.shape = LarpGfx.SH_F;
            h.maxPerSource = 2048;
            h.count = 1;
            h.lifeMin = h.lifeMax = 0.15;
            h.sizeMin = h.sizeMax = sz * 1.6;
            h.alphaCurve = 0; h.sizeCurve = 1;
            h.color1 = LarpGfx.withAlpha(headCol, op * env);
            h.color2 = LarpGfx.withAlpha(tailCol, op * 0.35 * env);
            h.velY0 = 0.0; h.speed = 0.0; h.wobble = 0.0; h.travelS = 0.0; h.travelV = 0.0;
            h.bloom = bl;
            h.range = rad * 2.0 + hgt + 8.0;
            this.emitter.emit(this.cur[n].x, this.cur[n].y, this.cur[n].z, h);
        }
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        if (Minecraft.thePlayer().isNull()) return;
        if (this.emitter.size() == 0 && this.ribbons.isEmpty()) return;

        event.getEntityRenderer().B(0.0);
        try {
            float partial = event.getTicks();
            double time = System.nanoTime() / 1.0E9 % 3600.0;
            Cam cam = LarpGfx.camera();
            LarpGfx.beginWorld();
            try {
                this.emitter.defaultRange = 64.0;
                this.emitter.render(cam, partial, time);
                this.ribbons.render(cam, partial, time);

                if (this.bloom.getValue() && this.cfgCometsOn) {
                    int headCol = this.themeColors.getValue() ? LarpGfx.THEME_A : LarpGfx.argb(this.color.getDisplayColor());
                    double op = this.opacity.getValue();
                    double sz = this.size.getValue() * 0.65;
                    LarpGfx.spriteBegin(0, true);
                    for (int n = 0; n < 32; n++) {
                        if (this.cur[n] == null) continue;
                        V3 pos = this.prev[n] == null ? this.cur[n] : this.prev[n].lerp(this.cur[n], partial);
                        int col = LarpGfx.withAlpha(headCol, op * this.alpha[n]);
                        col = LarpGfx.mix(col, (col & 0xFF000000) | 0xFFFFFF, 0.7);
                        if ((col >>> 24) == 0) continue;
                        LarpGfx.sprite(cam, pos.x, pos.y, pos.z, sz, 0.0, col, LarpGfx.SH_X, 0, 0, 0);
                    }
                    LarpGfx.spriteEnd();
                }
            } finally {
                LarpGfx.endWorld();
            }
        } finally {
            event.getEntityRenderer().O(0.0);
        }
    }
}
