package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPostTick;
import gg.vape.event.impl.EventRender3D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.larp.JumpRing;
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
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Ported from LarpClient JumpFXModule + fc (jump/land detector) + ft (mode tables) + uq (outline pulse) +
 * shaders/jump/jumpring.fsh (all seven circle styles, evaluated on the CPU, see JumpRing).
 */
public class JumpFX extends Mod {
    private static final String[] RING = {"Ripple", "Shockwave", "Rune", "Bloom", "Corona", "Vortex", "Spectrum"};
    private static final String[] PART = {"Cloud", "End Rod", "Crit", "Flame", "Soul Flame", "Happy Villager"};

    private final ModeSelection starOpt = new ModeSelection("Star of David");
    private final ModeSelection[] ringOpts = new ModeSelection[RING.length];
    private final ModeSelection[] partOpts = new ModeSelection[PART.length];
    private final ModeSelection jumpOpt = new ModeSelection("Jump");
    private final ModeSelection landOpt = new ModeSelection("Land");
    private final ModeSelection bothOpt = new ModeSelection("Both");
    private final ModeSelection themeOpt = new ModeSelection("Theme");
    private final ModeSelection whiteOpt = new ModeSelection("White");
    private final ModeSelection customOpt = new ModeSelection("Custom");

    private final ModeValue mode, trigger, colorTheme;
    private final NumberValue maxRadius, pulseDuration, thickness, opacity, glow, circleSize, circleDuration, pRadius, points;
    private final ColorValue color, circleColor, circleColor2;
    private final BooleanValue throughWalls;

    private static final class Pulse {
        V3 src; double born, seed;
    }

    private final List<Pulse> pulses = new ArrayList<Pulse>(6);
    private final LarpParticles emitter = new LarpParticles();
    private final Random rnd = new Random();

    // fc state
    private V3 lastPos;
    private boolean wasGrounded, movedInAir;
    private V3 groundPos;

    public JumpFX() {
        super("JumpFX", -16711936, Category.RENDER, "Show glowing effects on jumps and landings");
        ModeSelection[] all = new ModeSelection[1 + RING.length + PART.length];
        all[0] = this.starOpt;
        for (int i = 0; i < RING.length; i++) { this.ringOpts[i] = new ModeSelection(RING[i]); all[1 + i] = this.ringOpts[i]; }
        for (int i = 0; i < PART.length; i++) { this.partOpts[i] = new ModeSelection(PART[i]); all[1 + RING.length + i] = this.partOpts[i]; }
        this.mode = ModeValue.create((Object) this, "Mode", this.starOpt, all);
        this.trigger = ModeValue.create((Object) this, "Trigger", this.landOpt, this.jumpOpt, this.landOpt, this.bothOpt);
        this.maxRadius = NumberValue.create(this, "Maximum Radius", "#.##", "m", 1.0, 1.0, 8.0, 0.25, "Blocks");
        this.pulseDuration = NumberValue.create(this, "Pulse Duration", "#.##", "s", 0.3, 1.0, 3.0, 0.05, "Seconds");
        this.thickness = NumberValue.create(this, "Outline Thickness", "#.###", "m", 0.005, 0.04, 0.08, 0.005, "World-space stroke width");
        this.colorTheme = ModeValue.create((Object) this, "Color Theme", this.customOpt, this.themeOpt, this.whiteOpt, this.customOpt);
        this.color = ColorValue.create(this, "Color", new Color(0x18, 0x00, 0xFF));
        this.opacity = NumberValue.create(this, "Opacity", "#.##", "", 0.05, 0.35, 1.0, 0.05, "Outline opacity");
        this.glow = NumberValue.create(this, "Glow Intensity", "#.##", "", 0.0, 2.0, 2.0, 0.05, "Soft strokes and bloom");
        this.circleColor = ColorValue.create(this, "Circle Colour", new Color(0x6F, 0xC3, 0xFF));
        this.circleColor2 = ColorValue.create(this, "Circle Colour 2", new Color(0xC7, 0x7D, 0xFF));
        this.circleSize = NumberValue.create(this, "Circle Size", "#.#", "m", 0.5, 1.6, 6.0, 0.1, "Circle scale in blocks");
        this.circleDuration = NumberValue.create(this, "Circle Duration", "#.#", "s", 0.2, 0.9, 3.0, 0.1, "Seconds");
        this.throughWalls = BooleanValue.create(this, "Circle Through Walls", false, "Show circles through terrain");
        this.pRadius = NumberValue.create(this, "Radius", "#.#", "m", 0.1, 0.6, 3.0, 0.1, "Particle ring radius in blocks");
        this.points = NumberValue.create(this, "Points", "#", "", 4.0, 16.0, 64.0, 1.0, "Particles per jump or landing");
        this.addValue(this.mode, this.trigger, this.maxRadius, this.pulseDuration, this.thickness, this.colorTheme, this.color, this.opacity,
                this.glow, this.circleColor, this.circleColor2, this.circleSize, this.circleDuration, this.throughWalls, this.pRadius, this.points);
        this.emitter.defaultRange = 64.0;
    }

