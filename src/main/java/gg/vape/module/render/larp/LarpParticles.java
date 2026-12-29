package gg.vape.module.render.larp;

import gg.vape.module.render.larp.LarpGfx.Cam;
import gg.vape.module.render.larp.LarpGfx.V3;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Random;

/** Port of LarpClient gd (particle emitter) + ti (emit parameters), including Cash bills, Heavy shards, and Rings. */
public final class LarpParticles {

    public static final class Params {
        public int spawnMode = 0;          // ti.a: 0 G flat disc, 1 g box, 2 L sphere, 3 O disc+rand y, 4 t ring
        public int shape = LarpGfx.SH_F;   // ti.Q
        public int atlas = 0;              // ti.p: 0 effects.png, 1 bloom.png, 3 hitfx.png
        public boolean additive = true;    // ti.x == ti.d.l
        public int alphaCurve = 1;         // ti.D (u9.u.r = SMOOTH)
        public int sizeCurve = 3;          // ti.W (u9.o.I = pop)
        public int count = 8;              // ti.G
        public int color1 = -1;            // ti.l
        public int color2 = -1;            // ti.b
        public int source;                 // ti.t
        public double lifeMin = 0.3, lifeMax = 0.65;       // ti.i / ti.B
        public double sizeMin = 0.04, sizeMax = 0.1;       // ti.M / ti.F
        public double extX = 1.0, extY = 1.0, extZ = 1.0;  // ti.E / ti.A / ti.h
        public double speed = 0.7;         // ti.O
        public double xzMul = 1.0;         // ti.r
        public double velY0 = 0.3;         // ti.d
        public double gravity = 0.4;       // ti.R
        public double drag = 1.2;          // ti.j
        public double velX0, velX1, velZ0, velY1; // ti.y ti.o ti.c ti.g
        public double wobble = 0.2;        // ti.v
        public double swirl;               // ti.X
        public double spinMin = Double.NaN;// ti.P
        public double spinRange = 3.0;     // ti.w
        public double delay;               // ti.J
        public double travelV, travelS;    // ti.C / ti.q
        public double period = 5.0;        // ti.e
        public int maxPerSource = 2048;    // ti.f
        public double range = Double.NaN;  // ti.k
        public boolean noSwirlMotion;      // ti.T (straight motion)
        public boolean rainbow;            // ti.V
        public double alphaPow = 1.0;      // ti.H
        public boolean bloom = true;       // ti.a
        public double ringMaxRadius = 1.0; // ti.Z
        public double ringThickness = 0.035; // ti.I
        public V3 ringNormal = new V3(0.0, 1.0, 0.0); // ti.m
        public double groundY = Double.NaN;// ti.S
        public boolean bounceGround;       // ti.K != ti.y.w
    }

    private static final class P {
        double x, y, z, px, py, pz;
        double vx, vy, vz;
        double age, life, size;
        double spin, spinRate, phase, phaseNow;
        double rotPitch, rotRoll, velPitch, velRoll;
        double travelV, travelS, omega, qx, qy, qz;
        double gravity, drag, wobble, swirlCos, swirlSin;
        double ringRadius, ringThick, nx, ny, nz, groundY;
        int alphaCurve, sizeCurve, shape, atlas, color1, color2, src, rainbowIdx;
        boolean additive, bloom, rainbow, straight, bounce, landed;
        double alphaPow, range2;
    }

    private static final class R {
        double x, y, z, dist2, size, ringRadius, ringThick;
        double spin, rotPitch, rotRoll, flutter;
        double vx, vy, vz, nx, ny, nz;
        int color, shape, atlas;
        boolean additive;
    }

    private static final int CAP = 2048;
    private final P[] ps = new P[CAP];
    private int n;
    private final Random rnd = new Random();
    public int limit = CAP;
    public double defaultRange = 64.0;

    public LarpParticles() {
        for (int i = 0; i < CAP; i++) ps[i] = new P();
    }

    public int size() { return n; }
    public void clear() { n = 0; }

    public int countSource(int src) {
        int c = 0;
        for (int i = 0; i < n; i++) if (ps[i].src == src) c++;
        return c;
    }

    private double rr(double a, double b) { return a + rnd.nextDouble() * (b - a); }

    private void remove(int i) {
        P t = ps[i];
        ps[i] = ps[--n];
        ps[n] = t;
    }

