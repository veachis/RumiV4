package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPostTick;
import gg.vape.event.impl.EventRender3D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.larp.LarpGfx;
import gg.vape.module.render.larp.LarpGfx.Cam;
import gg.vape.module.render.larp.LarpGfx.Spline;
import gg.vape.module.render.larp.LarpGfx.V3;
import gg.vape.unmap.ModeSelection;
import gg.vape.utils.ItemStackScoreUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.ItemStack;
import gg.vape.wrapper.impl.Minecraft;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.lwjgl.opengl.GL11;

/**
 * Ported 1:1 from LarpClient AstralWeaponTrailsModule + fb (blade sample ring buffer) + j3 (ribbon & spark synthesizer).
 */
public class AstralWeaponTrails extends Mod {
    private final ModeSelection astralOpt = new ModeSelection("Astral");
    private final ModeSelection prismaticOpt = new ModeSelection("Prismatic");
    private final ModeSelection voidOpt = new ModeSelection("Void");

    private final ModeValue style;
    private final NumberValue duration;
    private final NumberValue width;
    private final NumberValue intensity;
    private final BooleanValue themeColors;
    private final ColorValue primaryColor;
    private final ColorValue secondaryColor;
    private final BooleanValue bloom;
    private final BooleanValue sparks;
    private final BooleanValue firstPerson;
    private final BooleanValue smoothing;

    // fb sample record
    private static final class Sample {
        final V3 root, tip;
        final double time;
        final int stroke;
        final long serial;

        Sample(V3 root, V3 tip, double time, int stroke, long serial) {
            this.root = root;
            this.tip = tip;
            this.time = time;
            this.stroke = stroke;
            this.serial = serial;
        }
    }

    // j3.d slice
    private static final class Slice {
        final V3 tip, axis;
        final double width;
        final int color;
        final double opacity;

        Slice(V3 tip, V3 axis, double width, int color, double opacity) {
            this.tip = tip;
            this.axis = axis;
            this.width = width;
            this.color = color;
            this.opacity = opacity;
        }

        V3 at(double f) {
            return this.tip.add(this.axis.mul(this.width * f));
        }
    }

    // j3.p quad buffer
    private static final class QuadBuf {
        float[] xyz = new float[4096 * 3];
        int[] col = new int[4096];
        int count;

        void clear() { count = 0; }

        void ensure(int addVerts) {
            if ((count + addVerts) > col.length) {
                int next = col.length * 2;
                xyz = Arrays.copyOf(xyz, next * 3);
                col = Arrays.copyOf(col, next);
            }
        }

        void quad(V3 a, V3 b, V3 c, V3 d, int c1, int c2, int c3, int c4) {
            ensure(4);
            put(a, c1);
            put(b, c2);
            put(c, c3);
            put(d, c4);
        }

        private void put(V3 v, int c) {
            int i = count * 3;
            xyz[i] = (float) v.x;
            xyz[i + 1] = (float) v.y;
            xyz[i + 2] = (float) v.z;
            col[count++] = c;
        }
    }

    // fb state
    private final Sample[] ring = new Sample[64];
    private int head, size, stroke;
    private long serial;
    private boolean swinging;
    private double lastTime = Double.NaN;
    private float lastSwing;
    private V3 lastPlayerPos;

    private final QuadBuf bodyBuf = new QuadBuf();
    private final QuadBuf lightBuf = new QuadBuf();
    private final Spline tipSpline = new Spline();
    private final Spline rootSpline = new Spline();

    public AstralWeaponTrails() {
        super("Astral Weapon Trails", -16711936, Category.RENDER, "Luminous ribbons following the rendered sword or knife");
        this.style = ModeValue.create((Object) this, "Style", this.astralOpt, this.astralOpt, this.prismaticOpt, this.voidOpt);
        this.duration = NumberValue.create(this, "Trail Duration", "#.##", "s", 0.1, 0.28, 0.7, 0.02, "Seconds of recent blade motion");
        this.width = NumberValue.create(this, "Width", "#.##", "", 0.15, 0.65, 1.0, 0.05, "Ribbon span along the actual blade");
        this.intensity = NumberValue.create(this, "Intensity", "#.#", "x", 0.2, 1.0, 2.0, 0.1, "Body and leading edge brightness");
        this.themeColors = BooleanValue.create(this, "Theme Colors", true, "Use the current theme palette");
        // -8790017 = 0xFF79DFFF, -9142785 = 0xFF747DFF
        this.primaryColor = ColorValue.create(this, "Primary Color", new Color(0x79, 0xDF, 0xFF));
        this.secondaryColor = ColorValue.create(this, "Secondary Color", new Color(0x74, 0x7D, 0xFF));
        this.bloom = BooleanValue.create(this, "Bloom", true, "Soft emissive halo on the native hand ribbon");
        this.sparks = BooleanValue.create(this, "Sparks", true, "Small streaks separating from the swing");
        this.firstPerson = BooleanValue.create(this, "First Person", true, "Show trails on the local rendered weapon");
        this.smoothing = BooleanValue.create(this, "Motion Smoothing", true, "Curve between captured blade poses");

        this.addValue(this.style, this.duration, this.width, this.intensity, this.themeColors, this.primaryColor,
                this.secondaryColor, this.bloom, this.sparks, this.firstPerson, this.smoothing);
    }