    @Override
    public void onEnable() { this.reset(); }

    @Override
    public void onDisable() { this.reset(); }

    private void reset() {
        this.pulses.clear();
        this.emitter.clear();
        this.lastPos = null;
        this.wasGrounded = false;
        this.movedInAir = false;
        this.groundPos = null;
    }

    private static double now() { return System.nanoTime() / 1.0E9; }

    private int ringIndex() {
        String m = this.mode.getValue().getName();
        for (int i = 0; i < RING.length; i++) if (RING[i].equals(m)) return i;
        return -1;
    }

    // ---------------------------------------------------------------- fc.r
    @EventHandler
    public void onTick(EventPostTick event) {
        EntityPlayerSP p = Minecraft.thePlayer();
        if (p.isNull() || Minecraft.theWorld().isNull()) { this.reset(); return; }

        double t = now();
        Iterator<Pulse> it = this.pulses.iterator();
        double life = this.ringIndex() >= 0 ? this.circleDuration.getValue() : this.pulseDuration.getValue();
        while (it.hasNext()) if (t - it.next().born >= life) it.remove();
        this.emitter.tick(1.0);

        V3 pos = new V3(p.getPosX(), p.getPosY(), p.getPosZ());
        boolean grounded = p.onGround();
        if (this.lastPos == null || this.lastPos.distSq(pos) > 16.0) {
            this.lastPos = pos;
            this.wasGrounded = grounded;
            this.movedInAir = false;
            this.groundPos = grounded ? pos : null;
            return;
        }

        int ev = 0; // 1 jump, 2 land
        V3 src = pos;
        if (grounded) {
            if (this.wasGrounded && this.movedInAir) { ev = 2; src = pos; }
            this.wasGrounded = true;
            this.movedInAir = false;
        } else if (this.wasGrounded) {
            if (this.groundPos != null && pos.y > this.groundPos.y + 0.001) { ev = 1; src = this.groundPos; }
            this.movedInAir |= this.lastPos.distSq(pos) > 1.0E-6;
        }
        this.groundPos = grounded ? pos : null;
        this.lastPos = pos;

        if (ev == 0) return;
        String tr = this.trigger.getValue().getName();
        if (!(tr.equals("Both") || tr.equals(ev == 1 ? "Jump" : "Land"))) return;
        this.fire(src, t);
    }