    /** gd.V */
    public void emit(double cx, double cy, double cz, Params t) {
        int cap = (int) LarpGfx.clamp(limit, 0, CAP);
        int perSource = t.maxPerSource < CAP ? countSource(t.source) : 0;
        int maxSrc = (int) LarpGfx.clamp(t.maxPerSource, 0, CAP);
        int rainIdx = t.rainbow ? countSource(t.source) : 0;
        double sc = Math.cos(t.swirl * 0.05), ss = Math.sin(t.swirl * 0.05);
        for (int i = 0; i < (int) LarpGfx.clamp(t.count, 0, CAP) && n < cap && perSource++ < maxSrc; i++) {
            P p = ps[n++];
            p.rainbowIdx = rainIdx++;
            double d4 = rr(0.0, Math.PI * 2);
            double d5 = Math.sqrt(rnd.nextDouble());
            double d6 = rr(-0.5, 0.5);
            double d7 = 0.0, d8 = 0.0;
            switch (t.spawnMode) {
                case 1: d7 = rr(-0.5, 0.5); d8 = rr(-0.5, 0.5); break;
                case 2: {
                    double d9 = rr(-1.0, 1.0);
                    double d10 = Math.cbrt(rnd.nextDouble()) * 0.5;
                    double d11 = Math.sqrt(1.0 - d9 * d9) * d10;
                    d7 = Math.cos(d4) * d11; d8 = Math.sin(d4) * d11; d6 = d9 * d10;
                    break;
                }
                case 3: d7 = Math.cos(d4) * d5 * 0.5; d8 = Math.sin(d4) * d5 * 0.5; break;
                case 4: d7 = Math.cos(d4) * 0.5; d8 = Math.sin(d4) * 0.5; d6 = 0.0; break;
                default: d6 = 0.0;
            }
            p.x = p.px = cx + d7 * t.extX;
            p.y = p.py = cy + d6 * t.extY;
            p.z = p.pz = cz + d8 * t.extZ;
            p.vx = rr(-1.0, 1.0) * t.speed * t.xzMul + t.velX0 + t.velX1;
            p.vz = rr(-1.0, 1.0) * t.speed * t.xzMul + t.velZ0;
            p.vy = rr(t.noSwirlMotion ? -1.0 : -0.4, 1.0) * t.speed + t.velY0 + t.velY1;
            p.age = -Math.max(0.0, t.delay);
            p.life = Math.max(0.05, rr(t.lifeMin, t.lifeMax));
            p.size = Math.max(0.001, rr(t.sizeMin, t.sizeMax));
            if (t.bounceGround && Double.isFinite(t.groundY)) {
                p.y = p.py = Math.max(p.y, t.groundY + p.size * 1.2 + 0.002);
            }
            p.spin = d4;
            p.spinRate = rr(Double.isFinite(t.spinMin) ? t.spinMin : -t.spinRange, t.spinRange);
            p.straight = t.noSwirlMotion;
            p.rainbow = t.rainbow;
            p.alphaPow = t.alphaPow;
            p.phase = p.phaseNow = rr(0.0, Math.PI * 2);
            p.travelV = t.travelV;
            p.travelS = t.travelS;
            p.omega = Math.PI * 2 / Math.max(0.05, t.period);
            p.qx = p.qy = p.qz = 0.0;
            if (p.travelV != 0.0 || p.travelS != 0.0) {
                p.qx = Math.sin(p.phaseNow * 0.83) * p.travelS;
                p.qy = Math.sin(p.phaseNow) * p.travelV;
                p.qz = Math.cos(p.phaseNow * 0.67) * p.travelS;
                p.x += p.qx; p.px = p.x;
                p.y += p.qy; p.py = p.y;
                p.z += p.qz; p.pz = p.z;
            }
            p.gravity = t.gravity;
            p.drag = Math.exp(-Math.max(0.0, t.drag) * 0.05);
            p.wobble = t.wobble;
            p.swirlCos = sc;
            p.swirlSin = ss;
            p.alphaCurve = t.alphaCurve;
            p.sizeCurve = t.sizeCurve;
            p.additive = t.additive;
            p.color1 = t.shape == LarpGfx.SH_M ? t.color1 : LarpGfx.mix(t.color1, t.color2, rnd.nextDouble() * 0.35);
            p.color2 = t.color2;
            p.bloom = t.bloom;
            p.shape = t.shape;
            p.atlas = t.atlas;
            p.src = t.source;
            p.ringRadius = t.ringMaxRadius;
            p.ringThick = t.ringThickness;
            p.nx = t.ringNormal.x; p.ny = t.ringNormal.y; p.nz = t.ringNormal.z;
            p.groundY = t.groundY;
            p.bounce = t.bounceGround;
            p.landed = false;
            if (p.shape == LarpGfx.SH_M || p.shape == LarpGfx.SH_N) {
                p.rotPitch = rr(0.0, Math.PI * 2);
                p.rotRoll = rr(0.0, Math.PI * 2);
                p.velPitch = rr(-2.4, 2.4);
                p.velRoll = rr(-1.8, 1.8);
            } else {
                p.rotPitch = p.rotRoll = p.velPitch = p.velRoll = 0.0;
            }
            p.range2 = Double.isFinite(t.range) ? Math.max(0.0, t.range) : Math.max(0.0, defaultRange);
            p.range2 *= p.range2;
        }
    }