    @Override
    public void onEnable() { this.clearHistory(); }

    @Override
    public void onDisable() { this.clearHistory(); }

    private void clearHistory() {
        Arrays.fill(this.ring, null);
        this.head = 0;
        this.size = 0;
        this.stroke = 0;
        this.swinging = false;
        this.lastTime = Double.NaN;
        this.lastSwing = 0.0f;
        this.lastPlayerPos = null;
    }

    private static double now() { return System.nanoTime() / 1.0E9; }

    private void prune(double t, double dur) {
        while (this.size > 0 && t - this.ring[this.head].time > dur) {
            this.ring[this.head] = null;
            this.head = (this.head + 1) % 64;
            this.size--;
        }
    }

    private void pushSample(Sample s) {
        while (this.size >= 64) {
            this.ring[this.head] = null;
            this.head = (this.head + 1) % 64;
            this.size--;
        }
        this.ring[(this.head + this.size++) % 64] = s;
    }

    private Sample getSample(int i) {
        return this.ring[(this.head + i) % 64];
    }

    private List<Sample> snapshot() {
        ArrayList<Sample> list = new ArrayList<Sample>(this.size);
        for (int i = 0; i < this.size; i++) list.add(this.getSample(i));
        return list;
    }

    private boolean isHoldingWeapon(EntityPlayerSP p) {
        ItemStack held = p.getHeldItemHand();
        if (held == null || held.isNull() || held.getItem() == null || held.getItem().isNull()) return false;
        try {
            if (ItemStackScoreUtil.h(held.getItem())) return true;
        } catch (Throwable ignored) {}
        try {
            String u = held.getItem().A();
            if (u != null) {
                String lc = u.toLowerCase();
                if (lc.contains("sword") || lc.contains("axe") || lc.contains("pickaxe") || lc.contains("stick") || lc.contains("blaze")) return true;
            }
        } catch (Throwable ignored) {}
        return true;
    }

    /** fb.r: capture root & tip pose during a weapon swing. */
    private void recordBladePose(V3 root, V3 tip, double t, float swing, boolean active, double dur) {
        if (Double.isFinite(this.lastTime) && (t < this.lastTime || t - this.lastTime > 0.25)) {
            this.clearHistory();
        }
        this.lastTime = t;
        this.prune(t, dur);
        if (!active || swing <= 0.0f || swing >= 1.0f) {
            this.swinging = false;
            return;
        }
        if (!this.swinging || swing + 0.05f < this.lastSwing) {
            this.stroke++;
        }
        this.swinging = true;
        this.lastSwing = swing;

        Sample prev = this.size > 0 ? this.getSample(this.size - 1) : null;
        if (prev != null && prev.stroke == this.stroke) {
            double d6 = Math.max(root.dist(prev.root), tip.dist(prev.tip));
            if (d6 > 2.5) {
                this.clearHistory();
                this.stroke++;
                this.swinging = true;
            } else {
                double dt = t - prev.time;
                if (dt <= 1.0E-7 || (d6 < 0.012 && dt < 0.045) || d6 < 0.001) return;
                int steps = (int) LarpGfx.clamp(Math.ceil(d6 / 0.09), 1, 6);
                for (int i = 1; i <= steps; i++) {
                    double f = (double) i / (double) steps;
                    this.pushSample(new Sample(prev.root.lerp(root, f), prev.tip.lerp(tip, f), prev.time + dt * f, this.stroke, ++this.serial));
                }
                return;
            }
        }
        this.pushSample(new Sample(root, tip, t, this.stroke, ++this.serial));
    }

