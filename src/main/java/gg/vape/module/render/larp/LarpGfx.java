package gg.vape.module.render.larp;

import gg.vape.Vape;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RenderManager;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * Ported from LarpClient: ei (colors), u9 (curves), qd (ribbon strips / Barry-Goldman spline),
 * f1 (strip + sprite + ring + cash + heavy shard rendering), e (Heavy polyhedron), y ($100 curved banknote).
 * Colors are ARGB ints exactly like the original. Java 8 compatible.
 */
public final class LarpGfx {
    private LarpGfx() {}

    // ---------------------------------------------------------------- vec
    public static final class V3 {
        public final double x, y, z;
        public V3(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
        public V3 add(V3 o) { return new V3(x + o.x, y + o.y, z + o.z); }
        public V3 add(double dx, double dy, double dz) { return new V3(x + dx, y + dy, z + dz); }
        public V3 sub(V3 o) { return new V3(x - o.x, y - o.y, z - o.z); }
        public V3 mul(double s) { return new V3(x * s, y * s, z * s); }
        public double dot(V3 o) { return x * o.x + y * o.y + z * o.z; }
        public V3 cross(V3 o) { return new V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x); }
        public double lenSq() { return x * x + y * y + z * z; }
        public double dist(V3 o) { return Math.sqrt(distSq(o)); }
        public double distSq(V3 o) { double a = x - o.x, b = y - o.y, c = z - o.z; return a * a + b * b + c * c; }
        public V3 norm() { double l = Math.sqrt(lenSq()); return l < 1.0E-12 ? this : new V3(x / l, y / l, z / l); }
        public V3 lerp(V3 o, double t) { return new V3(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t); }
    }

    // ---------------------------------------------------------------- ei
    public static final int THEME_A = 0xFFFF3376, THEME_F = 0xFF3296FF;

    public static double clamp(double v, double lo, double hi) { return v < lo ? lo : (v > hi ? hi : v); }
    /** ei.D: replace alpha. */
    public static int withAlpha(int c, double a) { return (c & 0xFFFFFF) | ((int) (clamp(a, 0.0, 1.0) * 255.0) << 24); }
    /** ei.R: multiply alpha. */
    public static int mulAlpha(int c, double m) { return withAlpha(c, (double) (c >>> 24) / 255.0 * m); }
    /** ei.W: per channel lerp n -> n2 by d. */
    public static int mix(int n, int n2, double d) {
        d = clamp(d, 0.0, 1.0);
        int r = 0;
        for (int i = 0; i <= 24; i += 8) {
            r |= (int) ((double) (n >>> i & 0xFF) * (1.0 - d) + (double) (n2 >>> i & 0xFF) * d) << i;
        }
        return r;
    }
    public static int hsb(float h, float s, float b) { return java.awt.Color.HSBtoRGB(h, s, b); }
    public static int argb(java.awt.Color c) { return (c.getAlpha() << 24) | (c.getRed() << 16) | (c.getGreen() << 8) | c.getBlue(); }
    public static int argb(java.awt.Color c, double alpha) { return withAlpha(argb(c), alpha); }
    /** gd.R rainbow. */
    public static int rainbow(double time, int idx) {
        long l = ((long) (time * 1000.0) / 12L + (long) idx * 14L) % 360L;
        return hsb((float) l / 360.0f, 0.7f, 1.0f) | 0xFF000000;
    }

    // ---------------------------------------------------------------- u9
    public static double smooth(double d) { d = clamp(d, 0.0, 1.0); return d * d * (3.0 - 2.0 * d); }

    /** u9.u.E : ordinal 0 LINEAR, 1 SMOOTH, 2 FADE_IN_OUT, 3 HOLD_FADE, 4 QUICK_FADE. */
    public static double alphaCurve(int k, double d) {
        d = clamp(d, 0.0, 1.0);
        switch (k) {
            case 0: return 1.0 - d;
            case 1: return smooth(Math.min(d / 0.08, 1.0)) * smooth(1.0 - d);
            case 2: return smooth(Math.min(d / 0.15, 1.0)) * smooth(Math.min((1.0 - d) / 0.55, 1.0));
            case 3: return smooth(Math.min(d / 0.06, 1.0)) * smooth(Math.min((1.0 - d) / 0.3, 1.0));
            default: return smooth(Math.min(d / 0.04, 1.0)) * Math.pow(1.0 - d, 3.0);
        }
    }

