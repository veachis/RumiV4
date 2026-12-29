package gg.vape.module.render.larp;

import gg.vape.module.render.larp.LarpGfx.Cam;
import gg.vape.module.render.larp.LarpGfx.Spline;
import gg.vape.module.render.larp.LarpGfx.Strip;
import gg.vape.module.render.larp.LarpGfx.V3;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Port of LarpClient ce (point ribbons, used by comets/projectiles) and s9 (body trails: Ribbon/Glow/Comet/Helix/Stardust). */
public final class LarpTrails {
    private LarpTrails() {}

    // ================================================================= ce
    public static final class RibbonStyle {
        public double lifetime, width;
        public int from, to;
        public boolean glow, smoothing, additive;
        public int widthCurve, alphaCurve;
        public RibbonStyle(double lifetime, double width, int from, int to, boolean glow, boolean smoothing, boolean additive, int widthCurve, int alphaCurve) {
            this.lifetime = lifetime; this.width = width; this.from = from; this.to = to;
            this.glow = glow; this.smoothing = smoothing; this.additive = additive;
            this.widthCurve = widthCurve; this.alphaCurve = alphaCurve;
        }
    }

    private static final class Strand {
        final V3[] pos = new V3[128];
        final long[] stamp = new long[128];
        int start, count;
        RibbonStyle style;
        final Strip strip = new Strip(512);
        final Spline spline = new Spline();
        boolean visible;
    }

    public static final class RibbonSet {
        private final Map<Integer, Strand> map = new LinkedHashMap<Integer, Strand>();
        private long tick;
        public RibbonStyle def = new RibbonStyle(1.2, 0.12, -1, -1, true, true, false, 1, 0);
        public boolean shimmer;

        public boolean isEmpty() { return map.isEmpty(); }
        public void clear() { map.clear(); tick = 0L; }
        public void remove(int id) { map.remove(id); }

        public void tick() {
            tick++;
            Iterator<Strand> it = map.values().iterator();
            while (it.hasNext()) {
                Strand s = it.next();
                while (s.count > 0) {
                    double life = s.style == null ? def.lifetime : s.style.lifetime;
                    if (!((double) (tick - s.stamp[s.start]) > life * 20.0)) break;
                    s.start = (s.start + 1) % 128;
                    s.count--;
                }
                if (s.count == 0) it.remove();
            }
        }

        public void add(int id, V3 p) {
            Strand s = map.get(id);
            if (s == null) {
                if (map.size() >= 32) return;
                s = new Strand();
                map.put(id, s);
            }
            if (s.count > 0) {
                V3 last = s.pos[(s.start + s.count - 1) % 128];
                double d = last.distSq(p);
                if (d > 64.0) { s.count = 0; s.start = 0; }
                else if (d < 4.0E-4) return;
            }
            if (s.count == 128) { s.start = (s.start + 1) % 128; s.count--; }
            int idx = (s.start + s.count++) % 128;
            s.pos[idx] = p;
            s.stamp[idx] = tick;
        }

        public void add(int id, V3 p, RibbonStyle style) {
            add(id, p);
            Strand s = map.get(id);
            if (s != null) s.style = style;
        }

        private void sample(Strip x, V3 p, double d2, RibbonStyle st, double time) {
            int c = LarpGfx.mulAlpha(LarpGfx.mix(st.to, st.from, d2), LarpGfx.alphaCurve(st.alphaCurve, 1.0 - d2));
            double w = st.width * LarpGfx.widthCurve(st.widthCurve, d2);
            if (shimmer) {
                w *= (1.0 + 0.075 * Math.sin(p.x * 7.0 + p.y * 3.0 + p.z * 5.0 - time * 1.7)) * (1.0 + 0.3 * d2);
                c = LarpGfx.mulAlpha(c, d2 * d2);
            }
            x.add(p, w, c);
        }

