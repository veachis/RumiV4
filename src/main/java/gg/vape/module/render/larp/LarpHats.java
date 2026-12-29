package gg.vape.module.render.larp;

import gg.vape.Vape;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import javax.imageio.ImageIO;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/**
 * 1:1 port of LarpClient ChinaHat geometry and texture engines:
 * - ge.java (Cone)
 * - jb.java (Kippah)
 * - w_.java (Crown)
 * - ut.java (Halo)
 * - bl.java (Horns HRN1 mesh + dynamic recolor texture)
 * - g7.java (Horns 288-particle rising flame engine)
 * - tb.java (Dominus HRN1 mesh + texture)
 */
public final class LarpHats {
    private LarpHats() {}

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static float clampF(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static int clampI(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static void emitHeadVertex(double mx, double my, double mz, int argb) {
        LarpGfx.glColorARGB(argb);
        // ModelBiped.bipedHead space -> upright head space at neck pivot: (mx, -my, mz)
        GL11.glVertex3d(mx, -my, mz);
    }

    private static void emitHeadTexVertex(double mx, double my, double mz, float u, float v, int argb) {
        LarpGfx.glColorARGB(argb);
        GL11.glTexCoord2f(u, v);
        GL11.glVertex3d(mx, -my, mz);
    }

    // Transform viewer position (in world relative to neck pivot) into ModelBiped.bipedHead local space
    public static float[] viewerInHeadSpace(double relCamX, double relCamY, double relCamZ, float yawDeg, float pitchDeg) {
        double theta = Math.toRadians(180.0 - yawDeg);
        double ct = Math.cos(theta);
        double st = Math.sin(theta);
        double ux = relCamX * ct - relCamZ * st;
        double pz = relCamX * st + relCamZ * ct;
        double pr = Math.toRadians(pitchDeg);
        double cp = Math.cos(pr);
        double sp = Math.sin(pr);
        double uy = relCamY * cp - pz * sp;
        double uz = relCamY * sp + pz * cp;
        return new float[]{(float) ux, (float) (-uy), (float) uz};
    }

    public static double[] headToWorldOffset(double mx, double my, double mz, float yawDeg, float pitchDeg) {
        double ux = mx;
        double uy = -my;
        double uz = mz;
        double pr = Math.toRadians(pitchDeg);
        double cp = Math.cos(pr);
        double sp = Math.sin(pr);
        double py = uy * cp + uz * sp;
        double pz = -uy * sp + uz * cp;
        double theta = Math.toRadians(180.0 - yawDeg);
        double ct = Math.cos(theta);
        double st = Math.sin(theta);
        double wx = ux * ct + pz * st;
        double wz = -ux * st + pz * ct;
        return new double[]{wx, py, wz};
    }

    // =========================================================================
    // 1. CONE (ge.java + f1.y)
    // =========================================================================
    private static final class ConeVert {
        final double x, rise, z, radius, light;
        ConeVert(double x, double rise, double z, double radius, double light) {
            this.x = x;
            this.rise = rise;
            this.z = z;
            this.radius = radius;
            this.light = light;
        }
    }

    private static final class ConeQuad {
        final ConeVert a, b, c, d;
        final boolean brim;
        ConeQuad(ConeVert a, ConeVert b, ConeVert c, ConeVert d, boolean brim) {
            this.a = a;
            this.b = b;
            this.c = c;
            this.d = d;
            this.brim = brim;
        }
    }

    private static final List<ConeQuad> CONE_QUADS;
    private static final double[] CONE_COS = new double[65];
    private static final double[] CONE_SIN = new double[65];

    static {
        for (int i = 0; i <= 64; ++i) {
            CONE_COS[i] = Math.cos((double) i * Math.PI * 2.0 / 64.0);
            CONE_SIN[i] = Math.sin((double) i * Math.PI * 2.0 / 64.0);
        }
        ArrayList<ConeQuad> list = new ArrayList<ConeQuad>();
        for (int n = 0; n < 3; ++n) {
            double d2 = (double) n / 3.0;
            double d3 = (double) (n + 1) / 3.0;
            for (int i = 0; i < 64; ++i) {
                list.add(new ConeQuad(
                        coneVert(d2, i, 1.0 - d2),
                        coneVert(d3, i, 1.0 - d3),
                        coneVert(d3, i + 1, 1.0 - d3),
                        coneVert(d2, i + 1, 1.0 - d2),
                        false));
            }
        }
        for (int n = 0; n < 64; ++n) {
            list.add(new ConeQuad(
                    coneVert(0.96, n, -0.022),
                    coneVert(1.0, n, 0.0),
                    coneVert(1.0, n + 1, 0.0),
                    coneVert(0.96, n + 1, -0.022),
                    true));
        }
        CONE_QUADS = list;
    }

    private static ConeVert coneVert(double r, int idx, double rise) {
        double a = (double) idx * Math.PI * 2.0 / 64.0;
        double c = Math.cos(a);
        double s = Math.sin(a);
        double light = 0.76 + 0.18 * Math.max(0.0, -0.6 * c + 0.8 * s);
        return new ConeVert(c * r, rise, s * r, r, light);
    }

    private static int shadeColor(int argb, double mul) {
        return (argb & 0xFF000000)
                | ((int) ((double) (argb >>> 16 & 0xFF) * mul) << 16)
                | ((int) ((double) (argb >>> 8 & 0xFF) * mul) << 8)
                | (int) ((double) (argb & 0xFF) * mul);
    }

    private static void emitConeVert(ConeVert u, boolean brim, double radius, double height, double offset, int topC, int rimC, double lit) {
        int c = brim ? shadeColor(rimC, 0.58 * lit) : shadeColor(LarpGfx.lerpColor(topC, rimC, u.radius), u.light * lit);
        emitHeadVertex(u.x * radius, -0.5 - offset - u.rise * height, u.z * radius, c);
    }

    private static void emitConeRing(double radius, double offset, double halfW, int color) {
        double y = -0.503 - offset;
        for (int i = 0; i < 64; ++i) {
            emitHeadVertex(CONE_COS[i] * (radius - halfW), y, CONE_SIN[i] * (radius - halfW), color);
            emitHeadVertex(CONE_COS[i] * (radius + halfW), y, CONE_SIN[i] * (radius + halfW), color);
            emitHeadVertex(CONE_COS[i + 1] * (radius + halfW), y, CONE_SIN[i + 1] * (radius + halfW), color);
            emitHeadVertex(CONE_COS[i + 1] * (radius - halfW), y, CONE_SIN[i + 1] * (radius - halfW), color);
        }
    }

    public static void renderCone(double radius, double height, double offset, int topColor, int rimColor, boolean outline, double lit) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        LarpGfx.blendTranslucent();
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < CONE_QUADS.size(); ++i) {
            ConeQuad q = CONE_QUADS.get(i);
            emitConeVert(q.a, q.brim, radius, height, offset, topColor, rimColor, lit);
            emitConeVert(q.b, q.brim, radius, height, offset, topColor, rimColor, lit);
            emitConeVert(q.c, q.brim, radius, height, offset, topColor, rimColor, lit);
            emitConeVert(q.d, q.brim, radius, height, offset, topColor, rimColor, lit);
        }
        GL11.glEnd();
        if (outline) {
            LarpGfx.blendAdditive();
            GL11.glBegin(GL11.GL_QUADS);
            emitConeRing(radius, offset, 0.014, LarpGfx.mulAlpha(rimColor, 0.22));
            emitConeRing(radius, offset, 0.004, LarpGfx.lerpColor(rimColor, (rimColor & 0xFF000000) | 0xFFFFFF, 0.52));
            GL11.glEnd();
            LarpGfx.blendTranslucent();
        }
    }

    // =========================================================================
    // 2. KIPPAH (jb.java)
    // =========================================================================
    private static final class KipVert {
        final double x, rise, z, light;
        KipVert(double x, double rise, double z, double light) {
            this.x = x;
            this.rise = rise;
            this.z = z;
            this.light = light;
        }
    }

    private static final class KipQuad {
        final KipVert a, b, c, d;
        final boolean symbol, hem;
        KipQuad(KipVert a, KipVert b, KipVert c, KipVert d, boolean symbol, boolean hem) {
            this.a = a;
            this.b = b;
            this.c = c;
            this.d = d;
            this.symbol = symbol;
            this.hem = hem;
        }
    }

    private static double cachedKipR = Double.NaN, cachedKipH = Double.NaN, cachedKipO = Double.NaN;
    private static List<KipQuad> cachedKipQuads;

    private static double[] kipProfile(double d2) {
        double d3 = 0.222;
        double d4 = Math.signum(d2);
        double d5 = Math.abs(d2);
        if (d5 <= d3) {
            return new double[]{d2, 0.0, 0.0, 1.0};
        }
        double d6 = d5 - d3;
        double d7 = 0.0439822971502571;
        if (d6 <= d7) {
            double d8 = d6 / 0.028;
            return new double[]{d4 * (d3 + 0.028 * Math.sin(d8)), 0.028 * (Math.cos(d8) - 1.0), d4 * Math.sin(d8), Math.cos(d8)};
        }
        return new double[]{d4 * 0.25, -0.028 - (d6 - d7), d4, 0.0};
    }