    /** u9.o.j : size curve. 0 const, 1 linear down, 2 smooth up, 3 pop, 4 pulse. */
    public static double sizeCurve(int k, double d) {
        d = clamp(d, 0.0, 1.0);
        switch (k) {
            case 0: return 1.0;
            case 1: return 1.0 - d;
            case 2: return 0.15 + 0.85 * smooth(d);
            case 3: return (d < 0.16 ? 1.18 * smooth(d / 0.16) : 1.0 + 0.18 * Math.exp(-(d - 0.16) * 15.0)) * Math.min(1.0, (1.0 - d) / 0.25);
            default: return (0.8 + 0.2 * Math.sin(d * Math.PI * 6.0)) * Math.min(1.0, d / 0.08);
        }
    }

    /** ce.b width curve: 0 CONSTANT, 1 TAPER_TAIL, 2 TAPER_BOTH, 3 HEAD_HEAVY. */
    public static double widthCurve(int k, double d) {
        switch (k) {
            case 0: return 1.0;
            case 1: return d * d;
            case 2: return Math.sin(Math.PI * d);
            default: return Math.pow(d, 3.0) * 1.4;
        }
    }

    // ---------------------------------------------------------------- camera
    public static final class Cam {
        public V3 pos, right, up;
    }

    public static Cam camera() {
        Cam c = new Cam();
        c.pos = new V3(
                RenderManager.getInterpolatedRenderPosX(),
                RenderManager.getInterpolatedRenderPosY(),
                RenderManager.getInterpolatedRenderPosZ()
        );
        double yawDeg = 0.0, pitchDeg = 0.0;
        try {
            RenderManager rm = Minecraft.D();
            // In Vape's MRenderManager, getPlayerViewX() is playerViewY (yaw), getPlayerViewY() is playerViewX (pitch)
            yawDeg = rm.getPlayerViewX();
            pitchDeg = rm.getPlayerViewY();
        } catch (Throwable t) {
            try {
                yawDeg = Minecraft.thePlayer().getRotationYaw();
                pitchDeg = Minecraft.thePlayer().getRotationPitch();
            } catch (Throwable ignored) {}
        }
        double yaw = Math.toRadians(yawDeg);
        double pitch = Math.toRadians(pitchDeg);
        double rX = -Math.cos(yaw), rZ = -Math.sin(yaw);
        c.right = new V3(rX, 0.0, rZ);
        c.up = new V3(-Math.sin(yaw) * Math.sin(pitch), Math.cos(pitch), Math.cos(yaw) * Math.sin(pitch));
        return c;
    }

    // ---------------------------------------------------------------- GL state
    public static void beginWorld() {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(false);
        GL11.glShadeModel(GL11.GL_SMOOTH);
    }

    public static void endWorld() {
        GL11.glPopAttrib();
    }