        public void render(Cam cam, float partial, double time) {
            for (Strand s : map.values()) {
                RibbonStyle st = s.style == null ? def : s.style;
                Strip x = s.strip;
                x.reset();
                x.C = 4096.0;
                for (int i = 1; i < s.count; i++) {
                    int n4 = (s.start + i - 1) % 128, n5 = (s.start + i) % 128;
                    V3 a = s.pos[n4], b = s.pos[n5];
                    if (i == s.count - 1 && s.stamp[n5] == tick) b = a.lerp(b, partial);
                    double life = st.lifetime * 20.0;
                    double d5 = LarpGfx.clamp(1.0 - ((double) tick + partial - (double) s.stamp[n4]) / life, 0.0, 1.0);
                    double d6 = LarpGfx.clamp(1.0 - ((double) tick + partial - (double) s.stamp[n5]) / life, 0.0, 1.0);
                    if (i == 1) sample(x, a, d5, st, time);
                    int sub = st.smoothing ? 4 : 1;
                    if (sub > 1) {
                        V3 p0 = i > 1 ? s.pos[(s.start + i - 2) % 128] : a.add(a.sub(b));
                        V3 p3 = i < s.count - 1 ? s.pos[(s.start + i + 1) % 128] : b.add(b.sub(a));
                        s.spline.set(p0, a, b, p3);
                    }
                    for (int k = 1; k <= sub; k++) {
                        double t = (double) k / (double) sub;
                        V3 pt = sub == 1 ? b : s.spline.at(t);
                        sample(x, pt, d5 + (d6 - d5) * t, st, time);
                    }
                }
                if (st.widthCurve != 0) x.taper();
                x.sides(cam.pos);
                s.visible = x.visible(cam.pos);
            }
            for (Strand s : map.values()) {
                if (!s.visible) continue;
                RibbonStyle st = s.style == null ? def : s.style;
                LarpGfx.blend(st.additive);
                LarpGfx.drawStrip(s.strip, shimmer, cam.pos);
            }
        }
    }

    // ================================================================= s9
    public static final int RIBBON = 0, GLOW = 1, COMET = 2, HELIX = 3, STARDUST = 4;

    private static final class Body {
        final V3[] m = new V3[128];
        final double[] height = new double[128];
        final double[] width = new double[128];
        final double[] dist = new double[128];
        final long[] stamp = new long[128];
        int start, count;
        double distAcc;
        // samples
        final V3[] sp = new V3[382];
        final V3[] side = new V3[382];
        final double[] sH = new double[382];
        final double[] sW = new double[382];
        final double[] sLife = new double[382];
        final double[] sDist = new double[382];
        int sc;
        final Spline spline = new Spline();
        final Strip[] strips = new Strip[8];
        final double[] core = new double[8];
        final boolean[] layered = new boolean[8];
        final boolean[] vis = new boolean[8];
        int stripCount;
        // head blooms
        final V3[] bloomPos = new V3[2];
        final int[] bloomCol = new int[2];
        final double[] bloomSize = new double[2];
        int bloomCount;
        boolean any;
    }

    public static final class BodyTrails {
        private final Map<Integer, Body> map = new LinkedHashMap<Integer, Body>();
        private long tick;
        public int style = RIBBON;
        public int widthCurve = 1;          // ce.b ordinal
        public int alphaCurve = 0;          // u9.u ordinal
        public double lifetime = 1.2;
        public double width = 0.12;
        public boolean glow = true;
        public boolean smoothing = true;
        public int headColor = -1, tailColor = -1;
        private boolean additive = true;

        public boolean isEmpty() { return map.isEmpty(); }
        public void clear() { map.clear(); tick = 0L; }

        public void tick() {
            tick++;
            Iterator<Body> it = map.values().iterator();
            while (it.hasNext()) {
                Body g = it.next();
                while (g.count > 0 && (double) (tick - g.stamp[g.start]) > lifetime * 20.0) {
                    g.start = (g.start + 1) % 128;
                    g.count--;
                }
                if (g.count == 0) it.remove();
            }
        }

        /** s9.F */
        public void feed(int id, V3 p, double height, double w) {
            if (Double.isNaN(p.x) || Double.isNaN(p.y) || Double.isNaN(p.z)) return;
            height = LarpGfx.clamp(height, 0.1, 6.0);
            w = LarpGfx.clamp(w, 0.1, 4.0);
            Body g = map.get(id);
            if (g == null) {
                if (map.size() >= 16) return;
                g = new Body();
                map.put(id, g);
            }
            double acc = g.distAcc;
            if (g.count > 0) {
                int last = (g.start + g.count - 1) % 128;
                double d5 = g.m[last].distSq(p);
                if (d5 > 64.0) { g.count = 0; g.start = 0; }
                else {
                    if (d5 < 4.0E-4 && Math.abs(g.height[last] - height) < 0.02) return;
                    acc += Math.sqrt(d5);
                }
            }
            if (g.count == 128) { g.start = (g.start + 1) % 128; g.count--; }
            int idx = (g.start + g.count++) % 128;
            g.m[idx] = p;
            g.height[idx] = height;
            g.width[idx] = w;
            g.dist[idx] = g.distAcc = acc;
            g.stamp[idx] = tick;
        }