    private static double[] kipEval(double d2, double d3, double d4, double d5, double d6, double d7) {
        double d8 = Math.min(1.0, Math.hypot(d2, d3));
        double[] dArray = kipProfile(d2 * d4);
        double[] dArray2 = kipProfile(0.085 + d3 * d4);
        double d9 = dArray[2];
        double d10 = dArray[3] * dArray2[3];
        double d11 = dArray2[2];
        double d12 = Math.sqrt(d9 * d9 + d10 * d10 + d11 * d11);
        double d13 = d5 * Math.max(0.0, 1.0 - d8 * d8) * dArray[3] * dArray2[3];
        double d14 = 0.0315 + d6 + d13 + d7;
        d9 /= d12;
        d10 /= d12;
        d11 /= d12;
        return new double[]{dArray[0] + d9 * d14, dArray[1] + dArray2[1] + d10 * d14, dArray2[0] + d11 * d14, d9, d10, d11, d8};
    }

    private static double kipLight(double nx, double ny, double nz) {
        return 0.66 + 0.3 * Math.max(0.0, ny) + 0.14 * Math.max(0.0, nx * -0.5 + nz * -0.3 + ny * 0.6);
    }

    private static KipVert kipV(double a, double rFrac, double rad, double h, double off, double lMul) {
        double[] e = kipEval(rFrac * Math.cos(a), rFrac * Math.sin(a), rad, h, off, 0.0);
        return new KipVert(e[0], e[1], e[2], kipLight(e[3], e[4], e[5]) * lMul);
    }

    private static double kipSeam(int j, int i) {
        double d2 = Math.floorMod(j, 6) == 0 && i > 0 ? 0.78 : 1.0;
        return d2 * (i % 2 == 0 ? 1.02 : 0.97);
    }

    private static KipVert kipUnder(KipVert r2, double a, double rad, double h, double off, double under) {
        double[] e = kipEval(Math.cos(a), Math.sin(a), rad, h, off, -under);
        return new KipVert(e[0], e[1], e[2], r2.light * 0.75);
    }

    private static KipVert kipHem(double a, double rFrac, double rad, double h, double off, double lMul) {
        double[] e = kipEval(rFrac * Math.cos(a), rFrac * Math.sin(a), rad, h, off, 0.0035);
        return new KipVert(e[0], e[1], e[2], kipLight(e[3], e[4], e[5]) * lMul);
    }

    private static KipVert kipStarV(double x, double z, double rad, double h, double off, double lift) {
        double[] e = kipEval(x, z, rad, h, off, lift);
        return new KipVert(e[0], e[1], e[2], kipLight(e[3], e[4], e[5]) * 1.1);
    }

    private static List<KipQuad> getKippahQuads(double rad, double h, double off) {
        if (cachedKipQuads != null && cachedKipR == rad && cachedKipH == h && cachedKipO == off) {
            return cachedKipQuads;
        }
        ArrayList<KipQuad> list = new ArrayList<KipQuad>(816);
        double step = 0.1308996938995747;
        for (int i = 0; i < 12; ++i) {
            double d6 = (double) i / 12.0;
            double d7 = (double) (i + 1) / 12.0;
            for (int j = 0; j < 48; ++j) {
                list.add(new KipQuad(
                        kipV((double) j * step, d6, rad, h, off, kipSeam(j, i)),
                        kipV((double) j * step, d7, rad, h, off, kipSeam(j, i + 1)),
                        kipV((double) (j + 1) * step, d7, rad, h, off, kipSeam(j + 1, i + 1)),
                        kipV((double) (j + 1) * step, d6, rad, h, off, kipSeam(j + 1, i)),
                        false, false));
            }
        }
        double under = 0.0315 + off - 0.001;
        for (int n = 0; n < 48; ++n) {
            KipVert r2 = kipV((double) n * step, 1.0, rad, h, off, 0.7);
            KipVert r3 = kipV((double) (n + 1) * step, 1.0, rad, h, off, 0.7);
            list.add(new KipQuad(
                    r2,
                    kipUnder(r2, (double) n * step, rad, h, off, under),
                    kipUnder(r3, (double) (n + 1) * step, rad, h, off, under),
                    r3, false, false));
        }
        // Star of David
        double d5 = 0.58;
        double d6 = 0.04;
        for (int i = 0; i < 2; ++i) {
            for (int j = 0; j < 3; ++j) {
                double d7 = (double) (i + j * 2) * Math.PI / 3.0 + 1.5707963267948966;
                double d8 = d7 + 2.0943951023931953;
                double d9 = d5 * Math.cos(d7);
                double d10 = d5 * Math.sin(d7);
                double d11 = d5 * Math.cos(d8);
                double d12 = d5 * Math.sin(d8);
                double d13 = Math.hypot(d11 - d9, d12 - d10);
                double d14 = -(d12 - d10) / d13 * d6;
                double d15 = (d11 - d9) / d13 * d6;
                double d16 = (d11 - d9) / d13 * d6 * 0.6;
                double d17 = (d12 - d10) / d13 * d6 * 0.6;
                d9 -= d16;
                d10 -= d17;
                d11 += d16;
                d12 += d17;
                for (int k = 0; k < 10; ++k) {
                    double d18 = (double) k / 10.0;
                    double d19 = (double) (k + 1) / 10.0;
                    double d20 = d9 + (d11 - d9) * d18;
                    double d21 = d10 + (d12 - d10) * d18;
                    double d22 = d9 + (d11 - d9) * d19;
                    double d23 = d10 + (d12 - d10) * d19;
                    double lift = 0.0045 + (double) i * 0.0015;
                    list.add(new KipQuad(
                            kipStarV(d20 + d14, d21 + d15, rad, h, off, lift),
                            kipStarV(d22 + d14, d23 + d15, rad, h, off, lift),
                            kipStarV(d22 - d14, d23 - d15, rad, h, off, lift),
                            kipStarV(d20 - d14, d21 - d15, rad, h, off, lift),
                            true, false));
                }
            }
        }
        // Hem
        for (int n = 0; n < 96; ++n) {
            double d9 = (double) n * step / 2.0;
            double d10 = (double) (n + 1) * step / 2.0;
            double d11 = n % 2 == 0 ? 1.06 : 0.88;
            list.add(new KipQuad(
                    kipHem(d9, 0.875, rad, h, off, d11),
                    kipHem(d9, 0.965, rad, h, off, d11),
                    kipHem(d10, 0.965, rad, h, off, d11),
                    kipHem(d10, 0.875, rad, h, off, d11),
                    false, true));
        }
        cachedKipR = rad;
        cachedKipH = h;
        cachedKipO = off;
        cachedKipQuads = list;
        return list;
    }

    private static int kipShade(int n, double d2) {
        int r = Math.min((int) ((double) (n >> 16 & 0xFF) * d2), 255);
        int g = Math.min((int) ((double) (n >> 8 & 0xFF) * d2), 255);
        int b = Math.min((int) ((double) (n & 0xFF) * d2), 255);
        return (n & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    private static void emitKipVert(KipVert r2, int color, double lit) {
        emitHeadVertex(r2.x, -0.5 - r2.rise, r2.z, kipShade(color, r2.light * lit));
    }

    public static void renderKippah(double radius, double height, double offset, int fabricColor, int starColor, boolean outline, double lit) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        List<KipQuad> list = getKippahQuads(radius, height, offset);
        int hemColor = LarpGfx.lerpColor(fabricColor, starColor, 0.72);
        boolean solid = (double) (fabricColor >>> 24) / 255.0 >= 0.995;
        LarpGfx.blendTranslucent();
        if (solid) GL11.glDepthMask(true);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < list.size(); ++i) {
            KipQuad q = list.get(i);
            if (q.hem && !outline) continue;
            int c = q.symbol ? starColor : (q.hem ? hemColor : fabricColor);
            emitKipVert(q.a, c, lit);
            emitKipVert(q.b, c, lit);
            emitKipVert(q.c, c, lit);
            emitKipVert(q.d, c, lit);
        }
        GL11.glEnd();
        GL11.glDepthMask(false);
    }

    // =========================================================================
    // 3. CROWN (w_.java)
    // =========================================================================
    private static final int[] CROWN_GEM_COLORS = new int[]{0, 0, 0, 14686268, 2053887, 1097840};
    private static final float[][] CROWN_GOLD_GRAD = new float[][]{
            {-1.0f, 124.0f, 78.0f, 20.0f},
            {-0.4f, 198.0f, 142.0f, 44.0f},
            {-0.08f, 152.0f, 100.0f, 28.0f},
            {0.1f, 244.0f, 198.0f, 96.0f},
            {0.42f, 255.0f, 234.0f, 164.0f},
            {0.75f, 236.0f, 184.0f, 78.0f},
            {1.0f, 255.0f, 230.0f, 152.0f}
    };
    private static final float[] CROWN_GOLD_R = new float[128];
    private static final float[] CROWN_GOLD_G = new float[128];
    private static final float[] CROWN_GOLD_B = new float[128];
    private static final float[] CROWN_SPEC = new float[256];