    /** gd.o : one 20 Hz step, speed multiplier. */
    public void tick(double speed) {
        int i = 0;
        while (i < n) {
            P p = ps[i];
            p.age += 0.05;
            if (p.age >= p.life) { remove(i); continue; }
            p.px = p.x; p.py = p.y; p.pz = p.z;
            if (p.age >= 0.0 && p.shape != LarpGfx.SH_D && !p.landed) {
                if (p.straight) {
                    p.x += p.vx * 0.05 * speed;
                    p.y += p.vy * 0.05 * speed;
                    p.z += p.vz * 0.05 * speed;
                    p.vx *= p.drag;
                    p.vz *= p.drag;
                    p.vy = (p.vy - p.gravity * 0.05) * p.drag;
                    i++;
                    continue;
                }
                double d3 = p.phase + p.age * 3.0;
                double ox = p.vx, oz = p.vz;
                p.vx = (ox * p.swirlCos - oz * p.swirlSin) * p.drag;
                p.vz = (ox * p.swirlSin + oz * p.swirlCos) * p.drag;
                p.vy = (p.vy - p.gravity * 0.05) * p.drag;
                if (p.wobble != 0.0 || p.vx != 0.0 || p.vy != 0.0 || p.vz != 0.0) {
                    p.x += (p.vx + Math.sin(d3) * p.wobble) * 0.05 * speed;
                    p.y += (p.vy + Math.cos(d3 * 1.3) * p.wobble * 0.4) * 0.05 * speed;
                    p.z += (p.vz + Math.cos(d3 * 0.83) * p.wobble) * 0.05 * speed;
                }
                if (p.travelV != 0.0 || p.travelS != 0.0) {
                    p.phaseNow += 0.05 * speed * p.omega;
                    double a = Math.sin(p.phaseNow * 0.83) * p.travelS;
                    double b = Math.sin(p.phaseNow) * p.travelV;
                    double c = Math.cos(p.phaseNow * 0.67) * p.travelS;
                    p.x += a - p.qx; p.y += b - p.qy; p.z += c - p.qz;
                    p.qx = a; p.qy = b; p.qz = c;
                }
                // Ground bounce / settle for Heavy shards (gd.Q)
                if (p.bounce && Double.isFinite(p.groundY)) {
                    double floor = p.groundY + (p.shape == LarpGfx.SH_N ? p.size * 0.7 : 0.015);
                    if (p.y <= floor && p.vy < 0.0) {
                        p.y = floor;
                        if (-p.vy < 0.55) {
                            p.landed = true;
                            p.vx = p.vy = p.vz = 0.0;
                            p.spin += p.age * p.spinRate;
                            p.rotPitch += p.age * p.velPitch;
                            p.rotRoll += p.age * p.velRoll;
                            p.spinRate = p.velPitch = p.velRoll = 0.0;
                        } else {
                            p.vy = -p.vy * 0.38 * 0.72;
                            p.vx *= 0.72;
                            p.vz *= 0.72;
                        }
                    }
                }
            }
            i++;
        }
    }

    private static final Comparator<R> FAR_FIRST = new Comparator<R>() {
        @Override public int compare(R a, R b) { return Double.compare(b.dist2, a.dist2); }
    };