    @EventHandler
    public void onTick(EventPostTick event) {
        EntityPlayerSP me = Minecraft.thePlayer();
        if (me.isNull() || Minecraft.theWorld().isNull()) {
            this.clearHistory();
            return;
        }
        V3 pos = new V3(me.getPosX(), me.getPosY(), me.getPosZ());
        if (this.lastPlayerPos != null && this.lastPlayerPos.distSq(pos) > 64.0) {
            this.clearHistory();
        }
        this.lastPlayerPos = pos;
        this.prune(now(), this.duration.getValue());
    }

    /** Compute world-space blade root and tip from current swing progress and view angles. */
    private void sampleCurrentSwing(EntityPlayerSP me, float partial, Cam cam, double t, double dur) {
        int thirdPerson = Minecraft.gameSettings().x();
        if (thirdPerson == 0 && !this.firstPerson.getValue()) {
            this.swinging = false;
            return;
        }
        float swing = me.L(partial);
        boolean active = swing > 0.0f && swing < 1.0f && this.isHoldingWeapon(me);
        if (!active) {
            this.recordBladePose(cam.pos, cam.pos, t, 0.0f, false, dur);
            return;
        }

        // Forward vector from camera right x up
        V3 fwd = cam.up.cross(cam.right).norm();
        // Smooth 3D slash arc across the view
        double p = swing;
        double arc = Math.sin(Math.sqrt(p) * Math.PI);
        double sweep = (p - 0.5) * 2.15;
        double drop = Math.sin(p * Math.PI) * 0.32;

        V3 origin;
        double scale;
        if (thirdPerson == 0) {
            origin = cam.pos.add(fwd.mul(0.78)).add(cam.right.mul(0.32 - sweep * 0.48)).add(cam.up.mul(-0.24 + arc * 0.22 - drop * 0.25));
            scale = 0.72;
        } else {
            double px = me.getPrevPosX() + (me.getPosX() - me.getPrevPosX()) * partial;
            double py = me.getPrevPosY() + (me.getPosY() - me.getPrevPosY()) * partial + 1.15;
            double pz = me.getPrevPosZ() + (me.getPosZ() - me.getPrevPosZ()) * partial;
            double yaw = Math.toRadians(me.getRotationYaw());
            V3 pFwd = new V3(-Math.sin(yaw), 0.0, Math.cos(yaw));
            V3 pRight = new V3(-Math.cos(yaw), 0.0, -Math.sin(yaw));
            origin = new V3(px, py, pz).add(pFwd.mul(0.45 + arc * 0.35)).add(pRight.mul(0.35 - sweep * 0.55)).add(0.0, 0.15 - drop, 0.0);
            scale = 0.95;
        }

        V3 bladeDir = fwd.mul(0.62 + 0.25 * arc)
                .add(cam.right.mul(-0.55 * Math.cos(p * Math.PI)))
                .add(cam.up.mul(0.48 - 0.85 * p))
                .norm();
        V3 root = origin;
        V3 tip = origin.add(bladeDir.mul(scale));
        this.recordBladePose(root, tip, t, swing, true, dur);
    }

    // j3.k
    private Slice evalSlice(Sample d2, Sample d3, Sample d4, Sample d5, double d6, double d7, int strokeLen, double now,
                            String st, double dur, double wCfg, double inten, int prim, int sec, boolean smooth) {
        V3 tip;
        V3 root;
        if (smooth) {
            this.tipSpline.set(d2.tip, d3.tip, d4.tip, d5.tip);
            this.rootSpline.set(d2.root, d3.root, d4.root, d5.root);
            tip = this.tipSpline.at(d6);
            root = this.rootSpline.at(d6);
        } else {
            tip = d3.tip.lerp(d4.tip, d6);
            root = d3.root.lerp(d4.root, d6);
        }
        V3 diff = root.sub(tip);
        double len = Math.sqrt(diff.lenSq());
        V3 axis = len < 1.0E-8 ? new V3(0.0, -1.0, 0.0) : diff.mul(1.0 / len);
        double d10 = LarpGfx.clamp((now - (d3.time + (d4.time - d3.time) * d6)) / dur, 0.0, 1.0);
        double d11 = LarpGfx.clamp(d7 / Math.max(1.0, (double) strokeLen * 0.2), 0.0, 1.0);
        d11 = d11 * d11 * (3.0 - 2.0 * d11);
        double d12 = Math.pow(1.0 - d10, 1.65) * d11;
        double d13 = len * wCfg * (0.78 + 0.22 * Math.cos(d10 * 3.0)) * Math.sqrt(d12);
        if (st.equals("Void")) {
            d13 *= 0.7 + 0.3 * (1.0 - d10);
        }
        int col = LarpGfx.mix(sec, prim, 1.0 - d10 * 0.8);
        if (st.equals("Prismatic")) {
            int hsb = LarpGfx.hsb((float) ((0.53 + d10 * 0.35 + now * 0.08) % 1.0), 0.5f, 1.0f) | 0xFF000000;
            col = LarpGfx.mix(col, hsb, 0.45);
        }
        return new Slice(tip, axis, d13, col, d12 * inten);
    }