    private static final class CrownBuilder {
        float[] b = new float[48000];
        float[] N = new float[48000];
        float[] h = new float[16000];
        byte[] I = new byte[16000];
        int C;

        void add(double x, double y, double z, double nx, double ny, double nz, double shade, byte mat) {
            if (this.C == this.h.length) {
                this.b = Arrays.copyOf(this.b, this.C * 6);
                this.N = Arrays.copyOf(this.N, this.C * 6);
                this.h = Arrays.copyOf(this.h, this.C * 2);
                this.I = Arrays.copyOf(this.I, this.C * 2);
            }
            double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len < 1.0E-9) {
                ny = 1.0;
                len = 1.0;
            }
            this.b[this.C * 3] = (float) x;
            this.b[this.C * 3 + 1] = (float) y;
            this.b[this.C * 3 + 2] = (float) z;
            this.N[this.C * 3] = (float) (nx / len);
            this.N[this.C * 3 + 1] = (float) (ny / len);
            this.N[this.C * 3 + 2] = (float) (nz / len);
            this.h[this.C] = (float) shade;
            this.I[this.C++] = mat;
        }
    }

    private static final float[] CROWN_POINTS;
    private static final float[] CROWN_NORMALS;
    private static final float[] CROWN_SHADE;
    private static final byte[] CROWN_MAT;

    private static double[] crownSquircle(double d2) {
        double d3 = Math.abs(Math.cos(d2));
        double d4 = Math.abs(Math.sin(d2));
        double d5 = 1.0 / Math.pow(Math.pow(d3, 8.0) + Math.pow(d4, 8.0), 0.125);
        double d6 = d5 * Math.sin(d2);
        double d7 = -d5 * Math.cos(d2);
        double d8 = Math.signum(d6) * Math.pow(Math.abs(d6), 7.0);
        double d9 = Math.signum(d7) * Math.pow(Math.abs(d7), 7.0);
        double d10 = Math.hypot(d8, d9);
        return new double[]{d6, d7, d8 / d10, d9 / d10};
    }

    private static void crownBandV(CrownBuilder x2, double[] sq, double[] prof, double[] norm) {
        x2.add(sq[0] * 0.303f + sq[2] * prof[0], prof[1], sq[1] * 0.303f + sq[3] * prof[0], sq[2] * norm[0], norm[1], sq[3] * norm[0], prof[2], (byte) 0);
    }

    private static double crownSpikeAngle(int n) {
        return (double) n * Math.PI * 2.0 / 12.0;
    }

    private static double crownSpikeH(int n) {
        return n % 3 == 0 ? 0.2 : 0.125;
    }

    private static double crownSpikeDist(double d2, int n) {
        double d3 = Math.IEEEremainder(d2 - crownSpikeAngle(n), Math.PI * 2.0);
        return Math.abs(d3) / 0.2617993877991494;
    }

    private static int crownSpikeIdx(double d2) {
        return Math.floorMod(Math.round((float) (d2 / (Math.PI * 2.0) * 12.0)), 12);
    }

    private static double[] crownSpikePos(double d2, double d3, double d4) {
        int n = crownSpikeIdx(d2);
        double d5 = Math.min(crownSpikeDist(d2, n), 1.0);
        double d6 = 0.014 + crownSpikeH(n) * Math.pow(1.0 - d5, 1.3);
        double d7 = d6 * d3;
        double d8 = d7 / 0.2;
        double d9 = 0.0055 * Math.pow(Math.max(0.0, 1.0 - d5 * 2.4), 2.0) * Math.min(1.0, d3 * 4.0);
        double[] sq = crownSquircle(d2);
        double d10 = 0.002 + 0.034 * d8 * d8 + d9 + d4;
        return new double[]{sq[0] * 0.303f + sq[2] * d10, 0.0700000022649765 + d7, sq[1] * 0.303f + sq[3] * d10};
    }

    private static double[] crownSpikeNorm(double d2, double d3, double d4) {
        double eps = 0.001;
        double[] p1 = crownSpikePos(d2 - eps, d3, d4);
        double[] p2 = crownSpikePos(d2 + eps, d3, d4);
        double[] p3 = crownSpikePos(d2, Math.max(0.0, d3 - eps), d4);
        double[] p4 = crownSpikePos(d2, Math.min(1.0, d3 + eps), d4);
        double[] u = new double[]{p2[0] - p1[0], p2[1] - p1[1], p2[2] - p1[2]};
        double[] v = new double[]{p4[0] - p3[0], p4[1] - p3[1], p4[2] - p3[2]};
        double nx = u[1] * v[2] - u[2] * v[1];
        double ny = u[2] * v[0] - u[0] * v[2];
        double nz = u[0] * v[1] - u[1] * v[0];
        double[] sq = crownSquircle(d2);
        if (nx * sq[2] + nz * sq[3] < 0.0) {
            nx = -nx;
            ny = -ny;
            nz = -nz;
        }
        return new double[]{nx, ny, nz};
    }

    private static void crownSpikeVert(CrownBuilder x2, double a, double t, double thick, double sign) {
        double[] p = crownSpikePos(a, t, thick);
        double[] n = crownSpikeNorm(a, t, thick);
        double shade = 0.8 + 0.2 * Math.min(1.0, t * 2.2);
        x2.add(p[0], p[1], p[2], n[0] * sign, n[1] * sign, n[2] * sign, shade, (byte) 0);
    }

    private static void crownSphere(CrownBuilder x2, double cx, double cy, double cz, double r, int slices, int stacks, byte mat) {
        for (int i = 0; i < stacks; ++i) {
            for (int j = 0; j < slices; ++j) {
                int[][] quad = new int[][]{{i, j}, {i + 1, j}, {i + 1, j + 1}, {i, j + 1}};
                for (int k = 0; k < 4; ++k) {
                    double d6 = (double) quad[k][0] * Math.PI / (double) stacks;
                    double d7 = (double) quad[k][1] * Math.PI * 2.0 / (double) slices;
                    double nx = Math.sin(d6) * Math.cos(d7);
                    double ny = Math.cos(d6);
                    double nz = Math.sin(d6) * Math.sin(d7);
                    x2.add(cx + nx * r, cy + ny * r, cz + nz * r, nx, ny, nz, 1.0, mat);
                }
            }
        }
    }

    private static void crownBezel(CrownBuilder x2, double cx, double cy, double cz, double nx, double nz, double rMaj, double rMin, int segs, int rings) {
        double tx = -nz;
        double tz = nx;
        for (int i = 0; i < segs; ++i) {
            for (int j = 0; j < rings; ++j) {
                int[][] quad = new int[][]{{i, j}, {i + 1, j}, {i + 1, j + 1}, {i, j + 1}};
                for (int k = 0; k < 4; ++k) {
                    double a = (double) quad[k][0] * Math.PI * 2.0 / (double) segs;
                    double b = (double) quad[k][1] * Math.PI * 2.0 / (double) rings + 0.7853981633974483;
                    double ca = Math.cos(a), sa = Math.sin(a);
                    double cb = Math.cos(b), sb = Math.sin(b);
                    double rx = tx * ca, rz = tz * ca, ry = sa;
                    double vnx = rx * cb + nx * sb;
                    double vny = ry * cb;
                    double vnz = rz * cb + nz * sb;
                    double rad = rMaj + cb * rMin;
                    x2.add(cx + rx * rad + nx * (sb * rMin + 0.004), cy + ry * rad, cz + rz * rad + nz * (sb * rMin + 0.004), vnx, vny, vnz, 1.0, (byte) 0);
                }
            }
        }
    }

    private static void crownGem(CrownBuilder x2, double cx, double cy, double cz, double nx, double nz, double r, byte mat) {
        int segs = 12, rings = 3;
        double tx = -nz, tz = nx;
        for (int i = 0; i < rings; ++i) {
            for (int j = 0; j < segs; ++j) {
                int[][] quad = new int[][]{{i, j}, {i + 1, j}, {i + 1, j + 1}, {i, j + 1}};
                for (int k = 0; k < 4; ++k) {
                    double a = (double) quad[k][0] * Math.PI / 2.0 / (double) rings;
                    double b = (double) quad[k][1] * Math.PI * 2.0 / (double) segs;
                    double sa = Math.sin(a), ca = Math.cos(a);
                    double cb = Math.cos(b) * sa, sb = Math.sin(b) * sa;
                    double vnx = tx * cb + nx * ca;
                    double vny = sb;
                    double vnz = tz * cb + nz * ca;
                    x2.add(cx + vnx * r, cy + vny * r, cz + vnz * r, vnx, vny, vnz, 1.0, mat);
                }
            }
        }
    }

    static {
        for (int n = 0; n < 128; ++n) {
            float f = (float) n / 127.0f * 2.0f - 1.0f;
            int idx = 0;
            while (idx < CROWN_GOLD_GRAD.length - 2 && f > CROWN_GOLD_GRAD[idx + 1][0]) {
                ++idx;
            }
            float[] a = CROWN_GOLD_GRAD[idx];
            float[] b = CROWN_GOLD_GRAD[idx + 1];
            float t = clampF((f - a[0]) / (b[0] - a[0]), 0.0f, 1.0f);
            t = t * t * (3.0f - 2.0f * t);
            CROWN_GOLD_R[n] = a[1] + (b[1] - a[1]) * t;
            CROWN_GOLD_G[n] = a[2] + (b[2] - a[2]) * t;
            CROWN_GOLD_B[n] = a[3] + (b[3] - a[3]) * t;
        }
        for (int n = 0; n < CROWN_SPEC.length; ++n) {
            CROWN_SPEC[n] = (float) Math.pow((double) n / 255.0, 26.0);
        }

        CrownBuilder cb = new CrownBuilder();
        // 1. Base band (w_.c)
        double[][] prof = new double[][]{
                {-0.012, -0.086, 0.55}, {0.004, -0.092, 0.75}, {0.016, -0.086, 1.0}, {0.019, -0.074, 1.0},
                {0.012, -0.066, 0.7}, {0.008f, -0.062f, 0.68}, {0.008f, 0.06f, 0.72}, {0.013, 0.066, 0.78},
                {0.019, 0.074, 1.0}, {0.016, 0.08, 1.0}, {0.004, 0.082f, 0.85}, {-0.012, 0.078, 0.6}
        };
        int pLen = prof.length;
        double[][] pNorm = new double[pLen][2];
        for (int n = 0; n < pLen; ++n) {
            double[] pPrev = prof[(n + pLen - 1) % pLen];
            double[] pNext = prof[(n + 1) % pLen];
            double dx = pNext[0] - pPrev[0];
            double dy = pNext[1] - pPrev[1];
            double len = Math.hypot(dx, dy);
            pNorm[n][0] = dy / len;
            pNorm[n][1] = -dx / len;
        }
        for (int n = 0; n < 72; ++n) {
            double[] sq1 = crownSquircle((double) n * Math.PI * 2.0 / 72.0);
            double[] sq2 = crownSquircle((double) (n + 1) * Math.PI * 2.0 / 72.0);
            for (int i = 0; i < pLen; ++i) {
                int next = (i + 1) % pLen;
                crownBandV(cb, sq1, prof[i], pNorm[i]);
                crownBandV(cb, sq2, prof[i], pNorm[i]);
                crownBandV(cb, sq2, prof[next], pNorm[next]);
                crownBandV(cb, sq1, prof[next], pNorm[next]);
            }
        }
        // 2. Velvet cap (w_.P)
        int n3 = 5, n4 = 32;
        double[][][] dome = new double[n3 + 1][n4 + 1][];
        for (int i = 0; i <= n3; ++i) {
            for (int j = 0; j <= n4; ++j) {
                double d2 = (double) i / (double) n3;
                double d3 = (double) j * Math.PI * 2.0 / (double) n4;
                double[] sq = crownSquircle(d3);
                double d4 = 0.2950000030994415 * Math.sin(d2 * Math.PI / 2.0);
                dome[i][j] = new double[]{sq[0] * d4, 0.05 + 0.12 * Math.cos(d2 * Math.PI / 2.0), sq[1] * d4};
            }
        }
        for (int i = 0; i < n3; ++i) {
            for (int j = 0; j < n4; ++j) {
                int[][] q = new int[][]{{i, j}, {i + 1, j}, {i + 1, j + 1}, {i, j + 1}};
                for (int k = 0; k < 4; ++k) {
                    int qi = q[k][0], qj = q[k][1];
                    double[] p = dome[qi][qj];
                    double[] pA = dome[Math.max(qi - 1, 0)][qj];
                    double[] pB = dome[Math.min(qi + 1, n3)][qj];
                    double[] pC = dome[qi][(qj + n4 - 1) % n4];
                    double[] pD = dome[qi][(qj + 1) % n4];
                    double[] u = new double[]{pB[0] - pA[0], pB[1] - pA[1], pB[2] - pA[2]};
                    double[] v = new double[]{pD[0] - pC[0], pD[1] - pC[1], pD[2] - pC[2]};
                    double nx = u[1] * v[2] - u[2] * v[1];
                    double ny = u[2] * v[0] - u[0] * v[2];
                    double nz = u[0] * v[1] - u[1] * v[0];
                    if (ny < 0.0) {
                        nx = -nx;
                        ny = -ny;
                        nz = -nz;
                    }
                    if (qi == 0) {
                        nx = 0.0;
                        ny = 1.0;
                        nz = 0.0;
                    }
                    cb.add(p[0], p[1], p[2], nx, ny, nz, 1.0, (byte) 2);
                }
            }
        }
        crownSphere(cb, 0.0, 0.19, 0.0, 0.027, 8, 5, (byte) 0);
        // 3. Spikes & pearls (w_.I)
        int segs = 144;
        double thick = -0.016;
        for (int n = 0; n < segs; ++n) {
            double a1 = (double) n * Math.PI * 2.0 / (double) segs;
            double a2 = (double) (n + 1) * Math.PI * 2.0 / (double) segs;
            for (int k = 0; k < 4; ++k) {
                double t1 = (double) k / 4.0;
                double t2 = (double) (k + 1) / 4.0;
                crownSpikeVert(cb, a1, t1, 0.0, 1.0);
                crownSpikeVert(cb, a2, t1, 0.0, 1.0);
                crownSpikeVert(cb, a2, t2, 0.0, 1.0);
                crownSpikeVert(cb, a1, t2, 0.0, 1.0);
            }
            crownSpikeVert(cb, a1, 0.0, thick, -1.0);
            crownSpikeVert(cb, a2, 0.0, thick, -1.0);
            crownSpikeVert(cb, a2, 1.0, thick, -1.0);
            crownSpikeVert(cb, a1, 1.0, thick, -1.0);
            double[][] rim = new double[][]{{a1, 0.0}, {a2, 0.0}, {a2, thick}, {a1, thick}};
            for (int k = 0; k < 4; ++k) {
                double[] p = crownSpikePos(rim[k][0], 1.0, rim[k][1]);
                double[] sq = crownSquircle(rim[k][0]);
                cb.add(p[0], p[1], p[2], sq[2] * 0.3, 1.0, sq[3] * 0.3, 1.0, (byte) 0);
            }
        }
        for (int n = 0; n < 12; ++n) {
            double[] p = crownSpikePos(crownSpikeAngle(n), 1.0, -0.005);
            boolean major = n % 3 == 0;
            double r = major ? 0.025 : 0.019;
            crownSphere(cb, p[0], p[1] + r * 0.7, p[2], r, major ? 8 : 6, major ? 5 : 4, (byte) 1);
        }
        // 4. Bezels & gems
        for (int i = 0; i < 4; ++i) {
            double a = (double) i * Math.PI / 2.0;
            double[] sq = crownSquircle(a);
            double nx = sq[2], nz = sq[3];
            double cx = sq[0] * 0.311f, cz = sq[1] * 0.311f;
            crownBezel(cb, cx, 0.0, cz, nx, nz, 0.0705, 0.0085, 22, 4);
            crownGem(cb, cx + nx * 0.002, 0.0, cz + nz * 0.002, nx, nz, 0.05, i % 2 == 0 ? (byte) 3 : (byte) 4);
            double a2 = a + 0.7853981633974483;
            double[] sq2 = crownSquircle(a2);
            double cx2 = sq2[0] * 0.311f, cz2 = sq2[1] * 0.311f;
            crownBezel(cb, cx2, 0.0, cz2, sq2[2], sq2[3], 0.036, 0.0065, 14, 3);
            crownGem(cb, cx2 + sq2[2] * 0.001, 0.0, cz2 + sq2[3] * 0.001, sq2[2], sq2[3], 0.032, i % 2 == 0 ? (byte) 5 : (byte) 3);
        }
        CROWN_POINTS = Arrays.copyOf(cb.b, cb.C * 3);
        CROWN_NORMALS = Arrays.copyOf(cb.N, cb.C * 3);
        CROWN_SHADE = Arrays.copyOf(cb.h, cb.C);
        CROWN_MAT = Arrays.copyOf(cb.I, cb.C);
    }

    private static int shadeCrownVert(float nx, float ny, float nz, float vx, float vy, float vz, float shade, byte mat, float lit) {
        float dot = nx * vx + ny * vy + nz * vz;
        float rx = 2.0f * dot * nx - vx;
        float ry = 2.0f * dot * ny - vy;
        float rz = 2.0f * dot * nz - vz;
        float specDot = rx * 0.42f + ry * 0.78f + rz * -0.46f;
        float spec = CROWN_SPEC[clampI((int) (specDot * 255.0f), 0, 255)];
        float r, g, b;
        if (mat == 0) {
            int idx = clampI((int) ((ry * 0.7f + ny * 0.3f + 1.0f) * 0.5f * 127.0f), 0, 127);
            r = CROWN_GOLD_R[idx] * shade + spec * 255.0f;
            g = CROWN_GOLD_G[idx] * shade + spec * 238.0f;
            b = CROWN_GOLD_B[idx] * shade + spec * 190.0f;
        } else if (mat == 1) {
            float d = 0.84f + 0.16f * Math.max(0.0f, ny);
            float rim = 1.0f - Math.abs(dot);
            r = (255.0f * d + 8.0f * rim) * shade + spec * 255.0f;
            g = (247.0f * d - 10.0f * rim) * shade + spec * 255.0f;
            b = (232.0f * d + 6.0f * rim) * shade + spec * 255.0f;
        } else if (mat == 2) {
            float d = 0.5f + 0.5f * Math.max(0.0f, ny);
            float rim = 1.0f - Math.abs(dot);
            rim *= rim;
            r = (58.0f * d + 54.0f * rim) * shade;
            g = (10.0f * d + 18.0f * rim) * shade;
            b = (84.0f * d + 70.0f * rim) * shade;
        } else {
            int gc = CROWN_GEM_COLORS[mat];
            float d = 0.55f + 0.75f * Math.max(0.0f, dot);
            r = (float) (gc >> 16 & 0xFF) * d * shade + spec * 255.0f;
            g = (float) (gc >> 8 & 0xFF) * d * shade + spec * 255.0f;
            b = (float) (gc & 0xFF) * d * shade + spec * 255.0f;
        }
        return (Math.min((int) (r * lit), 255) << 16) | (Math.min((int) (g * lit), 255) << 8) | Math.min((int) (b * lit), 255);
    }

    public static void renderCrown(double scale, double opacity, double lit, float[] viewerHead) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        float f = (float) scale;
        float fLit = (float) clamp(lit, 0.0, 1.0);
        int alphaBits = (int) (clamp(opacity, 0.0, 1.0) * 255.0) << 24;
        float vx = viewerHead[0];
        float vy = -viewerHead[1] - 0.5f - 0.08f * f;
        float vz = viewerHead[2];
        float vLen = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (vLen < 1.0E-5f) {
            vx = 0.0f;
            vy = 0.0f;
            vz = -1.0f;
            vLen = 1.0f;
        }
        vx /= vLen;
        vy /= vLen;
        vz /= vLen;
        boolean solid = opacity >= 0.995;
        LarpGfx.blendTranslucent();
        if (solid) GL11.glDepthMask(true);
        GL11.glBegin(GL11.GL_QUADS);
        int n = CROWN_SHADE.length;
        for (int i = 0; i < n; ++i) {
            int i3 = i * 3;
            int rgb = shadeCrownVert(CROWN_NORMALS[i3], CROWN_NORMALS[i3 + 1], CROWN_NORMALS[i3 + 2], vx, vy, vz, CROWN_SHADE[i], CROWN_MAT[i], fLit);
            emitHeadVertex(CROWN_POINTS[i3] * f, -0.5f - CROWN_POINTS[i3 + 1] * f, CROWN_POINTS[i3 + 2] * f, alphaBits | rgb);
        }
        GL11.glEnd();
        GL11.glDepthMask(false);
    }

    // =========================================================================
    // 4. HALO (ut.java)
    // =========================================================================
    private static final float HALO_TAN8 = (float) Math.tan(Math.toRadians(8.0));
    private static final float[] HALO_AURA_W = new float[]{0.0f, 0.012f, 0.026f, 0.046f};
    private static final float[] HALO_AURA_A = new float[]{0.62f, 0.36f, 0.12f, 0.0f};
    private static final float[] HALO_DISC_R = new float[]{0.0f, 0.22f, 0.48f, 0.75f, 1.0f};
    private static final float[] HALO_DISC_A = new float[]{1.0f, 0.72f, 0.32f, 0.08f, 0.0f};
    private static final float[] HALO_CENTER = new float[291];
    private static final float[] HALO_TANGENT = new float[291];
    private static final float[] HALO_TORUS_P = new float[3201];
    private static final int[] HALO_TORUS_C = new int[1067];
    private static final float[] HALO_COS12 = new float[13];
    private static final float[] HALO_SIN12 = new float[13];
    private static final float[] HALO_NORM = new float[291];

    static {
        for (int n = 0; n <= 96; ++n) {
            double a = (double) n * Math.PI * 2.0 / 96.0;
            float s = (float) Math.sin(a);
            float c = (float) (-Math.cos(a));
            float cx = s * 0.262f;
            float cz = c * 0.262f;
            float cy = 0.155f - cz * HALO_TAN8;
            HALO_CENTER[n * 3] = cx;
            HALO_CENTER[n * 3 + 1] = cy;
            HALO_CENTER[n * 3 + 2] = cz + 0.012f;
            float tx = (float) Math.cos(a);
            float tz = (float) Math.sin(a);
            float ty = -tz * HALO_TAN8;
            float tLen = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            HALO_TANGENT[n * 3] = tx / tLen;
            HALO_TANGENT[n * 3 + 1] = ty / tLen;
            HALO_TANGENT[n * 3 + 2] = tz / tLen;
            for (int i = 0; i <= 10; ++i) {
                double b = (double) i * Math.PI * 2.0 / 10.0;
                float rCos = (float) Math.cos(b) * 0.0115f;
                float rSin = (float) Math.sin(b) * 0.0115f;
                int idx = (n * 11 + i) * 3;
                HALO_TORUS_P[idx] = cx + s * rCos;
                HALO_TORUS_P[idx + 1] = cy + rSin;
                HALO_TORUS_P[idx + 2] = cz + 0.012f + c * rCos;
                HALO_TORUS_C[idx / 3] = LarpGfx.lerpColor(16765034, 16776168, 0.5 + 0.5 * Math.sin(b)) & 0xFFFFFF;
            }
        }
        for (int n = 0; n <= 12; ++n) {
            double a = (double) n * Math.PI * 2.0 / 12.0;
            HALO_COS12[n] = (float) Math.cos(a);
            HALO_SIN12[n] = (float) Math.sin(a);
        }
    }

    private static void emitHaloTorusV(float scale, int alphaBits, int i, int j) {
        int idx = i * 11 + j;
        int i3 = idx * 3;
        emitHeadVertex(HALO_TORUS_P[i3] * scale, -0.5f - HALO_TORUS_P[i3 + 1] * scale, HALO_TORUS_P[i3 + 2] * scale, alphaBits | HALO_TORUS_C[idx]);
    }

    private static float haloShimmer(int n, double timeSec) {
        double a = (double) n * Math.PI * 2.0 / 96.0;
        return 1.0f + 0.2f * (float) Math.sin(a * 3.0 - timeSec * 0.9) * (float) Math.sin(a * 2.0 + timeSec * 0.55);
    }

    private static int haloColor(int c1, int c2, float t, float alpha) {
        int a = clampI((int) (alpha * 255.0f), 0, 255);
        return (a << 24) | (LarpGfx.lerpColor(c1, c2, t) & 0xFFFFFF);
    }

    private static void emitHaloDisc(float cx, float cy, float cz, float rad, float alpha, int c1, int c2, float f6, float f7, float f8, float f9, float f10) {
        for (int i = 0; i < HALO_DISC_R.length - 1; ++i) {
            float r1 = HALO_DISC_R[i] * rad;
            float r2 = HALO_DISC_R[i + 1] * rad;
            int col1 = haloColor(c1, c2, HALO_DISC_R[i], alpha * HALO_DISC_A[i]);
            int col2 = haloColor(c1, c2, HALO_DISC_R[i + 1], alpha * HALO_DISC_A[i + 1]);
            for (int j = 0; j < 12; ++j) {
                emitHaloDiscV(cx, cy, cz, r1, j, f6, f7, f8, f9, f10, col1);
                emitHaloDiscV(cx, cy, cz, r2, j, f6, f7, f8, f9, f10, col2);
                emitHaloDiscV(cx, cy, cz, r2, j + 1, f6, f7, f8, f9, f10, col2);
                emitHaloDiscV(cx, cy, cz, r1, j + 1, f6, f7, f8, f9, f10, col1);
            }
        }
    }

    private static void emitHaloDiscV(float cx, float cy, float cz, float r, int j, float f5, float f6, float f7, float f8, float f9, int col) {
        float c = HALO_COS12[j] * r;
        float s = HALO_SIN12[j] * r;
        emitHeadVertex(cx + f5 * c + f7 * s, cy + f8 * s, cz + f6 * c + f9 * s, col);
    }

    private static void emitHaloAuraV(float scale, int n, float offset, float sign, int col) {
        float d = offset * sign;
        emitHeadVertex(
                HALO_CENTER[n * 3] * scale + HALO_NORM[n * 3] * d,
                -0.5f - HALO_CENTER[n * 3 + 1] * scale + HALO_NORM[n * 3 + 1] * d,
                HALO_CENTER[n * 3 + 2] * scale + HALO_NORM[n * 3 + 2] * d,
                col);
    }

    public static void renderHalo(double scale, double opacity, double timeSec, float[] viewerHead) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        float f = (float) scale;
        float f2 = (float) clamp(opacity, 0.0, 1.0);
        int alphaBits = (int) (f2 * 255.0f) << 24;
        boolean solid = f2 >= 0.995f;
        LarpGfx.blendTranslucent();
        if (solid) GL11.glDepthMask(true);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < 96; ++i) {
            for (int j = 0; j < 10; ++j) {
                emitHaloTorusV(f, alphaBits, i, j);
                emitHaloTorusV(f, alphaBits, i + 1, j);
                emitHaloTorusV(f, alphaBits, i + 1, j + 1);
                emitHaloTorusV(f, alphaBits, i, j + 1);
            }
        }
        GL11.glEnd();
        GL11.glDepthMask(false);

        float pulse = 1.0f + 0.07f * (float) Math.sin(timeSec * 1.5);
        float pAlpha = f2 * pulse;

        // 48 soft discs (ut.u)
        float dx = viewerHead[0];
        float dy = viewerHead[1] - (-0.5f - 0.155f * f);
        float dz = viewerHead[2] - 0.012f * f;
        float dLen = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dLen >= 1.0E-5f) {
            dx /= dLen;
            dy /= dLen;
            dz /= dLen;
            float f10 = -dz;
            float f11 = dx;
            float f12 = (float) Math.sqrt(f10 * f10 + f11 * f11);
            if (f12 < 1.0E-4f) {
                f10 = 1.0f;
                f11 = 0.0f;
                f12 = 1.0f;
            }
            f10 /= f12;
            f11 /= f12;
            float f13 = -dy * f11;
            float f14 = dz * f10 - dx * f11;
            float f15 = dy * f10;
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < 48; ++i) {
                int n = i * 96 / 48;
                float cx = HALO_CENTER[n * 3] * f;
                float cy = -0.5f - HALO_CENTER[n * 3 + 1] * f;
                float cz = HALO_CENTER[n * 3 + 2] * f;
                float shim = pAlpha * haloShimmer(n, timeSec);
                emitHaloDisc(cx, cy, cz, 0.15f * f, 0.085f * shim, 16757294, 16748316, f10, f11, f13, f14, f15);
                emitHaloDisc(cx, cy, cz, 0.0675f * f, 0.2f * shim, 0xFFCF55, 16757294, f10, f11, f13, f14, f15);
            }
            GL11.glEnd();
        }

        // Additive aura (ut.H)
        LarpGfx.blendAdditive();
        for (int n = 0; n <= 96; ++n) {
            float tx = HALO_TANGENT[n * 3];
            float ty = -HALO_TANGENT[n * 3 + 1];
            float tz = HALO_TANGENT[n * 3 + 2];
            float vx = viewerHead[0] - HALO_CENTER[n * 3] * f;
            float vy = viewerHead[1] - (-0.5f - HALO_CENTER[n * 3 + 1] * f);
            float vz = viewerHead[2] - HALO_CENTER[n * 3 + 2] * f;
            float nx = ty * vz - tz * vy;
            float ny = tz * vx - tx * vz;
            float nz = tx * vy - ty * vx;
            float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nLen < 1.0E-6f) {
                nx = 0.0f;
                ny = 1.0f;
                nz = 0.0f;
                nLen = 1.0f;
            }
            HALO_NORM[n * 3] = nx / nLen;
            HALO_NORM[n * 3 + 1] = ny / nLen;
            HALO_NORM[n * 3 + 2] = nz / nLen;
        }
        GL11.glBegin(GL11.GL_QUADS);
        for (int n = 0; n < 96; ++n) {
            float sign = (HALO_NORM[n * 3] * HALO_NORM[n * 3 + 3]
                    + HALO_NORM[n * 3 + 1] * HALO_NORM[n * 3 + 4]
                    + HALO_NORM[n * 3 + 2] * HALO_NORM[n * 3 + 5]) < 0.0f ? -1.0f : 1.0f;
            float shim = pAlpha * haloShimmer(n, timeSec);
            for (int i = 0; i < HALO_AURA_W.length - 1; ++i) {
                float w1 = HALO_AURA_W[i] * f;
                float w2 = HALO_AURA_W[i + 1] * f;
                int c1 = haloColor(16776168, 16748316, (float) i / 3.0f, HALO_AURA_A[i] * shim);
                int c2 = haloColor(16776168, 16748316, (float) (i + 1) / 3.0f, HALO_AURA_A[i + 1] * shim);
                for (int side = -1; side <= 1; side += 2) {
                    emitHaloAuraV(f, n, (float) side * w1, 1.0f, c1);
                    emitHaloAuraV(f, n, (float) side * w2, 1.0f, c2);
                    emitHaloAuraV(f, n + 1, (float) side * w2, sign, c2);
                    emitHaloAuraV(f, n + 1, (float) side * w1, sign, c1);
                }
            }
        }
        GL11.glEnd();
        LarpGfx.blendTranslucent();
    }

    // =========================================================================
    // 5. HRN1 BINARY MESH LOADER & HORNS + DOMINUS (bl.java + tb.java)
    // =========================================================================
    public static final class HrnMesh {
        public final float[] points;
        public final float[] uvs;
        public final int[] colors;
        public final int[] glow;
        public final int[] indices;
        public final int[] glowTriangles;
        public final float rise;
        public final float centerZ;

        HrnMesh(float[] points, float[] uvs, int[] colors, int[] glow, int[] indices, int[] glowTriangles, float rise, float centerZ) {
            this.points = points;
            this.uvs = uvs;
            this.colors = colors;
            this.glow = glow;
            this.indices = indices;
            this.glowTriangles = glowTriangles;
            this.rise = rise;
            this.centerZ = centerZ;
        }
    }

    private static HrnMesh hornsMesh;
    private static boolean hornsFailed;
    private static int hornsTexId = -1;
    private static int[] hornsBasePixels;
    private static int[] hornsRecoloredPixels;
    private static int hornsW, hornsH;
    private static int lastHornC = 0, lastFireC = 0, lastCoreC = 0;

    private static HrnMesh dominusMesh;
    private static boolean dominusFailed;

    private static byte[] readResourceBytes(String path) throws IOException {
        InputStream in = LarpHats.class.getResourceAsStream(path);
        if (in == null) {
            String norm = path.startsWith("/") ? path.substring(1) : path;
            in = LarpHats.class.getClassLoader().getResourceAsStream(norm);
            if (in == null && Thread.currentThread().getContextClassLoader() != null) {
                in = Thread.currentThread().getContextClassLoader().getResourceAsStream(norm);
            }
            if (in == null) {
                try {
                    byte[] vb = Vape.readResource(norm);
                    if (vb != null && vb.length > 0) return vb;
                } catch (Throwable ignored) {}
            }
        }
        if (in == null) {
            throw new IOException("Missing resource: " + path);
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) != -1) {
                out.write(buf, 0, r);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static int grayARGB(float f) {
        int n = Math.round(clampF(f, 0.0f, 1.0f) * 255.0f);
        return 0xFF000000 | (n << 16) | (n << 8) | n;
    }

    private static HrnMesh parseHrnMesh(byte[] byArray, boolean requireGlow) {
        ByteBuffer byteBuffer = ByteBuffer.wrap(byArray).order(ByteOrder.LITTLE_ENDIAN);
        if (byArray.length < 12 || byteBuffer.getInt() != 827216456) {
            throw new IllegalArgumentException("Not an HRN1 mesh");
        }
        int n3 = byteBuffer.getInt();
        int n4 = byteBuffer.getInt();
        if (n3 <= 0 || n3 > 65535 || n4 <= 0 || n4 > 8192 || (long) byArray.length != 12L + (long) n3 * 22L + (long) n4 * 6L) {
            throw new IllegalArgumentException("Invalid HRN1 counts");
        }
        float[] points = new float[n3 * 3];
        float[] uvs = new float[n3 * 2];
        int[] colors = new int[n3];
        int[] glow = new int[n3];
        boolean[] hasGlow = new boolean[n3];
        float maxRise = 0.0f;
        float sumZ = 0.0f;
        for (int j = 0; j < n3; ++j) {
            for (int k = 0; k < 5; ++k) {
                float f3 = byteBuffer.getFloat();
                if (k < 3) {
                    points[j * 3 + k] = f3;
                } else {
                    uvs[j * 2 + k - 3] = f3;
                }
            }
            float f4 = (float) (byteBuffer.get() & 0xFF) / 255.0f;
            float f3 = (float) (byteBuffer.get() & 0xFF) / 255.0f;
            colors[j] = grayARGB(f4 + (1.0f - f4) * f3);
            glow[j] = grayARGB((float) Math.pow(f3, 1.2) * 0.9f);
            hasGlow[j] = f3 > 0.0f;
            maxRise = Math.max(maxRise, points[j * 3 + 1]);
            sumZ += points[j * 3 + 2];
        }
        int[] indices = new int[n4 * 3];
        int glowCount = 0;
        for (int j = 0; j < n4; ++j) {
            boolean triGlow = false;
            for (int n = 0; n < 3; ++n) {
                int idx = byteBuffer.getShort() & 0xFFFF;
                indices[j * 3 + n] = idx;
                triGlow |= hasGlow[idx];
            }
            if (triGlow) ++glowCount;
        }
        int[] glowTriangles = new int[glowCount];
        int gIdx = 0;
        for (int j = 0; j < n4; ++j) {
            if (hasGlow[indices[j * 3]] || hasGlow[indices[j * 3 + 1]] || hasGlow[indices[j * 3 + 2]]) {
                glowTriangles[gIdx++] = j;
            }
        }
        return new HrnMesh(points, uvs, colors, glow, indices, glowTriangles, maxRise, sumZ / (float) n3);
    }

    public static HrnMesh getHornsMesh() {
        if (hornsMesh != null || hornsFailed) return hornsMesh;
        try {
            hornsMesh = parseHrnMesh(readResourceBytes("/assets/larp/models/hats/horns.bin"), true);
        } catch (Throwable t) {
            hornsFailed = true;
        }
        return hornsMesh;
    }

    public static HrnMesh getDominusMesh() {
        if (dominusMesh != null || dominusFailed) return dominusMesh;
        try {
            dominusMesh = parseHrnMesh(readResourceBytes("/assets/larp/models/hats/dominus.bin"), false);
        } catch (Throwable t) {
            dominusFailed = true;
        }
        return dominusMesh;
    }

    private static float smoothstep(float a, float b, float x) {
        float t = clampF((x - a) / (b - a), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    // bl.v pixel recolor
    public static int recolorHornPixel(int px, int hornC, int fireC, int coreC) {
        float r = (float) (px >> 16 & 0xFF) / 255.0f;
        float g = (float) (px >> 8 & 0xFF) / 255.0f;
        float b = (float) (px & 0xFF) / 255.0f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        if (max <= 0.0f) return px;
        float sat = (max - min) / max;
        float satMask = smoothstep(0.34f, 0.55f, sat);
        if (satMask <= 0.0f) return px;
        float delta = Math.max(max - min, 1.0E-6f);
        float hue = max == r ? (((g - b) / delta) % 6.0f + 6.0f) % 6.0f
                : (max == g ? (b - r) / delta + 2.0f : (r - g) / delta + 4.0f);
        hue *= 60.0f;
        if (hue > 300.0f) hue -= 360.0f;
        float tFire = smoothstep(9.0f, 20.0f, hue);
        float tCore = smoothstep(18.0f, 60.0f, hue);
        int out = px & 0xFF000000;
        for (int shift = 16; shift >= 0; shift -= 8) {
            float orig = (float) (px >> shift & 0xFF) / 255.0f;
            float hc = (float) (hornC >> shift & 0xFF) / 255.0f;
            float fc = ((float) (fireC >> shift & 0xFF) + (float) ((coreC >> shift & 0xFF) - (fireC >> shift & 0xFF)) * tCore) / 255.0f;
            float target = hc + (fc - hc) * tFire;
            float recolored = max * (1.0f - sat + sat * target);
            int ch = Math.round(clampF(orig + (recolored - orig) * satMask, 0.0f, 1.0f) * 255.0f);
            out |= ch << shift;
        }
        return out;
    }

    private static boolean bindHornsTexture(int hornC, int fireC, int coreC) {
        if (hornsBasePixels == null) {
            try {
                byte[] raw = readResourceBytes("/assets/larp/models/hats/horns.png");
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(raw));
                if (img == null) return false;
                hornsW = img.getWidth();
                hornsH = img.getHeight();
                hornsBasePixels = new int[hornsW * hornsH];
                hornsRecoloredPixels = new int[hornsW * hornsH];
                img.getRGB(0, 0, hornsW, hornsH, hornsBasePixels, 0, hornsW);
                hornsTexId = GL11.glGenTextures();
                lastHornC = ~hornC;
            } catch (Throwable t) {
                return false;
            }
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, hornsTexId);
        if (hornC != lastHornC || fireC != lastFireC || coreC != lastCoreC) {
            ByteBuffer buf = ByteBuffer.allocateDirect(hornsW * hornsH * 4).order(ByteOrder.nativeOrder());
            for (int i = 0; i < hornsBasePixels.length; ++i) {
                int argb = recolorHornPixel(hornsBasePixels[i], hornC, fireC, coreC);
                hornsRecoloredPixels[i] = argb;
                buf.put((byte) ((argb >> 16) & 0xFF));
                buf.put((byte) ((argb >> 8) & 0xFF));
                buf.put((byte) (argb & 0xFF));
                buf.put((byte) ((argb >> 24) & 0xFF));
            }
            buf.flip();
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, hornsW, hornsH, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
            lastHornC = hornC;
            lastFireC = fireC;
            lastCoreC = coreC;
        }
        return true;
    }

    public static void renderHornsMesh(double scale, int hornC, int fireC, int coreC, double lit) {
        HrnMesh mesh = getHornsMesh();
        if (mesh == null) return;
        if (!bindHornsTexture(hornC, fireC, coreC)) return;
        float f = (float) scale;
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        LarpGfx.blendTranslucent();
        GL11.glDepthMask(true);
        GL11.glBegin(GL11.GL_TRIANGLES);
        float[] pts = mesh.points;
        float[] uvs = mesh.uvs;
        for (int i = 0; i < mesh.indices.length; ++i) {
            int idx = mesh.indices[i];
            int c = kipShade(mesh.colors[idx], lit);
            emitHeadTexVertex(pts[idx * 3] * f, -0.5f - pts[idx * 3 + 1] * f, pts[idx * 3 + 2] * f, uvs[idx * 2], uvs[idx * 2 + 1], c);
        }
        GL11.glEnd();
        GL11.glDepthMask(false);
        // Glowing tips pass (bl.z)
        LarpGfx.blendAdditive();
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < mesh.glowTriangles.length; ++i) {
            int tri = mesh.glowTriangles[i];
            for (int j = 0; j < 3; ++j) {
                int idx = mesh.indices[tri * 3 + j];
                emitHeadTexVertex(pts[idx * 3] * f, -0.5f - pts[idx * 3 + 1] * f, pts[idx * 3 + 2] * f, uvs[idx * 2], uvs[idx * 2 + 1], mesh.glow[idx]);
            }
        }
        GL11.glEnd();
        LarpGfx.blendTranslucent();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
    }

    private static int dominusTint(int vertGray, int tint) {
        int out = 0xFF000000;
        int g = vertGray & 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) {
            out |= (((tint >> shift & 0xFF) * g + 127) / 255) << shift;
        }
        return out;
    }

    public static void renderDominusMesh(double scale, int dominusColor, double lit) {
        HrnMesh mesh = getDominusMesh();
        if (mesh == null) return;
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        LarpGfx.bindTexture("/assets/larp/models/hats/dominus.png");
        LarpGfx.blendTranslucent();
        GL11.glDepthMask(true);
        GL11.glBegin(GL11.GL_TRIANGLES);
        float f = (float) scale;
        float[] pts = mesh.points;
        float[] uvs = mesh.uvs;
        for (int i = 0; i < mesh.indices.length; ++i) {
            int idx = mesh.indices[i];
            int c = kipShade(dominusTint(mesh.colors[idx], dominusColor), lit);
            emitHeadTexVertex(pts[idx * 3] * f, -0.5f - pts[idx * 3 + 1] * f, pts[idx * 3 + 2] * f, uvs[idx * 2], uvs[idx * 2 + 1], c);
        }
        GL11.glEnd();
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
    }

    // =========================================================================
    // 6. HORNS FIRE SYSTEM (g7.java)
    // =========================================================================
    public static final class HornFire {
        private final double[] J = new double[288];
        private final double[] o = new double[288];
        private final double[] H = new double[288];
        private final double[] L = new double[288];
        private final double[] k = new double[288];
        private final double[] i = new double[288];
        private final float[] h = new float[288];
        private final float[] I = new float[288];
        private final float[] P = new float[288];
        private final float[] R = new float[288];
        private final float[] q = new float[288];
        private final boolean[] Z = new boolean[288];
        private final SplittableRandom c;
        private int O;
        private double s = Double.NaN;
        private double j, u, v, F, t, G, S, Y;

        public HornFire(long seed) {
            this.c = new SplittableRandom(seed);
        }

        public void reset() {
            this.O = 0;
            this.s = Double.NaN;
            this.Y = 0.0;
            this.S = 0.0;
            this.G = 0.0;
            this.u = 0.0;
            this.j = 0.0;
        }

        private void removeAt(int n) {
            int n2 = --this.O;
            this.J[n] = this.J[n2];
            this.o[n] = this.o[n2];
            this.H[n] = this.H[n2];
            this.L[n] = this.L[n2];
            this.k[n] = this.k[n2];
            this.i[n] = this.i[n2];
            this.h[n] = this.h[n2];
            this.I[n] = this.I[n2];
            this.P[n] = this.P[n2];
            this.R[n] = this.R[n2];
            this.q[n] = this.q[n2];
            this.Z[n] = this.Z[n2];
        }

        public void step(double timeSec, double wx, double wy, double wz, double ux, double uy, double uz, double sizeScale, double heat) {
            double dt = timeSec - this.s;
            double distSq = (wx - this.v) * (wx - this.v) + (wy - this.F) * (wy - this.F) + (wz - this.t) * (wz - this.t);
            if (!(dt >= 0.0) || dt > 0.25 || distSq > 4.0) {
                reset();
                this.s = timeSec;
                this.v = wx;
                this.F = wy;
                this.t = wz;
                return;
            }
            if (dt == 0.0) return;
            float fDt = (float) dt;
            double d12 = 1.0 - Math.exp(-dt * 12.0);
            this.G += ((wx - this.v) / dt - this.G) * d12;
            this.S += ((wy - this.F) / dt - this.S) * d12;
            this.Y += ((wz - this.t) / dt - this.Y) * d12;
            double d13 = Math.exp(-2.5 * dt);
            int n = 0;
            while (n < this.O) {
                this.h[n] += fDt;
                if (this.h[n] >= this.I[n]) {
                    removeAt(n);
                    continue;
                }
                double d14 = (this.Z[n] ? 2.5 : 1.9) * heat * sizeScale * dt;
                double d15 = this.L[n] * ux + this.k[n] * uy + this.i[n] * uz + d14;
                this.L[n] = (this.L[n] - ux * (d15 - d14)) * d13 + ux * d15;
                this.k[n] = (this.k[n] - uy * (d15 - d14)) * d13 + uy * d15;
                this.i[n] = (this.i[n] - uz * (d15 - d14)) * d13 + uz * d15;
                this.J[n] += this.L[n] * dt;
                this.o[n] += this.k[n] * dt;
                this.H[n] += this.i[n] * dt;
                this.R[n] += this.q[n] * fDt;
                ++n;
            }
            double d16 = Math.abs(uy) < 0.9 ? 0.0 : 1.0;
            double d17 = Math.abs(uy) < 0.9 ? 1.0 : 0.0;
            double d18 = d17 * uz;
            double d19 = -d16 * uz;
            double d20 = d16 * uy - d17 * ux;
            double d21 = Math.sqrt(d18 * d18 + d19 * d19 + d20 * d20);
            d18 /= d21;
            d19 /= d21;
            d20 /= d21;
            double d22 = uy * d20 - uz * d19;
            double d23 = uz * d18 - ux * d20;
            double d24 = ux * d19 - uy * d18;
            this.j += 120.0 * dt;
            this.u += 90.0 * dt;
            while (this.j >= 1.0 || this.u >= 1.0) {
                boolean isCore = this.u >= this.j;
                if (isCore) {
                    this.u -= 1.0;
                } else {
                    this.j -= 1.0;
                }
                if (this.O == 288) continue;
                double d25 = this.c.nextDouble();
                double d26 = (isCore ? 0.05 : 0.09) * sizeScale * Math.sqrt(this.c.nextDouble());
                double d27 = this.c.nextDouble() * Math.PI * 2.0;
                double d28 = Math.cos(d27);
                double d29 = Math.sin(d27);
                double d30 = ((isCore ? 0.95 : 0.85) + this.c.nextDouble() * 0.3) * heat * sizeScale;
                double d31 = 0.09 * sizeScale * this.c.nextDouble();
                int idx = this.O++;
                this.Z[idx] = isCore;
                this.J[idx] = this.v + (wx - this.v) * d25 + (d18 * d28 + d22 * d29) * d26;
                this.o[idx] = this.F + (wy - this.F) * d25 + (d19 * d28 + d23 * d29) * d26;
                this.H[idx] = this.t + (wz - this.t) * d25 + (d20 * d28 + d24 * d29) * d26;
                this.L[idx] = ux * d30 + (d18 * d28 + d22 * d29) * d31 + this.G * 0.5;
                this.k[idx] = uy * d30 + (d19 * d28 + d23 * d29) * d31 + this.S * 0.5;
                this.i[idx] = uz * d30 + (d20 * d28 + d24 * d29) * d31 + this.Y * 0.5;
                this.I[idx] = (float) (isCore ? 0.36 + this.c.nextDouble() * 0.16 : 0.6 + this.c.nextDouble() * 0.25);
                this.h[idx] = (float) ((1.0 - d25) * dt);
                this.P[idx] = (float) ((isCore ? 0.11 : 0.19) * sizeScale * (0.8 + this.c.nextDouble() * 0.4));
                this.R[idx] = (float) ((this.c.nextDouble() - 0.5) * 0.5);
                this.q[idx] = (float) ((this.c.nextDouble() - 0.5) * 1.2);
            }
            this.s = timeSec;
            this.v = wx;
            this.F = wy;
            this.t = wz;
        }

        private static double smoothRamp(double d, double d2) {
            double d3 = clamp(d / d2, 0.0, 1.0);
            return d3 * d3 * (3.0 - 2.0 * d3);
        }

        public void render(LarpGfx.Cam cam, int fireColor, int coreColor, double opacity) {
            if (this.O == 0) return;
            int n3 = LarpGfx.lerpColor(fireColor, -13631488, 0.3);
            int n4 = LarpGfx.lerpColor(coreColor, -1, 0.35);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            LarpGfx.bindTexture(LarpGfx.TEX_FLAME);
            LarpGfx.blendAdditive();
            GL11.glBegin(GL11.GL_QUADS);
            for (int pass = 0; pass < 2; ++pass) {
                boolean wantCore = pass == 1;
                for (int k = 0; k < this.O; ++k) {
                    if (this.Z[k] != wantCore) continue;
                    double d4 = clamp(this.h[k] / this.I[k], 0.0, 1.0);
                    double d3, d2;
                    int n5;
                    if (this.Z[k]) {
                        d3 = 1.0 - 0.55 * d4;
                        d2 = smoothRamp(d4, 0.18) * (1.0 - d4) * 0.9;
                        n5 = LarpGfx.lerpColor(n4, coreColor, d4);
                    } else {
                        d3 = d4 < 0.15 ? 0.55 + 0.45 * d4 / 0.15 : 1.0 - 0.6 * (d4 - 0.15) / 0.85;
                        d2 = smoothRamp(d4, 0.22) * (1.0 - d4) * 0.62;
                        n5 = d4 < 0.4 ? LarpGfx.lerpColor(coreColor, fireColor, d4 / 0.4) : LarpGfx.lerpColor(fireColor, n3, (d4 - 0.4) / 0.6);
                    }
                    int alpha = (int) Math.round(clamp(d2 * opacity, 0.0, 1.0) * 255.0);
                    if (alpha == 0) continue;
                    int argb = (alpha << 24) | (n5 & 0xFFFFFF);
                    double size = (double) this.P[k] * d3;
                    double stretchY = this.Z[k] ? 1.4 : 1.8;
                    double cos = Math.cos(this.R[k]);
                    double sin = Math.sin(this.R[k]);
                    double rx = this.J[k] - cam.pos.x;
                    double ry = this.o[k] - cam.pos.y;
                    double rz = this.H[k] - cam.pos.z;
                    LarpGfx.glColorARGB(argb);
                    for (int v = 0; v < 4; ++v) {
                        double d10 = (v == 0 || v == 3) ? -1.0 : 1.0;
                        double d11 = (v < 2) ? -1.0 : 1.0;
                        double d12 = (d10 * cos - d11 * stretchY * sin) * size;
                        double d13 = (d10 * sin + d11 * stretchY * cos) * size;
                        GL11.glTexCoord2f((float) ((d10 + 1.0) * 0.5), (float) ((d11 + 1.0) * 0.5));
                        GL11.glVertex3d(
                                rx + cam.right.x * d12 + cam.up.x * d13,
                                ry + cam.right.y * d12 + cam.up.y * d13,
                                rz + cam.right.z * d12 + cam.up.z * d13);
                    }
                }
            }
            GL11.glEnd();
            LarpGfx.blendTranslucent();
            GL11.glDisable(GL11.GL_TEXTURE_2D);
        }
    }
}