    private final R[] rs = new R[CAP];

    /** gd.c + gd.v : prepare and draw. Call inside LarpGfx.beginWorld(). */
    public void render(Cam cam, float partial, double time) {
        int m = 0;
        boolean anyNormal = false;
        for (int i = 0; i < n; i++) {
            P p = ps[i];
            double age = p.age + (double) partial * 0.05;
            if (age < 0.0) continue;
            double x = p.px + (p.x - p.px) * partial, y = p.py + (p.y - p.py) * partial, z = p.pz + (p.z - p.pz) * partial;
            double dx = x - cam.pos.x, dy = y - cam.pos.y, dz = z - cam.pos.z;
            double dist2 = dx * dx + dy * dy + dz * dz;
            if (dist2 > p.range2) continue;
            double t = LarpGfx.clamp(age / p.life, 0.0, 1.0);
            double size = p.size * LarpGfx.sizeCurve(p.sizeCurve, t);
            int c = p.rainbow ? LarpGfx.rainbow(time, p.rainbowIdx) : LarpGfx.mix(p.color1, p.color2, t);
            double a = p.alphaPow == 1.0 ? LarpGfx.alphaCurve(p.alphaCurve, t) : Math.pow(LarpGfx.alphaCurve(p.alphaCurve, t), p.alphaPow);
            int col = p.straight ? ((c & 0xFFFFFF) | (int) LarpGfx.clamp(Math.round((double) (c >>> 24) * a), 0, 255) << 24) : LarpGfx.mulAlpha(c, a);
            if ((col >>> 24) == 0) continue;
            R r = rs[m];
            if (r == null) r = rs[m] = new R();
            m++;
            r.x = x; r.y = y; r.z = z; r.dist2 = dist2;
            r.size = Math.abs(size);
            r.ringRadius = p.shape == LarpGfx.SH_D ? p.ringRadius * (1.0 - Math.pow(1.0 - t, 3.0)) : r.size;
            r.ringThick = p.ringThick;
            r.nx = p.nx; r.ny = p.ny; r.nz = p.nz;
            r.spin = p.spin + age * p.spinRate;
            r.rotPitch = p.rotPitch + age * p.velPitch;
            r.rotRoll = p.rotRoll + age * p.velRoll;
            r.flutter = p.phase + age * 4.0;
            r.vx = p.vx; r.vy = p.vy; r.vz = p.vz;
            r.color = col; r.shape = p.shape; r.atlas = p.atlas; r.additive = p.additive;
            if (!p.additive) anyNormal = true;
        }
        if (m == 0) return;
        if (anyNormal) Arrays.sort(rs, 0, m, FAR_FIRST);
        boolean open = false, lastAdd = false;
        int lastAtlas = -1;
        for (int i = 0; i < m; i++) {
            R r = rs[i];
            if (r.shape == LarpGfx.SH_D || r.shape == LarpGfx.SH_M || r.shape == LarpGfx.SH_N) {
                if (open) { LarpGfx.spriteEnd(); open = false; }
                LarpGfx.blend(r.additive);
                if (r.shape == LarpGfx.SH_D) {
                    LarpGfx.drawRingOriented(cam.pos, r.x, r.y, r.z, r.ringRadius, r.ringThick, r.color, r.nx, r.ny, r.nz);
                } else if (r.shape == LarpGfx.SH_M) {
                    LarpGfx.drawCashBill(cam.pos, r.x, r.y, r.z, r.size, r.spin, r.rotPitch, r.rotRoll, r.flutter, r.color);
                } else {
                    LarpGfx.drawHeavyShard(cam.pos, r.x, r.y, r.z, r.size, r.spin, r.rotPitch, r.rotRoll, r.color);
                }
                continue;
            }
            if (!open || r.additive != lastAdd || r.atlas != lastAtlas) {
                if (open) LarpGfx.spriteEnd();
                LarpGfx.spriteBegin(r.atlas, r.additive);
                open = true;
                lastAdd = r.additive;
                lastAtlas = r.atlas;
            }
            LarpGfx.sprite(cam, r.x, r.y, r.z, r.size, r.spin, r.color, r.shape, r.vx, r.vy, r.vz);
        }
        if (open) LarpGfx.spriteEnd();
    }
}