        private double lifeFrac(long stamp, float partial) {
            return LarpGfx.clamp(1.0 - (double) ((float) tick + partial - (float) stamp) / (lifetime * 20.0), 0.0, 1.0);
        }

        private int tailToHead(double d) { return LarpGfx.mix(tailColor, headColor, d); }
        private double wc(double d) { return LarpGfx.widthCurve(widthCurve, d); }
        private double ac(double d) { return LarpGfx.alphaCurve(alphaCurve, d); }

        private static double nearFade(V3 a, V3 b) { return LarpGfx.smooth((a.dist(b) - 0.6) / 1.4); }

        private void addSample(Body g, V3 p, double h, double w, double life, double dist) {
            int n = g.sc++;
            if (n >= 382) { g.sc = 382; return; }
            g.sp[n] = p; g.sH[n] = h; g.sW[n] = w; g.sLife[n] = life; g.sDist[n] = dist;
        }

        /** s9.Y */
        private void buildSamples(Body g, float partial) {
            g.sc = 0;
            if (g.count == 0) return;
            int sub = smoothing ? 3 : 1;
            for (int k = 1; k < g.count; k++) {
                int n = (g.start + k - 1) % 128, n3 = (g.start + k) % 128;
                V3 a = g.m[n], b = g.m[n3];
                double d2 = g.height[n3], d3 = g.width[n3], d4 = g.dist[n3];
                if (k == g.count - 1 && g.stamp[n3] == tick) {
                    b = a.lerp(b, partial);
                    d2 = g.height[n] + (d2 - g.height[n]) * partial;
                    d3 = g.width[n] + (d3 - g.width[n]) * partial;
                    d4 = g.dist[n] + (d4 - g.dist[n]) * partial;
                }
                double d5 = lifeFrac(g.stamp[n], partial), d6 = lifeFrac(g.stamp[n3], partial);
                if (k == 1) addSample(g, a, g.height[n], g.width[n], d5, g.dist[n]);
                if (sub > 1) {
                    V3 p0 = k > 1 ? g.m[(g.start + k - 2) % 128] : a.add(a.sub(b));
                    V3 p3 = k < g.count - 1 ? g.m[(g.start + k + 1) % 128] : b.add(b.sub(a));
                    g.spline.set(p0, a, b, p3);
                }
                for (int i = 1; i <= sub; i++) {
                    double t = (double) i / (double) sub;
                    addSample(g, sub == 1 ? b : g.spline.at(t), g.height[n] + (d2 - g.height[n]) * t, g.width[n] + (d3 - g.width[n]) * t,
                            d5 + (d6 - d5) * t, g.dist[n] + (d4 - g.dist[n]) * t);
                }
            }
            V3 prev = null;
            for (int n = 0; n < g.sc; n++) {
                V3 dir = g.sp[Math.min(n + 1, g.sc - 1)].sub(g.sp[Math.max(n - 1, 0)]);
                double d8 = Math.sqrt(dir.x * dir.x + dir.z * dir.z);
                V3 cur;
                if (d8 < 1.0E-6) cur = prev != null ? prev : new V3(1.0, 0.0, 0.0);
                else {
                    cur = new V3(-dir.z / d8, 0.0, dir.x / d8);
                    if (prev != null && cur.dot(prev) < 0.0) cur = cur.mul(-1.0);
                }
                g.side[n] = prev = cur;
            }
        }

        private Strip newStrip(Body g, double core, boolean layered) {
            int n = g.stripCount++;
            if (g.strips[n] == null) g.strips[n] = new Strip(382);
            Strip x = g.strips[n];
            x.reset();
            x.C = 4096.0;
            g.core[n] = core;
            g.layered[n] = layered;
            return x;
        }

        private void point(Strip x, Body g, int n, double dy, double dl, double width, int color, double alpha, V3 cam) {
            V3 s = g.side[n], p = g.sp[n];
            V3 q = new V3(p.x + s.x * dl, p.y + dy, p.z + s.z * dl);
            x.add(q, Math.max(0.0, width), LarpGfx.mulAlpha(color, LarpGfx.clamp(alpha, 0.0, 1.0) * nearFade(q, cam)));
        }

        private void bloom(Body g, V3 p, int color, double size, V3 cam) {
            double f = nearFade(p, cam);
            if (f <= 0.0 || g.bloomCount >= 2) return;
            int n = g.bloomCount++;
            g.bloomPos[n] = p;
            g.bloomCol[n] = LarpGfx.mulAlpha(color, f);
            g.bloomSize[n] = size;
        }

