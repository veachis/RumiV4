package gg.vape.module.render.larp;

import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * CPU port of LarpClient shaders/jump/jumpring.fsh (all 7 JumpFX circle styles). The fragment function is evaluated
 * per texel into a premultiplied RGBA texture which is drawn on a ground quad, exactly mirroring the GLSL math.
 */
public final class JumpRing {
    private JumpRing() {}

    private static final int RES = 128;
    private static final double TAU = 6.2831853;
    private static int tex = -1;
    private static ByteBuffer buf;

    private static double fract(double x) { return x - Math.floor(x); }
    private static double sstep(double e0, double e1, double x) {
        double t = LarpGfx.clamp((x - e0) / (e1 - e0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }
    private static double step(double e, double x) { return x < e ? 0.0 : 1.0; }
    private static double mix(double a, double b, double t) { return a * (1.0 - t) + b * t; }
    private static double mod(double x, double y) { return x - y * Math.floor(x / y); }
    private static double hash11(double p) { p = fract(p * 0.1031); p *= p + 33.33; p *= p + p; return fract(p); }
    private static double ring(double r, double R, double w) { double x = (r - R) / w; return Math.exp(-x * x); }

    private static double sdTri(double px, double py, double s) {
        double k = 1.7320508;
        px = Math.abs(px) - s;
        py = py + s / k;
        if (px + k * py > 0.0) {
            double nx = (px - k * py) / 2.0, ny = (-k * px - py) / 2.0;
            px = nx; py = ny;
        }
        px -= LarpGfx.clamp(px, -2.0 * s, 0.0);
        return -Math.sqrt(px * px + py * py) * Math.signum(py);
    }

    /** returns premultiplied rgb in out[0..2], alpha in out[3] (before vColor.a). */
    private static void shade(int style, double ux, double uy, double p, double seed, double time, double[] c1, double[] c2, double[] out) {
        out[0] = out[1] = out[2] = out[3] = 0.0;
        double r = Math.sqrt(ux * ux + uy * uy);
        if (r > 1.25) return;
        p = LarpGfx.clamp(p, 0.0, 1.0);
        double ang = Math.atan2(uy, ux);
        double life = Math.pow(1.0 - p, 1.4) * sstep(0.0, 0.06, p);
        double[] col = new double[3];
        double a = 0.0;

        if (style == 1) {
            double e = 1.0 - Math.pow(1.0 - p, 3.0);
            double R = mix(0.08, 0.97, e);
            double w = 0.018 + 0.05 * p;
            double front = ring(r, R, w);
            double trail = sstep(R, R - 0.45, r) * step(r, R) * (1.0 - p) * 0.4;
            double streak = Math.pow(0.5 + 0.5 * Math.sin(ang * 23.0 + seed * 10.0), 8.0) * sstep(R, R - 0.25, r) * step(r, R);
            for (int i = 0; i < 3; i++) {
                col[i] = mix(c1[i], 1.0, 0.55) * front * 1.6 + c1[i] * trail + c2[i] * streak * 0.5 * (1.0 - p);
            }
        } else if (style == 2) {
            double grow = sstep(0.0, 0.25, p);
            double rot = time * 0.6 + seed * TAU;
            double aw = fract((ang + rot) / TAU);
            double px = 0.012;
            double outer = sstep(px * 1.6, 0.0, Math.abs(r - 0.93)) + sstep(px, 0.0, Math.abs(r - 0.86)) * 0.8;
            double inner = sstep(px, 0.0, Math.abs(r - 0.52));
            double seg = Math.floor(aw * 36.0);
            double glyph = step(0.35, hash11(seg + Math.floor(seed * 50.0))) * step(0.875, r) * step(r, 0.915)
                    * step(0.15, fract(aw * 36.0)) * step(fract(aw * 36.0), 0.85);
            double ticks = step(0.86, r) * step(r, 0.93) * sstep(0.08, 0.0, Math.abs(fract(aw * 72.0) - 0.5) - 0.42) * 0.6;
            double cr = Math.cos(-rot * 1.5), sr = Math.sin(-rot * 1.5);
            double qx = cr * ux + sr * uy, qy = -sr * ux + cr * uy;
            double star = Math.min(Math.abs(sdTri(qx, qy, 0.44)), Math.abs(sdTri(-qx, -qy, 0.44)));
            double lines = sstep(px * 1.2, 0.0, star) * step(r, 0.55);
            double reveal = step(aw, grow);
            double shape = (outer + glyph * 0.9 + ticks + inner + lines) * reveal;
            double fill = sstep(0.93, 0.0, r) * 0.08;
            double m = sstep(0.4, 0.95, r);
            for (int i = 0; i < 3; i++) col[i] = mix(c1[i], c2[i], m) * (shape * 1.3 + fill);
            a = fill * 0.5;
        } else if (style == 3) {
            double open = 1.0 - Math.pow(1.0 - sstep(0.0, 0.55, p), 3.0);
            double rot = time * 0.35 + seed * TAU + open * 0.8;
            double shape = 0.0;
            for (int layer = 0; layer < 2; layer++) {
                double fl = layer;
                double n = 6.0 + 6.0 * fl;
                double len = (0.9 - 0.32 * fl) * open;
                double aa = ang + rot * (fl == 0.0 ? 1.0 : -1.3) + fl * 0.26;
                double sector = mod(aa, TAU / n) - TAU / n * 0.5;
                double qx = Math.cos(sector) * r, qy = Math.sin(sector) * r;
                double ex = (qx - len * 0.5) / (len * 0.5 + 1e-3), ey = qy / (0.16 * len + 0.02);
                double petal = Math.sqrt(ex * ex + ey * ey);
                double outline = sstep(0.12, 0.0, Math.abs(petal - 1.0)) * step(0.02, qx);
                double fill = sstep(1.0, 0.2, petal) * 0.18;
                shape += (outline + fill) * (1.0 - fl * 0.35);
            }
            double core = Math.exp(-r * r * 60.0) * (1.0 - p);
            double rim = ring(r, 0.93 * open, 0.012) * 0.8;
            double m = sstep(0.1, 0.9, r);
            for (int i = 0; i < 3; i++) {
                col[i] = mix(c1[i], c2[i], m) * (shape * 1.25 + rim) + mix(c1[i], 1.0, 0.7) * core * 1.2;
            }
        } else if (style == 4) {
            double e = 1.0 - Math.pow(1.0 - sstep(0.0, 0.35, p), 3.0);
            double R = 0.5 * e;
            double band = ring(r, R, 0.022);
            double rays = 0.0;
            for (int k = 0; k < 2; k++) {
                double n = k == 0 ? 24.0 : 37.0;
                double jitter = hash11(Math.floor((ang + 3.1416) / TAU * n) + seed * 40.0 + k * 9.0);
                double spoke = Math.pow(0.5 + 0.5 * Math.cos(ang * n + seed * 6.0 + k * 1.3), 18.0);
                double reach = R + (0.25 + 0.4 * jitter) * e * (0.8 + 0.2 * Math.sin(time * 6.0 + jitter * 20.0));
                rays += spoke * sstep(reach, R, r) * step(R, r) * (k == 0 ? 1.0 : 0.6);
            }
            double glow = Math.exp(-Math.pow((r - R) * 5.0, 2.0)) * 0.25;
            double m = sstep(R, R + 0.5, r);
            for (int i = 0; i < 3; i++) {
                col[i] = mix(c1[i], 1.0, 0.6) * band * 1.6 + mix(c1[i], c2[i], m) * (rays * 1.1 + glow);
            }
        } else if (style == 5) {
            double inP = sstep(0.0, 0.45, p), outP = sstep(0.45, 1.0, p);
            double twist = 6.0 * (1.0 - inP) + 1.5;
            double spin = time * 2.5 + seed * TAU;
            double arms = 0.0;
            for (int k = 0; k < 2; k++) {
                double s = Math.sin((ang * 3.0 + Math.log(r + 0.03) * twist * (k == 0 ? 1.0 : -1.0)) - spin * (k == 0 ? 1.0 : 0.7));
                arms += Math.pow(0.5 + 0.5 * s, 10.0) * (k == 0 ? 1.0 : 0.5);
            }
            double reachIn = mix(1.0, 0.25, inP);
            arms *= sstep(reachIn, reachIn - 0.35, r) * (1.0 - outP);
            double core = Math.exp(-r * r / (0.01 + 0.04 * inP)) * inP * (1.0 - outP);
            double burstR = 0.1 + 0.9 * (1.0 - Math.pow(1.0 - outP, 3.0));
            double burst = ring(r, burstR, 0.03 + 0.04 * outP) * step(0.001, outP) * (1.0 - outP);
            double m = sstep(0.8, 0.1, r);
            for (int i = 0; i < 3; i++) {
                col[i] = mix(c2[i], c1[i], m) * arms * 1.2 + mix(c1[i], 1.0, 0.7) * (core * 1.5 + burst * 1.4);
            }
        } else if (style == 6) {
            double e = 1.0 - Math.pow(1.0 - p, 2.4);
            double R = mix(0.06, 0.94, e);
            double split = 0.035 + 0.06 * p;
            double ringA = ring(r, R, 0.02), ringB = ring(r, R - split, 0.02), ringC = ring(r, R - split * 2.0, 0.025);
            double glitter = step(0.93, hash11(Math.floor(ang * 40.0) + Math.floor(time * 12.0) + seed * 70.0)) * ring(r, R, 0.045);
            double inner = sstep(R - split * 2.0, 0.0, r) * 0.06 * (1.0 - p);
            for (int i = 0; i < 3; i++) {
                double mid = mix(c1[i], c2[i], 0.5);
                col[i] = c1[i] * ringA * 1.4 + mid * ringB * 1.0 + c2[i] * ringC * 1.2 + glitter * 1.4 + mid * inner;
            }
        } else {
            for (int i = 0; i < 3; i++) col[i] = 0.0;
            for (int n = 0; n < 3; n++) {
                double k = n * 0.16;
                double pk = LarpGfx.clamp((p - k) / (1.0 - k), 0.0, 1.0);
                double e = 1.0 - Math.pow(1.0 - pk, 2.2);
                double R = mix(0.05, 0.95, e);
                double amp = (1.0 - pk) * step(0.0001, pk) * (1.0 - n * 0.25);
                double rg = ring(r, R, 0.03 + 0.03 * pk) * amp * 1.3;
                for (int i = 0; i < 3; i++) col[i] += mix(c1[i], c2[i], n * 0.5) * rg;
            }
            double sm = sstep(0.6, 0.0, r) * (1.0 - p) * 0.12;
            for (int i = 0; i < 3; i++) col[i] += c1[i] * sm;
        }

        double edgeFade = sstep(1.25, 1.08, r);
        out[0] = col[0] * life * edgeFade;
        out[1] = col[1] * life * edgeFade;
        out[2] = col[2] * life * edgeFade;
        out[3] = a * life * edgeFade;
    }

    /**
     * Draw one ring on the ground plane. cx/cy/cz are camera-relative. radius is the world half extent of uv = 1.
     * c1/c2 are ARGB. intensity scales rgb (premultiplied glow).
     */
    public static void draw(int style, double p, double seed, double time, int c1, int c2, double cx, double cy, double cz, double radius, double intensity, boolean throughWalls) {
        if (buf == null) buf = BufferUtils.createByteBuffer(RES * RES * 4);
        double[] a = new double[]{(c1 >> 16 & 0xFF) / 255.0, (c1 >> 8 & 0xFF) / 255.0, (c1 & 0xFF) / 255.0};
        double[] b = new double[]{(c2 >> 16 & 0xFF) / 255.0, (c2 >> 8 & 0xFF) / 255.0, (c2 & 0xFF) / 255.0};
        double[] o = new double[4];
        buf.clear();
        for (int y = 0; y < RES; y++) {
            for (int x = 0; x < RES; x++) {
                double ux = ((x + 0.5) / RES * 2.0 - 1.0) * 1.25;
                double uy = ((y + 0.5) / RES * 2.0 - 1.0) * 1.25;
                shade(style, ux, uy, p, seed, time, a, b, o);
                buf.put((byte) (int) LarpGfx.clamp(o[0] * intensity * 255.0, 0.0, 255.0));
                buf.put((byte) (int) LarpGfx.clamp(o[1] * intensity * 255.0, 0.0, 255.0));
                buf.put((byte) (int) LarpGfx.clamp(o[2] * intensity * 255.0, 0.0, 255.0));
                buf.put((byte) (int) LarpGfx.clamp(o[3] * intensity * 255.0, 0.0, 255.0));
            }
        }
        buf.flip();
        if (tex < 0) {
            tex = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, 33071);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, 33071);
        }
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, RES, RES, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        // TRANSLUCENT_PREMULTIPLIED_ALPHA
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        if (throughWalls) GL11.glDisable(GL11.GL_DEPTH_TEST); else GL11.glEnable(GL11.GL_DEPTH_TEST);
        double ca = (c1 >>> 24) / 255.0;
        GL11.glColor4f((float) ca, (float) ca, (float) ca, (float) ca);
        double e = radius * 1.25;
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0f, 0f); GL11.glVertex3d(cx - e, cy + 0.02, cz - e);
        GL11.glTexCoord2f(1f, 0f); GL11.glVertex3d(cx + e, cy + 0.02, cz - e);
        GL11.glTexCoord2f(1f, 1f); GL11.glVertex3d(cx + e, cy + 0.02, cz + e);
        GL11.glTexCoord2f(0f, 1f); GL11.glVertex3d(cx - e, cy + 0.02, cz + e);
        GL11.glEnd();
        if (throughWalls) GL11.glEnable(GL11.GL_DEPTH_TEST);
    }
}