    public static void blend(boolean additive) {
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, additive ? GL11.GL_ONE : GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    public static void color(int argb) {
        GL11.glColor4f((argb >> 16 & 0xFF) / 255.0f, (argb >> 8 & 0xFF) / 255.0f, (argb & 0xFF) / 255.0f, (argb >>> 24) / 255.0f);
    }

    // ---------------------------------------------------------------- textures
    private static final int[] TEX_IDS = new int[]{-1, -1, -1, -1, -1, -1, -1};
    private static final String[] TEX_PATHS = new String[]{
            "assets/larp/textures/particles/effects.png",
            "assets/larp/textures/particles/bloom.png",
            "assets/larp/textures/particles/pearl_bloom.png",
            "assets/larp/textures/particles/hitfx.png",
            "assets/larp/textures/particles/cash.png",
            "assets/larp/textures/particles/flame.png",
            "assets/larp/models/hats/dominus.png"
    };
    public static final String TEX_FLAME = "/assets/larp/textures/particles/flame.png";

    public static double nowSeconds() { return System.nanoTime() * 1.0E-9; }
    public static void begin3D() { beginWorld(); }
    public static void end3D() { endWorld(); }
    public static void glColorARGB(int argb) { color(argb); }
    public static int lerpColor(int a, int b, double t) { return mix(a, b, t); }
    public static void blendTranslucent() { blend(false); }
    public static void blendAdditive() { blend(true); }
    public static void bindTexture(String path) {
        int idx = path.contains("flame.png") ? 5 : (path.contains("dominus.png") ? 6 : 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas(idx));
    }

    private static int uploadImage(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        ByteBuffer buf = BufferUtils.createByteBuffer(w * h * 4);
        for (int p : px) {
            buf.put((byte) (p >> 16 & 0xFF)).put((byte) (p >> 8 & 0xFF)).put((byte) (p & 0xFF)).put((byte) (p >>> 24));
        }
        buf.flip();
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, 33071);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, 33071);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        return id;
    }

    private static int loadAtlas(int which) {
        String path = TEX_PATHS[which];
        try {
            InputStream in = LarpGfx.class.getResourceAsStream("/" + path);
            if (in == null) {
                byte[] b = Vape.readResource(path);
                if (b != null && b.length > 0) in = new ByteArrayInputStream(b);
            }
            if (in != null) {
                BufferedImage img = ImageIO.read(in);
                in.close();
                if (img != null) return uploadImage(img);
            }
        } catch (Throwable ignored) {}
        try {
            String b64 = which == 0 ? LarpAssets.EFFECTS : (which == 2 ? LarpAssets.PEARL_BLOOM : LarpAssets.BLOOM);
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(b64)));
            if (img != null) return uploadImage(img);
        } catch (Throwable ignored) {}
        return 0;
    }

    /**
     * atlas 0 = effects.png (9 cells), 1 = bloom.png (9 cells), 2 = pearl_bloom.png (full),
     * 3 = hitfx.png (9 cells), 4 = cash.png (1056x256 $100 bill).
     */
    public static int atlas(int which) {
        if (which < 0 || which >= TEX_IDS.length) which = 0;
        if (TEX_IDS[which] < 0) TEX_IDS[which] = loadAtlas(which);
        return TEX_IDS[which];
    }

    /** jq.i: single full-UV billboard sprite using pearl_bloom.png (call between spriteBegin(2, true) and spriteEnd()). */
    public static void pearlSprite(Cam cam, V3 pos, double width, int argb) {
        double half = width * 0.5;
        double rx = pos.x - cam.pos.x, ry = pos.y - cam.pos.y, rz = pos.z - cam.pos.z;
        color(argb);
        int[] fx = {-1, 1, 1, -1};
        int[] fy = {1, 1, -1, -1};
        for (int i = 0; i < 4; i++) {
            double dx = (cam.right.x * fx[i] + cam.up.x * fy[i]) * half;
            double dy = (cam.right.y * fx[i] + cam.up.y * fy[i]) * half;
            double dz = (cam.right.z * fx[i] + cam.up.z * fy[i]) * half;
            GL11.glTexCoord2f(fx[i] < 0 ? 0.0f : 1.0f, fy[i] < 0 ? 0.0f : 1.0f);
            GL11.glVertex3d(rx + dx, ry + dy, rz + dz);
        }
    }

    // ---------------------------------------------------------------- sprites (f1.v / f1.U)
    public static final int SH_P = 0, SH_F = 1, SH_X = 2, SH_L = 3, SH_S = 4, SH_E = 5, SH_Y = 6, SH_D = 7, SH_T = 8, SH_N = 9, SH_EE = 10, SH_G = 11, SH_M = 12;

    /** f1.W cell mapping. */
    public static int cell(int shape) {
        switch (shape) {
            case SH_F: return 0;
            case SH_X: return 1;
            case SH_P: return 2;
            case SH_L: case SH_Y: return 3;
            case SH_T: return 4;
            case SH_N: case SH_S: return 5;
            case SH_EE: return 6;
            case SH_G: return 7;
            default: return 8;
        }
    }

    public static void spriteBegin(int atlas, boolean additive) {
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas(atlas));
        blend(additive);
        GL11.glBegin(GL11.GL_QUADS);
    }

    public static void spriteEnd() {
        GL11.glEnd();
    }

    /** One billboard sprite. (x,y,z) world, size is half extent, rot radians, (vx,vy,vz) velocity for streak shapes. */
    public static void sprite(Cam cam, double x, double y, double z, double size, double rot, int argb, int shape, double vx, double vy, double vz) {
        int n3 = cell(shape);
        double stretch = 1.0;
        if (shape == SH_E || shape == SH_P) {
            rot = Math.atan2(vx * cam.up.x + vy * cam.up.y + vz * cam.up.z, vx * cam.right.x + vy * cam.right.y + vz * cam.right.z);
            stretch = shape == SH_E ? 3.0 : 1.6;
        }
        double cs = Math.cos(rot), sn = Math.sin(rot);
        color(argb);
        double rx = x - cam.pos.x, ry = y - cam.pos.y, rz = z - cam.pos.z;
        for (int k = 0; k < 4; k++) {
            double cx = (k == 0 || k == 3) ? -1.0 : 1.0;
            double cy = k < 2 ? -1.0 : 1.0;
            double a = (cx * stretch * cs - cy * sn) * size;
            double b = (cx * stretch * sn + cy * cs) * size;
            GL11.glTexCoord2f((float) (((double) n3 + (cx + 1.0) * 0.5) / 9.0), (float) ((cy + 1.0) * 0.5));
            GL11.glVertex3d(rx + cam.right.x * a + cam.up.x * b, ry + cam.right.y * a + cam.up.y * b, rz + cam.right.z * a + cam.up.z * b);
        }
    }

    // ---------------------------------------------------------------- y.java ($100 curved banknote, 18 quads) & e.java (Heavy 8-face polyhedron)
    private static final int[][] CASH_QUADS = new int[18][4];
    private static final double[] HEAVY_VERTS = new double[]{
            0.0, 1.15, 0.0,
            0.0, -0.8, 0.0,
            -0.5, 0.0, 0.0,
            0.0, 0.0, -0.32,
            0.6, 0.1, 0.0,
            0.0, 0.0, 0.4
    };
    private static final int[][] HEAVY_FACES = new int[][]{
            {0, 3, 2}, {0, 4, 3}, {0, 5, 4}, {0, 2, 5},
            {1, 2, 3}, {1, 3, 4}, {1, 4, 5}, {1, 5, 2}
    };

    static {
        for (int i = 0; i < 4; i++) {
            int n = i * 4, n2 = n + 4;
            CASH_QUADS[i * 4] = new int[]{n, n2, n2 + 1, n + 1};
            CASH_QUADS[i * 4 + 1] = new int[]{n + 3, n2 + 3, n2 + 2, n + 2};
            CASH_QUADS[i * 4 + 2] = new int[]{n + 1, n2 + 1, n2 + 3, n + 3};
            CASH_QUADS[i * 4 + 3] = new int[]{n + 2, n2 + 2, n2, n};
        }
        CASH_QUADS[16] = new int[]{0, 1, 3, 2};
        CASH_QUADS[17] = new int[]{18, 19, 17, 16};
    }

    private static boolean cashIsRim(int q) { return q >= 16 || q % 4 >= 2; }

    private static double cashU(int q, int v) {
        if (cashIsRim(q)) return 0.0014204545454545455;
        int n3 = CASH_QUADS[q][v] / 4;
        return q % 4 == 0 ? (8.5 + (double) n3 * 511.0 / 4.0) / 1056.0 : (536.5 + (double) (4 - n3) * 511.0 / 4.0) / 1056.0;
    }

    private static double cashV(int q, int v) {
        if (cashIsRim(q)) return 0.005859375;
        return (CASH_QUADS[q][v] % 2 == 1 ? 20.5 : 235.5) / 256.0;
    }

    private static int cashShade(double[] pts, int q, int baseCol) {
        int n3 = CASH_QUADS[q][0] * 3, n4 = CASH_QUADS[q][1] * 3, n5 = CASH_QUADS[q][2] * 3;
        double dx1 = pts[n4] - pts[n3], dy1 = pts[n4 + 1] - pts[n3 + 1], dz1 = pts[n4 + 2] - pts[n3 + 2];
        double dx2 = pts[n5] - pts[n3], dy2 = pts[n5 + 1] - pts[n3 + 1], dz2 = pts[n5 + 2] - pts[n3 + 2];
        double nx = dy1 * dz2 - dz1 * dy2, ny = dz1 * dx2 - dx1 * dz2, nz = dx1 * dy2 - dy1 * dx2;
        double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
        double dot = len < 1.0E-12 ? 0.5 : Math.max(0.0, (-nx * 0.3 + ny * 0.8 + nz * 0.5) / (len * Math.sqrt(0.98)));
        int shaded = mix(baseCol, baseCol & 0xFF000000, 1.0 - (cashIsRim(q) ? 0.6 + 0.2 * dot : 0.72 + 0.28 * dot));
        return (baseCol & 0xFF000000) | (shaded & 0xFFFFFF);
    }

    /** f1.X (9-arg): 18-quad curved $100 banknote using cash.png (atlas 4). */
    public static void drawCashBill(V3 camPos, double x, double y, double z, double size, double yaw, double pitch, double roll, double flutter, int argb) {
        double[] pts = new double[60];
        double cY = Math.cos(yaw), sY = Math.sin(yaw);
        double cP = Math.cos(pitch), sP = Math.sin(pitch);
        double cR = Math.cos(roll), sR = Math.sin(roll);
        for (int i = 0; i < 5; i++) {
            double bx = ((double) i * 0.5 - 1.0) * size;
            double wave = Math.sin((double) i * Math.PI / 4.0 + flutter) * size * 0.1;
            for (int j = 0; j < 4; j++) {
                double by = (double) (j % 2 == 0 ? -1 : 1) * size * 0.421875;
                double bz = wave + (double) (j < 2 ? 1 : -1) * size * 0.004;
                double r1x = cR * bx - sR * by;
                double r1y = sR * bx + cR * by;
                double r2y = cP * r1y - sP * bz;
                double r2z = sP * r1y + cP * bz;
                int n = (i * 4 + j) * 3;
                pts[n] = cY * r1x + sY * r2z;
                pts[n + 1] = r2y;
                pts[n + 2] = -sY * r1x + cY * r2z;
            }
        }
        double rx = x - camPos.x, ry = y - camPos.y, rz = z - camPos.z;
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas(4));
        blend(false);
        GL11.glBegin(GL11.GL_QUADS);
        for (int q = 0; q < 18; q++) {
            int col = cashShade(pts, q, argb);
            color(col);
            for (int v = 0; v < 4; v++) {
                int idx = CASH_QUADS[q][v] * 3;
                GL11.glTexCoord2f((float) cashU(q, v), (float) cashV(q, v));
                GL11.glVertex3d(rx + pts[idx], ry + pts[idx + 1], rz + pts[idx + 2]);
            }
        }
        GL11.glEnd();
    }

    /** f1.X (8-arg): 8-face 3D Heavy polyhedron shard (e.java). */
    public static void drawHeavyShard(V3 camPos, double x, double y, double z, double size, double yaw, double pitch, double roll, int argb) {
        double[] pts = new double[18];
        double cY = Math.cos(yaw), sY = Math.sin(yaw);
        double cP = Math.cos(pitch), sP = Math.sin(pitch);
        double cR = Math.cos(roll), sR = Math.sin(roll);
        for (int i = 0; i < HEAVY_VERTS.length; i += 3) {
            double d11 = HEAVY_VERTS[i] * cR - HEAVY_VERTS[i + 1] * sR;
            double d12 = HEAVY_VERTS[i] * sR + HEAVY_VERTS[i + 1] * cR;
            double d13 = d12 * sP + HEAVY_VERTS[i + 2] * cP;
            d12 = d12 * cP - HEAVY_VERTS[i + 2] * sP;
            pts[i] = (d11 * cY + d13 * sY) * size;
            pts[i + 1] = d12 * size;
            pts[i + 2] = (-d11 * sY + d13 * cY) * size;
        }
        double rx = x - camPos.x, ry = y - camPos.y, rz = z - camPos.z;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        blend(false);
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int f = 0; f < HEAVY_FACES.length; f++) {
            int n3 = HEAVY_FACES[f][0] * 3, n4 = HEAVY_FACES[f][1] * 3, n5 = HEAVY_FACES[f][2] * 3;
            double dx1 = pts[n4] - pts[n3], dy1 = pts[n4 + 1] - pts[n3 + 1], dz1 = pts[n4 + 2] - pts[n3 + 2];
            double dx2 = pts[n5] - pts[n3], dy2 = pts[n5 + 1] - pts[n3 + 1], dz2 = pts[n5 + 2] - pts[n3 + 2];
            double nx = dy1 * dz2 - dz1 * dy2, ny = dz1 * dx2 - dx1 * dz2, nz = dx1 * dy2 - dy1 * dx2;
            double shade = 0.68 + 0.32 * Math.max(0.0, (nx * 0.3 + ny * 0.8 + nz * 0.52) / Math.max(1.0E-12, Math.sqrt(nx * nx + ny * ny + nz * nz)));
            int col = argb & 0xFF000000;
            for (int b = 0; b <= 16; b += 8) col |= (int) ((double) (argb >>> b & 0xFF) * shade) << b;
            color(col);
            GL11.glVertex3d(rx + pts[n3], ry + pts[n3 + 1], rz + pts[n3 + 2]);
            GL11.glVertex3d(rx + pts[n4], ry + pts[n4 + 1], rz + pts[n4 + 2]);
            GL11.glVertex3d(rx + pts[n5], ry + pts[n5 + 1], rz + pts[n5 + 2]);
        }
        GL11.glEnd();
    }

    /** f1.E: 64-segment 3D shockwave ring oriented along normal (nx, ny, nz). */
    public static void drawRingOriented(V3 camPos, double x, double y, double z, double radius, double thickness, int col, double nx, double ny, double nz) {
        if ((col >>> 24) == 0 || radius <= 0.001) return;
        V3 n = new V3(nx, ny, nz).norm();
        V3 ref = Math.abs(n.y) < 0.9 ? new V3(0.0, 1.0, 0.0) : new V3(1.0, 0.0, 0.0);
        V3 u = n.cross(ref).norm();
        V3 v = n.cross(u).norm();
        int outerCol = mulAlpha(col, 0.15);
        double rx = x - camPos.x, ry = y - camPos.y, rz = z - camPos.z;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        int segs = 64;
        for (int i = 0; i <= segs; i++) {
            double a = (i % segs) * (Math.PI * 2.0 / segs);
            double cs = Math.cos(a), sn = Math.sin(a);
            double dx = u.x * cs + v.x * sn, dy = u.y * cs + v.y * sn, dz = u.z * cs + v.z * sn;
            color(col);
            GL11.glVertex3d(rx + dx * radius, ry + dy * radius, rz + dz * radius);
            color(outerCol);
            double rOut = radius + thickness;
            GL11.glVertex3d(rx + dx * rOut, ry + dy * rOut, rz + dz * rOut);
        }
        GL11.glEnd();
    }

    // ---------------------------------------------------------------- qd.x strip
    public static final class Strip {
        public final V3[] Q;
        public final V3[] S;
        public final double[] g;
        public final int[] M;
        public int w;
        public double C = Double.POSITIVE_INFINITY;

        public Strip(int n) { Q = new V3[n]; S = new V3[n]; g = new double[n]; M = new int[n]; }
        public void reset() { w = 0; }
        public void add(V3 p, double width, int color) {
            if (w == Q.length) return;
            Q[w] = p; g[w] = width; M[w++] = color;
        }

        public void taper() {
            if (w < 2) return;
            double d = 0.0;
            for (int i = 1; i < w; i++) d += Q[i - 1].dist(Q[i]);
            if (d < 1.0E-8) return;
            double d2 = d * 0.18, d3 = 0.0;
            g[0] = 0.0;
            M[0] = M[0] & 0xFFFFFF;
            for (int i = 1; i < w; i++) {
                d3 += Q[i - 1].dist(Q[i]);
                if (d3 >= d2) break;
                double d4 = smooth(d3 / d2);
                g[i] = g[i] * d4;
                M[i] = mulAlpha(M[i], d4);
            }
        }

        public void sides(V3 camPos) {
            if (w < 2) return;
            V3 prev = up(Q[0], Q[1], camPos, new V3(1.0, 0.0, 0.0));
            S[0] = prev.mul(g[0] * 0.5);
            for (int i = 1; i < w; i++) {
                V3 next = i + 1 < w ? up(Q[i], Q[i + 1], camPos, prev) : prev;
                if (next.dot(prev) < 0.0) next = next.mul(-1.0);
                V3 sum = prev.add(next);
                V3 mid = sum.lenSq() < 1.0E-12 ? prev : sum.norm();
                double d = Math.min(2.0, 1.0 / Math.max(0.5, Math.abs(mid.dot(next))));
                S[i] = mid.mul(g[i] * 0.5 * d);
                prev = next;
            }
        }

        private static V3 up(V3 a, V3 b, V3 cam, V3 fallback) {
            V3 dir = b.sub(a);
            V3 cr = dir.cross(cam.sub(a));
            if (cr.lenSq() >= 1.0E-12) return cr.norm();
            if (dir.lenSq() < 1.0E-12) return fallback;
            V3 n = dir.norm();
            V3 proj = fallback.sub(n.mul(fallback.dot(n)));
            if (proj.lenSq() >= 1.0E-12) return proj.norm();
            V3 alt = Math.abs(n.y) < 0.9 ? new V3(0.0, 1.0, 0.0) : new V3(0.0, 0.0, 1.0);
            return n.cross(alt).norm();
        }

        public boolean visible(V3 camPos) {
            for (int i = 1; i < w; i++) {
                if (Q[i - 1].distSq(camPos) <= C && Q[i - 1].distSq(Q[i]) >= 1.0E-10
                        && (g[i - 1] > 0.0 || g[i] > 0.0) && ((M[i - 1] >>> 24) > 0 || (M[i] >>> 24) > 0)) return true;
            }
            return false;
        }
    }

    // ---------------------------------------------------------------- qd.p spline
    public static final class Spline {
        private V3 m, q, n, g;
        private double v, c, r;

        public void set(V3 p0, V3 p1, V3 p2, V3 p3) {
            m = p0; q = p1; n = p2; g = p3;
            v = Math.sqrt(p0.dist(p1));
            c = Math.sqrt(p1.dist(p2));
            r = Math.sqrt(p2.dist(p3));
        }

        public V3 at(double d) {
            if (d <= 0.0) return q;
            if (d >= 1.0) return n;
            if (v < 1.0E-6 || c < 1.0E-6 || r < 1.0E-6) return q.lerp(n, d);
            double d5 = v + d * c;
            double d6 = d5 / v, d7 = (d5 - v) / c, d8 = (d5 - v - c) / r, d9 = d5 / (v + c), d10 = (d5 - v) / (c + r);
            return new V3(z(m.x, q.x, n.x, g.x, d6, d7, d8, d9, d10), z(m.y, q.y, n.y, g.y, d6, d7, d8, d9, d10), z(m.z, q.z, n.z, g.z, d6, d7, d8, d9, d10));
        }

        private static double l(double t, double a, double b) { return a + t * (b - a); }

        private static double z(double d, double d2, double d3, double d4, double d5, double d6, double d7, double d8, double d9) {
            double a = l(d5, d, d2), b = l(d6, d2, d3), c = l(d7, d3, d4);
            double e = l(d8, a, b), f = l(d9, b, c);
            return l(d6, e, f);
        }
    }

    // ---------------------------------------------------------------- strip rendering (f1.G / f1.d)
    private static int layerColor(int n2, int k, boolean layered) {
        if (!layered) return n2;
        return k < 2 ? mulAlpha(n2, k == 0 ? 0.07 : 0.3) : mix(n2, (n2 & 0xFF000000) | 0xFFFFFF, 0.48);
    }

    public static void vtx(V3 p, V3 cam, int c) {
        color(c);
        GL11.glVertex3d(p.x - cam.x, p.y - cam.y, p.z - cam.z);
    }

    public static void drawStrip(Strip x, boolean layered, V3 cam) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBegin(GL11.GL_QUADS);
        for (int k = 0; k < (layered ? 3 : 1); k++) {
            double d2 = !layered ? 1.0 : (k == 0 ? 2.5 : (k == 1 ? 1.25 : 0.23));
            for (int i = 1; i < x.w; i++) {
                V3 a = x.Q[i - 1], b = x.Q[i];
                if (a.distSq(cam) > x.C || a.distSq(b) < 1.0E-10) continue;
                V3 s0 = x.S[i - 1].mul(d2), s1 = x.S[i].mul(d2);
                int c0 = layerColor(x.M[i - 1], k, layered), c1 = layerColor(x.M[i], k, layered);
                vtx(a.add(s0), cam, c0);
                vtx(b.add(s1), cam, c1);
                vtx(b.sub(s1), cam, c1);
                vtx(a.sub(s0), cam, c0);
            }
        }
        GL11.glEnd();
    }

    public static void drawStripCore(Strip x, double core, V3 cam) {
        core = clamp(core, 0.0, 0.95);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBegin(GL11.GL_QUADS);
        for (int k = 1; k < x.w; k++) {
            V3 a = x.Q[k - 1], b = x.Q[k];
            if (a.distSq(cam) > x.C || a.distSq(b) < 1.0E-10) continue;
            V3 sa = x.S[k - 1], sb = x.S[k];
            int n2 = x.M[k - 1], n3 = x.M[k];
            if ((n2 >>> 24) == 0 && (n3 >>> 24) == 0) continue;
            int n4 = n2 & 0xFFFFFF, n5 = n3 & 0xFFFFFF;
            if (core > 0.0) {
                vtx(a.add(sa.mul(core)), cam, n2);
                vtx(b.add(sb.mul(core)), cam, n3);
                vtx(b.sub(sb.mul(core)), cam, n3);
                vtx(a.sub(sa.mul(core)), cam, n2);
            }
            for (int i = -1; i <= 1; i += 2) {
                double d3 = core * i;
                vtx(a.add(sa.mul(d3)), cam, n2);
                vtx(b.add(sb.mul(d3)), cam, n3);
                vtx(b.add(sb.mul(i)), cam, n5);
                vtx(a.add(sa.mul(i)), cam, n4);
            }
        }
        GL11.glEnd();
    }

    /** Thick camera-facing segment, from f1.g. */
    public static void segment(Cam cam, V3 a, V3 b, double w0, double w1, int c0, int c1) {
        V3 dir = b.sub(a);
        V3 cr = dir.cross(cam.pos.sub(a));
        if (cr.lenSq() < 1.0E-14) return;
        V3 side = cr.norm();
        V3 s0 = side.mul(w0 * 0.5), s1 = side.mul(w1 * 0.5);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBegin(GL11.GL_QUADS);
        vtx(a.add(s0), cam.pos, c0);
        vtx(b.add(s1), cam.pos, c1);
        vtx(b.sub(s1), cam.pos, c1);
        vtx(a.sub(s0), cam.pos, c0);
        GL11.glEnd();
    }
}