        private void bandStyle(Body g, V3 cam, int n, double d2, double d3, double d4, double time, boolean bl2) {
            for (int k = 0; k < n; k++) {
                Strip x = newStrip(g, 0.0, false);
                double d6 = ((double) k + 0.5) / (double) n;
                double d7 = Math.abs(d6 * 2.0 - 1.0);
                double d8 = bl2 ? 0.55 + 0.45 * d7 * d7 : 1.0;
                for (int i = 0; i < g.sc; i++) {
                    double d9 = g.sLife[i], d10 = g.sH[i], d11 = g.sDist[i];
                    double d12 = 0.3 + 0.7 * Math.min(1.0, wc(d9));
                    double d13 = d10 * 0.5 + (d6 - 0.5) * d10 * d12;
                    double d14 = d3 == 0.0 ? 1.0 : 0.7 + 0.3 * Math.sin(d11 * d3 - time * d4 + (double) k * 0.9);
                    point(x, g, i, d13, 0.0, 2.0 * d10 / (double) n * d12, tailToHead(d9), d2 * d8 * d14 * ac(1.0 - d9), cam);
                }
            }
        }

        private void styleRibbon(Body g, V3 cam, double time) {
            bandStyle(g, cam, 4, 0.1, 0.0, 0.0, time, false);
            double[] off = new double[]{0.16, 0.52, 0.88};
            for (int k = 0; k < off.length; k++) {
                Strip x = newStrip(g, 0.55, false);
                for (int i = 0; i < g.sc; i++) {
                    double d3 = g.sLife[i], d4 = g.sH[i], d5 = g.sDist[i], d6 = 1.0 - d3;
                    double d7 = d4 * off[k] + Math.sin(d5 * 2.4 + (double) k * 2.1 - time * 1.6) * 0.09 * d4 * d6;
                    double d8 = Math.cos(d5 * 1.8 + (double) k * 1.7 - time * 1.2) * 0.16 * d6;
                    int c = LarpGfx.mix(tailToHead(d3), LarpGfx.mix(headColor, tailColor, 0.5), (double) k * 0.18);
                    point(x, g, i, d7, d8, width * 1.15 * wc(d3), c, 0.9 * ac(1.0 - d3), cam);
                }
            }
        }

        private void styleGlow(Body g, V3 cam, double time) {
            bandStyle(g, cam, 6, 0.24, 3.2, 5.0, time, true);
            for (int k = 0; k < 2; k++) {
                Strip x = newStrip(g, -1.0, true);
                for (int i = 0; i < g.sc; i++) {
                    double d3 = g.sLife[i], d4 = g.sH[i];
                    double d5 = Math.min(1.0, wc(d3));
                    double d6 = k == 0 ? d4 * 0.97 : d4 * 0.04;
                    double d7 = d4 * 0.5;
                    double d8 = d7 + (d6 - d7) * (0.25 + 0.75 * d5);
                    point(x, g, i, d8, 0.0, width * 0.55 * wc(d3), tailToHead(d3), ac(1.0 - d3), cam);
                }
            }
        }

        private void styleComet(Body g, V3 cam, double time) {
            double[] dArray = new double[]{-1.0, 0.0, 1.0};
            for (double d6 : dArray) {
                Strip x = newStrip(g, 0.0, false);
                for (int k = 0; k < g.sc; k++) {
                    double d5 = g.sLife[k], d4 = g.sH[k], d3 = d5 * d5;
                    point(x, g, k, d4 * (0.55 + d6 * 0.32 * d3), 0.0, d4 * 0.42 * d3, tailToHead(d5), 0.13 * ac(1.0 - d5), cam);
                }
            }
            for (int k = 0; k < 2; k++) {
                Strip x = newStrip(g, -1.0, true);
                for (int n = 0; n < g.sc; n++) {
                    double d6 = g.sLife[n], d7 = g.sH[n], d5 = g.sDist[n], d4 = 1.0 - d6;
                    double d3 = d5 * 3.0 + (double) k * Math.PI - time * 3.0;
                    point(x, g, n, d7 * 0.55 + Math.cos(d3) * 0.22 * d7 * d4, Math.sin(d3) * 0.3 * d4, width * 0.4 * wc(d6),
                            LarpGfx.mix(tailToHead(d6), tailColor, 0.3), 0.8 * ac(1.0 - d6), cam);
                }
            }
            Strip x4 = newStrip(g, -1.0, true);
            for (int n2 = 0; n2 < g.sc; n2++) {
                double d8 = g.sLife[n2];
                point(x4, g, n2, g.sH[n2] * 0.55, 0.0, width * 2.2 * wc(d8), tailToHead(d8), (0.4 + 0.6 * d8) * ac(1.0 - d8), cam);
            }
            int last = g.sc - 1;
            bloom(g, g.sp[last].add(0.0, g.sH[last] * 0.55, 0.0), headColor, g.sH[last] * 0.3, cam);
        }