    // j3.w
    private void band(Slice a, Slice b, double f0, double f1, int c0, int c1, double a0, double a1) {
        this.bodyBuf.quad(
                a.at(f0), b.at(f0), b.at(f1), a.at(f1),
                LarpGfx.mulAlpha(c0, a.opacity * a0),
                LarpGfx.mulAlpha(c1, b.opacity * a0),
                LarpGfx.mulAlpha(c1, b.opacity * a1),
                LarpGfx.mulAlpha(c0, a.opacity * a1)
        );
    }

    // j3.J
    private void filament(Slice a, Slice b, double pos, double thick, int c0, int c1, double alphaMul) {
        V3 p0 = a.at(pos), p1 = b.at(pos);
        V3 o0 = a.axis.mul(thick * Math.sqrt(Math.max(0.0, a.opacity)) * 0.5);
        V3 o1 = b.axis.mul(thick * Math.sqrt(Math.max(0.0, b.opacity)) * 0.5);
        int ca = LarpGfx.mulAlpha(c0, a.opacity * alphaMul);
        int cb = LarpGfx.mulAlpha(c1, b.opacity * alphaMul);
        this.lightBuf.quad(p0.add(o0), p1.add(o1), p1.sub(o1), p0.sub(o0), ca, cb, cb, ca);
    }

    // j3.i
    private void emitSegment(Slice d2, Slice d3, String st, int sec, boolean halo, double ser) {
        if (d2.width < 1.0E-7 && d3.width < 1.0E-7) return;
        boolean vd = st.equals("Void");
        int n = vd ? LarpGfx.mix(d2.color, -16317420, 0.95) : d2.color;
        int n2 = vd ? LarpGfx.mix(d3.color, -16317420, 0.95) : d3.color;
        this.band(d2, d3, 1.0, 0.8, n, n2, 0.0, vd ? 0.68 : 0.09);
        this.band(d2, d3, 0.8, 0.12, n, n2, vd ? 0.68 : 0.09, vd ? 0.85 : 0.32);
        this.band(d2, d3, 0.12, 0.0, n, n2, vd ? 0.85 : 0.32, 0.05);

        double d5 = st.equals("Prismatic") ? 0.009 : 0.014;
        this.filament(d2, d3, 0.0, d5, LarpGfx.mix(d2.color, -1, 0.72), LarpGfx.mix(d3.color, -1, 0.72), 0.92);
        this.filament(d2, d3, 0.56, d5 * 0.46, d2.color, d3.color, 0.34);
        if (vd) {
            this.filament(d2, d3, 0.95, d5 * 0.65, d2.color, d3.color, 0.7);
        }
        if (st.equals("Prismatic")) {
            double s = Math.max(0.0, Math.sin(ser * 1.3));
            this.filament(d2, d3, 0.84, d5 * 0.5, LarpGfx.mix(d2.color, sec, 0.7), LarpGfx.mix(d3.color, sec, 0.7), 0.48 * s * s);
        }
        if (halo) {
            this.filament(d2, d3, 0.0, d5 * 4.5, d2.color, d3.color, 0.085);
            this.filament(d2, d3, 0.0, d5 * 2.5, d2.color, d3.color, 0.13);
        }
    }

    // j3.Z
    private void emitSpark(Sample d2, Sample d3, double now, double dur, int prim, double inten) {
        double age = now - d3.time;
        double maxAge = Math.min(0.3, dur * 1.2);
        if (age < 0.0 || age >= maxAge) return;
        V3 move = d3.tip.sub(d2.tip);
        if (move.lenSq() < 1.0E-4) return;
        V3 blade = d3.root.sub(d3.tip).norm();
        double sign = (d3.serial & 1L) == 0L ? -1.0 : 1.0;
        V3 vel = move.norm().mul(0.3).add(blade.cross(new V3(0.0, 0.0, 1.0)).mul(sign * 0.25));
        V3 headPos = d3.tip.add(vel.mul(age)).add(0.0, -0.18 * age * age, 0.0);
        V3 tailPos = headPos.sub(vel.mul(0.035));
        V3 perp = new V3(-vel.y, vel.x, 0.0).norm().mul(0.0025 * (1.0 - age / maxAge));
        int col = LarpGfx.mulAlpha(LarpGfx.mix(prim, -1, 0.55), (1.0 - age / maxAge) * inten * 0.8);
        this.lightBuf.quad(headPos.add(perp), tailPos.add(perp), tailPos.sub(perp), headPos.sub(perp), col, 0, 0, col);
    }