    private void fire(V3 src, double t) {
        String m = this.mode.getValue().getName();
        if (m.equals("Star of David") || this.ringIndex() >= 0) {
            if (this.pulses.size() == 6) this.pulses.remove(0);
            Pulse pl = new Pulse();
            pl.src = src; pl.born = t; pl.seed = rnd.nextDouble();
            this.pulses.add(pl);
            return;
        }
        int n = (int) LarpGfx.clamp(this.points.getValue(), 4, 64);
        double r = this.pRadius.getValue();
        Params q = this.particleParams(m);
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            this.emitter.emit(src.x + Math.cos(a) * r, src.y + 0.05, src.z + Math.sin(a) * r, q);
        }
    }

    /** Vanilla particle look-alikes (the original spawns the vanilla particle type at each ring point). */
    private Params particleParams(String m) {
        Params q = new Params();
        q.count = 1; q.source = 7; q.maxPerSource = 2048; q.spawnMode = 0;
        q.speed = 0.0; q.drag = 0.0; q.gravity = 0.0; q.wobble = 0.0; q.velY0 = 0.4; q.xzMul = 0.0;
        q.alphaCurve = 2; q.sizeCurve = 0; q.sizeMin = q.sizeMax = 0.06; q.lifeMin = 0.5; q.lifeMax = 0.9; q.additive = true;
        q.range = 64.0; q.bloom = false;
        if (m.equals("Cloud")) { q.color1 = q.color2 = 0xF0E6E6E6; q.shape = LarpGfx.SH_F; q.sizeMin = q.sizeMax = 0.1; q.additive = false; q.lifeMin = 0.6; q.lifeMax = 1.0; }
        else if (m.equals("End Rod")) { q.color1 = 0xFFFFF4D8; q.color2 = 0xFFFFE9A8; q.shape = LarpGfx.SH_X; q.lifeMin = 1.0; q.lifeMax = 1.5; q.sizeMin = q.sizeMax = 0.07; }
        else if (m.equals("Crit")) { q.color1 = 0xFFD6B87A; q.color2 = 0xFFB08850; q.shape = LarpGfx.SH_P; q.lifeMin = 0.4; q.lifeMax = 0.7; q.velY0 = 0.9; }
        else if (m.equals("Flame")) { q.color1 = 0xFFFFB02E; q.color2 = 0xFFFF4A10; q.shape = LarpGfx.SH_F; q.lifeMin = 0.6; q.lifeMax = 1.0; q.sizeMin = q.sizeMax = 0.09; }
        else if (m.equals("Soul Flame")) { q.color1 = 0xFF6FE8FF; q.color2 = 0xFF2A9BD6; q.shape = LarpGfx.SH_F; q.lifeMin = 0.6; q.lifeMax = 1.0; q.sizeMin = q.sizeMax = 0.09; }
        else { q.color1 = 0xFF4EE04E; q.color2 = 0xFF1FA01F; q.shape = LarpGfx.SH_T; q.lifeMin = 0.5; q.lifeMax = 0.9; }
        return q;
    }

    // ---------------------------------------------------------------- rendering
    private int outlineFrom() {
        String t = this.colorTheme.getValue().getName();
        return t.equals("Theme") ? LarpGfx.THEME_A : (t.equals("White") ? -1 : LarpGfx.argb(this.color.getDisplayColor()) | 0xFF000000);
    }

    private int outlineTo() {
        return this.colorTheme.getValue().getName().equals("Theme") ? LarpGfx.THEME_F : this.outlineFrom();
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        if (Minecraft.thePlayer().isNull()) return;
        if (this.pulses.isEmpty() && this.emitter.size() == 0) return;

        event.getEntityRenderer().B(0.0);
        try {
            float partial = event.getTicks();
            double t = now();
            double time = t % 3600.0;
            Cam cam = LarpGfx.camera();
            LarpGfx.beginWorld();
            try {
                int ring = this.ringIndex();
                for (Pulse pl : this.pulses) {
                    if (ring >= 0) this.drawRing(pl, ring, t, time, cam);
                    else this.drawStar(pl, t, cam);
                }
                this.emitter.render(cam, partial, time);
            } finally {
                LarpGfx.endWorld();
            }
        } finally {
            event.getEntityRenderer().O(0.0);
        }
    }

    private void drawRing(Pulse pl, int style, double t, double time, Cam cam) {
        double p = (t - pl.born) / this.circleDuration.getValue();
        if (p < 0.0 || p >= 1.0) return;
        int c1 = LarpGfx.argb(this.circleColor.getDisplayColor()) | 0xFF000000;
        int c2 = LarpGfx.argb(this.circleColor2.getDisplayColor()) | 0xFF000000;
        double inten = 0.35 + 0.65 * this.glow.getValue() / 2.0;
        JumpRing.draw(style, p, pl.seed, time, c1, c2, pl.src.x - cam.pos.x, pl.src.y - cam.pos.y, pl.src.z - cam.pos.z,
                this.circleSize.getValue(), inten, this.throughWalls.getValue());
        LarpGfx.blend(true);
    }

    /** uq.f with yy.W star edges: radius eases out (1-(1-t)^3), alpha follows u9.u.HOLD_FADE; strokes are 3 glow layers + core. */
    private void drawStar(Pulse pl, double t, Cam cam) {
        double d = (t - pl.born) / this.pulseDuration.getValue();
        if (d < 0.0 || d >= 1.0) return;
        double radius = this.maxRadius.getValue() * (1.0 - Math.pow(1.0 - d, 3.0));
        double alpha = LarpGfx.alphaCurve(3, d) * this.opacity.getValue();
        if (alpha <= 0.0) return;
        double th = this.thickness.getValue();
        double glowI = this.glow.getValue();
        int from = this.outlineFrom(), to = this.outlineTo();

        V3[] v = new V3[6];
        for (int i = 0; i < 6; i++) {
            double a = (double) i * Math.PI / 3.0 - 1.5707963267948966;
            v[i] = new V3(Math.cos(a), 0.0, Math.sin(a));
        }
        LarpGfx.blend(true);
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 3; j++) {
                V3 a = pl.src.add(v[i + j * 2].mul(radius)).add(0.0, 0.012, 0.0);
                V3 b = pl.src.add(v[i + (j * 2 + 2) % 6].mul(radius)).add(0.0, 0.012, 0.0);
                V3 ra = a.sub(cam.pos), rb = b.sub(cam.pos);
                for (int n = 0; n < 3 && glowI > 0.0; n++) {
                    double w = th * (2.0 + (double) n * 1.5);
                    int c = LarpGfx.mulAlpha(from, alpha * glowI * 0.065 / (double) (n + 1));
                    int c2 = LarpGfx.mulAlpha(to, alpha * glowI * 0.065 / (double) (n + 1));
                    LarpGfx.segment(cam, a, b, w, w, c, c2);
                }
                int core = LarpGfx.mulAlpha(LarpGfx.mix(from, (from & 0xFF000000) | 0xFFFFFF, 0.4), alpha);
                int core2 = LarpGfx.mulAlpha(LarpGfx.mix(to, (to & 0xFF000000) | 0xFFFFFF, 0.4), alpha);
                LarpGfx.segment(cam, a, b, th, th, core, core2);
            }
        }
    }
}