        private void styleHelix(Body g, V3 cam, double time) {
            Strip x = newStrip(g, 0.0, false);
            for (int n = 0; n < g.sc; n++) {
                double d3 = g.sLife[n];
                point(x, g, n, g.sH[n] * 0.5, 0.0, g.sH[n] * 0.3 * Math.min(1.0, wc(d3) + 0.2), tailToHead(d3), 0.12 * ac(1.0 - d3), cam);
            }
            for (int n = 0; n < 2; n++) {
                Strip x3 = newStrip(g, -1.0, true);
                V3 lastPt = null;
                for (int k = 0; k < g.sc; k++) {
                    double d4 = g.sLife[k], d5 = g.sH[k], d6 = g.sDist[k];
                    double d7 = 0.6 + 0.4 * d4;
                    double d8 = d6 * 2.4 + (double) n * Math.PI - time * 2.4;
                    double d9 = 0.46 * d5 * d7;
                    double d10 = Math.max(g.sW[k] * 0.8, 0.45) * d7;
                    int c = n == 0 ? tailToHead(d4) : LarpGfx.mix(headColor, tailColor, d4);
                    point(x3, g, k, d5 * 0.5 + Math.cos(d8) * d9, Math.sin(d8) * d10, width * 0.75 * wc(d4), c, ac(1.0 - d4), cam);
                    lastPt = x3.Q[x3.w - 1];
                }
                if (lastPt != null) bloom(g, lastPt, n == 0 ? headColor : tailColor, 0.16, cam);
            }
        }

        private void styleStardust(Body g, V3 cam, double time) {
            bandStyle(g, cam, 4, 0.07, 7.0, 3.0, time, true);
        }

        public void prepare(V3 cam, float partial, double time) {
            additive = style != RIBBON;
            for (Body g : map.values()) {
                g.stripCount = 0;
                g.bloomCount = 0;
                g.any = false;
                buildSamples(g, partial);
                if (g.sc < 2) continue;
                switch (style) {
                    case RIBBON: styleRibbon(g, cam, time); break;
                    case GLOW: styleGlow(g, cam, time); break;
                    case COMET: styleComet(g, cam, time); break;
                    case HELIX: styleHelix(g, cam, time); break;
                    default: styleStardust(g, cam, time);
                }
                for (int i = 0; i < g.stripCount; i++) {
                    Strip x = g.strips[i];
                    if (widthCurve != 0) x.taper();
                    x.sides(cam);
                    g.vis[i] = x.visible(cam);
                    g.any |= g.vis[i];
                }
            }
        }

        public void render(Cam cam, float partial, double time) {
            prepare(cam.pos, partial, time);
            LarpGfx.blend(additive);
            for (Body g : map.values()) {
                if (!g.any) continue;
                for (int n = 0; n < g.stripCount; n++) {
                    if (!g.vis[n]) continue;
                    if (g.core[n] >= 0.0) LarpGfx.drawStripCore(g.strips[n], g.core[n], cam.pos);
                    else LarpGfx.drawStrip(g.strips[n], g.layered[n], cam.pos);
                }
            }
            LarpGfx.blend(true);
            LarpGfx.spriteBegin(0, true);
            for (Body g : map.values()) {
                if (!g.any) continue;
                for (int n = 0; n < g.bloomCount; n++) {
                    V3 p = g.bloomPos[n];
                    LarpGfx.sprite(cam, p.x, p.y, p.z, g.bloomSize[n], 0.0, LarpGfx.mulAlpha(g.bloomCol[n], 0.32), LarpGfx.SH_F, 0, 0, 0);
                    LarpGfx.sprite(cam, p.x, p.y, p.z, g.bloomSize[n] * 0.32, 0.0,
                            LarpGfx.mix(g.bloomCol[n], (g.bloomCol[n] & 0xFF000000) | 0xFFFFFF, 0.7), LarpGfx.SH_F, 0, 0, 0);
                }
            }
            LarpGfx.spriteEnd();
        }
    }
}