    private static void drawQuadBuf(QuadBuf buf, V3 cam, boolean additive) {
        if (buf.count == 0) return;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        LarpGfx.blend(additive);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < buf.count; i++) {
            LarpGfx.color(buf.col[i]);
            int k = i * 3;
            GL11.glVertex3d(buf.xyz[k] - cam.x, buf.xyz[k + 1] - cam.y, buf.xyz[k + 2] - cam.z);
        }
        GL11.glEnd();
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        EntityPlayerSP me = Minecraft.thePlayer();
        if (me.isNull() || Minecraft.theWorld().isNull()) return;

        double t = now();
        double dur = this.duration.getValue();
        Cam cam = LarpGfx.camera();
        this.sampleCurrentSwing(me, event.getTicks(), cam, t, dur);

        List<Sample> list = this.snapshot();
        if (list.size() < 2 || t - list.get(list.size() - 1).time >= dur) return;

        String st = this.style.getValue().getName();
        double wCfg = this.width.getValue();
        double inten = this.intensity.getValue();
        int prim = this.themeColors.getValue() ? LarpGfx.THEME_A : (LarpGfx.argb(this.primaryColor.getDisplayColor()) | 0xFF000000);
        int sec = this.themeColors.getValue() ? LarpGfx.THEME_F : (LarpGfx.argb(this.secondaryColor.getDisplayColor()) | 0xFF000000);
        boolean halo = this.bloom.getValue();
        boolean spk = this.sparks.getValue();
        boolean sm = this.smoothing.getValue();
        int subdiv = sm ? 3 : 1;

        this.bodyBuf.clear();
        this.lightBuf.clear();

        for (int i = 1; i < list.size(); i++) {
            Sample d3 = list.get(i - 1);
            Sample d4 = list.get(i);
            if (d3.stroke != d4.stroke || d3.tip.distSq(d4.tip) < 1.0E-9) continue;
            Sample d5 = (i > 1 && list.get(i - 2).stroke == d3.stroke) ? list.get(i - 2) : d3;
            Sample d6 = (i + 1 < list.size() && list.get(i + 1).stroke == d3.stroke) ? list.get(i + 1) : d4;
            int start = i - 1;
            while (start > 0 && list.get(start - 1).stroke == d3.stroke) start--;
            int end = i;
            while (end + 1 < list.size() && list.get(end + 1).stroke == d3.stroke) end++;
            int strokeLen = end - start;

            Slice prevSlice = this.evalSlice(d5, d3, d4, d6, 0.0, i - 1 - start, strokeLen, t, st, dur, wCfg, inten, prim, sec, sm);
            for (int j = 1; j <= subdiv; j++) {
                double f = (double) j / (double) subdiv;
                Slice nextSlice = this.evalSlice(d5, d3, d4, d6, f, (double) (i - 1 - start) + f, strokeLen, t, st, dur, wCfg, inten, prim, sec, sm);
                this.emitSegment(prevSlice, nextSlice, st, sec, halo, (double) d3.serial + (double) (d4.serial - d3.serial) * f);
                prevSlice = nextSlice;
            }
            if (spk && d4.serial % 7L == 0L && i > 1) {
                this.emitSpark(d3, d4, t, dur, prim, inten);
            }
        }

        if (this.bodyBuf.count == 0 && this.lightBuf.count == 0) return;

        event.getEntityRenderer().B(0.0);
        try {
            LarpGfx.beginWorld();
            if (Minecraft.gameSettings().x() == 0) {
                GL11.glDisable(GL11.GL_DEPTH_TEST);
            }
            try {
                drawQuadBuf(this.bodyBuf, cam.pos, false);
                drawQuadBuf(this.lightBuf, cam.pos, true);
            } finally {
                LarpGfx.endWorld();
            }
        } finally {
            event.getEntityRenderer().O(0.0);
        }
    }
}
