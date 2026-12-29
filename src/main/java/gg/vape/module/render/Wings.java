package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventRender3D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.larp.LarpGfx;
import gg.vape.module.render.larp.LarpGfx.Cam;
import gg.vape.module.render.larp.LarpGfx.V3;
import gg.vape.unmap.ModeSelection;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityLivingBase;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.WorldClient;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.lwjgl.opengl.GL11;

/**
 * Larp WingsModule / ho / i9 adapted to Minecraft 1.8.9.
 * Keeps the original Luminous mesh, colors and grounded animation equations,
 * and renders the game's textured dragon wing and wing-tip parts.
 * The world-render hook uses ho.o's upright attachment fallback; modern native
 * torso capture and Larp's shared offscreen bloom are not available here.
 */
public class Wings extends Mod {
    private final ModeSelection luminousOpt = new ModeSelection("Luminous");
    private final ModeSelection enderDragonOpt = new ModeSelection("Ender Dragon");

    private final BooleanValue self;
    private final BooleanValue friends;
    private final BooleanValue others;
    private final NumberValue size;
    private final BooleanValue customColors;
    private final ColorValue color1;
    private final ColorValue color2;
    private final ModeValue style;
    private final ColorValue dragonColor;

    private static final int[] L = new int[]{4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 0};
    private static final float[] D = new float[]{0.27f, 0.2f, 0.2f, 0.1f};
    private static final List<Point3D> BASE_POINTS = initBasePoints();
    private static final List<QuadFace> FACES = initFaces();
    private static final List<BoneLine> BONES = initBones();

    // Per-entity smoothed animation damper (ho.b)
    private static final class WingDamper {
        boolean initialized;
        float lastTick;
        float sneak;
        float walk;
        float airborne;
        float dtTicks;
        float dragonPhase;
        V3 lastPos;

        void update(float tick, boolean isSneak, float walkSpeed, boolean isAirborne, V3 pos) {
            float w = (float) LarpGfx.clamp(walkSpeed, 0.0, 1.0);
            boolean reset = !this.initialized || tick < this.lastTick || (tick - this.lastTick) > 10.0f
                    || (this.lastPos != null && pos.distSq(this.lastPos) > 64.0);
            if (reset) {
                this.sneak = isSneak ? 1.0f : 0.0f;
                this.walk = w;
                this.airborne = isAirborne ? 1.0f : 0.0f;
                this.dtTicks = 0.0f;
            } else {
                float dtSec = (float) LarpGfx.clamp((tick - this.lastTick) * 0.05, 0.0, 0.1);
                float a1 = 1.0f - (float) Math.exp(-dtSec / 0.13f);
                float a2 = 1.0f - (float) Math.exp(-dtSec / 0.19f);
                this.sneak += ((isSneak ? 1.0f : 0.0f) - this.sneak) * a1;
                this.airborne += ((isAirborne ? 1.0f : 0.0f) - this.airborne) * a1;
                this.walk += (w - this.walk) * a2;
                this.dtTicks = dtSec * 20.0f;
            }
            this.lastTick = tick;
            this.lastPos = pos;
            this.initialized = true;
        }

        void stepDragonPhase(float omega) {
            this.dragonPhase = (float) ((this.dragonPhase + this.dtTicks * omega) % (Math.PI * 2.0));
        }
    }

    // Transformed world-space wing instance (ho.o)
    private static final class WingWorld {
        final V3[] pts;
        final V3 normal;
        final int primary;
        final int secondary;
        final float size;
        final float pulse;

        WingWorld(V3[] pts, V3 normal, int primary, int secondary, float size, float pulse) {
            this.pts = pts;
            this.normal = normal;
            this.primary = primary;
            this.secondary = secondary;
            this.size = size;
            this.pulse = pulse;
        }
    }

    private final Map<Object, WingDamper> dampers = new IdentityHashMap<Object, WingDamper>();
    private Object animationWorld;
    private WingsDragonModel dragonModel;
    private boolean dragonModelFailed;

    public Wings() {
        super("Wings", -16711936, Category.RENDER, "Wear luminous membrane wings or Ender Dragon wings");

        this.self = BooleanValue.create(this, "Self", true, "Show your wings in third person");
        this.friends = BooleanValue.create(this, "Friends", true, "Show wings on friends");
        this.others = BooleanValue.create(this, "Others", false, "Show wings on other players");
        this.size = NumberValue.create(this, "Size", "#.##", "x", 0.75, 1.0, 1.35, 0.05, "Wing size");
        this.customColors = BooleanValue.create(this, "Custom Colors", true, "Cycle between your two colors");
        this.color1 = ColorValue.create(this, "Color 1", new Color(0xFF, 0x32, 0x96, 0xFF));
        this.color2 = ColorValue.create(this, "Color 2", new Color(0x32, 0x96, 0xFF, 0xFF));
        this.style = ModeValue.create((Object) this, "Style", this.luminousOpt, this.luminousOpt, this.enderDragonOpt);
        this.dragonColor = ColorValue.create(this, "Dragon Color", Color.WHITE);

        this.addValue(this.self, this.friends, this.others, this.size,
                this.customColors, this.color1, this.color2, this.style, this.dragonColor);
    }

    @Override
    public void onDisable() {
        this.dampers.clear();
        this.animationWorld = null;
        this.dragonModelFailed = false;
    }

    private static final class Point3D {
        final float x, y, z;
        Point3D(float x, float y, float z) { this.x = x; this.y = y; this.z = z; }
    }

    private static final class QuadFace {
        final int a, b, c, d;
        QuadFace(int a, int b, int c, int d) { this.a = a; this.b = b; this.c = c; this.d = d; }
    }

    private static final class BoneLine {
        final int a, b;
        final float width;
        final boolean ridge;
        BoneLine(int a, int b, float width, boolean ridge) { this.a = a; this.b = b; this.width = width; this.ridge = ridge; }
    }

    private static Point3D lerp(Point3D p1, Point3D p2, float f) {
        return new Point3D(p1.x + (p2.x - p1.x) * f, p1.y + (p2.y - p1.y) * f, p1.z + (p2.z - p1.z) * f);
    }

    private static List<Point3D> initBasePoints() {
        ArrayList<Point3D> list = new ArrayList<Point3D>();
        list.add(new Point3D(0.0f, 0.0f, 0.0f));
        list.add(new Point3D(0.21f, 0.29f, -0.015f));
        list.add(new Point3D(0.48f, 0.47f, 0.045f));
        list.add(new Point3D(1.14f, 0.49f, 0.05f));
        list.add(new Point3D(1.52f, 0.12f, 0.08f));
        list.add(new Point3D(0.0f, 0.0f, 0.0f));
        list.add(new Point3D(0.0f, 0.0f, 0.0f));
        list.add(new Point3D(1.18f, -0.45f, 0.06f));
        list.add(new Point3D(0.0f, 0.0f, 0.0f));
        list.add(new Point3D(0.0f, 0.0f, 0.0f));
        list.add(new Point3D(0.68f, -0.55f, 0.03f));
        list.add(new Point3D(0.0f, 0.0f, 0.0f));
        list.add(new Point3D(0.0f, 0.0f, 0.0f));
        list.add(new Point3D(0.1f, -0.7f, 0.005f));
        list.add(new Point3D(0.0f, 0.0f, 0.0f));
        list.add(new Point3D(0.0f, 0.0f, 0.0f));

        for (int i = 0; i < 4; ++i) {
            Point3D p2 = list.get(L[i * 3]);
            Point3D p3 = list.get(L[i * 3 + 3]);
            Point3D p4 = lerp(lerp(p2, p3, 0.5f), list.get(2), D[i] * 2.0f);
            for (int j = 1; j < 3; ++j) {
                float f = (float) j / 3.0f;
                list.set(L[i * 3 + j], lerp(lerp(p2, p4, f), lerp(p4, p3, f), f));
            }
        }
        return list;
    }

    private static List<QuadFace> initFaces() {
        ArrayList<QuadFace> list = new ArrayList<QuadFace>();
        for (int j = 0; j < 12; ++j) {
            list.add(new QuadFace(2, 16 + j, 17 + j, 2));
            list.add(new QuadFace(16 + j, L[j], L[j + 1], 17 + j));
        }
        list.add(new QuadFace(0, 1, 2, 28));
        list.add(new QuadFace(2, 3, 4, 16));
        return list;
    }

    private static List<BoneLine> initBones() {
        ArrayList<BoneLine> list = new ArrayList<BoneLine>();
        list.add(new BoneLine(0, 1, 0.028f, true));
        list.add(new BoneLine(1, 2, 0.024f, true));
        list.add(new BoneLine(2, 3, 0.019f, true));
        list.add(new BoneLine(3, 4, 0.012f, false));
        list.add(new BoneLine(2, 19, 0.013f, false));
        list.add(new BoneLine(19, 7, 0.008f, false));
        list.add(new BoneLine(2, 22, 0.012f, false));
        list.add(new BoneLine(22, 10, 0.007f, false));
        list.add(new BoneLine(2, 25, 0.01f, false));
        list.add(new BoneLine(25, 13, 0.005f, false));
        return list;
    }

    /** ho.H: per-vertex membrane color (blends dark obsidian -15526620 with spanwise primary->secondary gradient). */
    private static int membraneColor(WingWorld w, int vIdx) {
        float span = vIdx < 16 ? BASE_POINTS.get(vIdx).x / 1.52f : 0.4f;
        int n3 = LarpGfx.mix(w.primary, w.secondary, LarpGfx.clamp(span, 0.0, 1.0));
        boolean pocketPeak = vIdx >= 16 && (vIdx - 16) % 3 != 0;
        double d3 = pocketPeak ? 0.9 : (vIdx >= 16 ? 0.56 : (vIdx < 3 ? 0.3 : 0.62));
        int baseAlpha = vIdx >= 16 ? 212 : (vIdx < 3 ? 225 : 145);
        int alpha = Math.round((float) (baseAlpha * (n3 >>> 24)) / 255.0f);
        int rgb = LarpGfx.mix(-15526620, n3, d3) & 0xFFFFFF;
        return (Math.min(255, Math.max(0, alpha)) << 24) | rgb;
    }

    /** ho.A: bone / perimeter ribbon color with white core tint and pulse modulation. */
    private static int boneColor(WingWorld w, int vIdx, boolean outerHalo) {
        double span = vIdx >= 16 ? 0.4 : LarpGfx.clamp(BASE_POINTS.get(vIdx).x / 1.52, 0.0, 1.0);
        int n2 = LarpGfx.mix(w.primary, w.secondary, span);
        int baseAlpha = outerHalo ? 88 : 215;
        int alpha = Math.round((float) baseAlpha * w.pulse * (float) (n2 >>> 24) / 255.0f);
        int rgb = LarpGfx.mix(n2, -1, outerHalo ? 0.22 : 0.38) & 0xFFFFFF;
        return (Math.min(255, Math.max(0, alpha)) << 24) | rgb;
    }

    /** Transform a local wing point through the exact ho.o rotation & translation chain into world space. */
    private static V3 transformLocalPoint(V3 entityPos, float bodyYawDeg, float pitchDeg, float anchorY, float anchorZ,
                                          float scale, int side, float hingeX, float hingeZ, float flapDeg, float splayDeg,
                                          float wingPitchDeg, Point3D pt) {
        // 1. Wing local space
        double x = (double) side * pt.x;
        double y = pt.y;
        double z = pt.z;

        // 2. rotateX(wingPitch)
        double rX = Math.toRadians(wingPitchDeg);
        double cX = Math.cos(rX), sX = Math.sin(rX);
        double y1 = y * cX - z * sX;
        double z1 = y * sX + z * cX;
        double x1 = x;

        // 3. rotateZ(side * splay)
        double rZ = Math.toRadians((double) side * splayDeg);
        double cZ = Math.cos(rZ), sZ = Math.sin(rZ);
        double x2 = x1 * cZ - y1 * sZ;
        double y2 = x1 * sZ + y1 * cZ;
        double z2 = z1;

        // 4. rotateY(-side * flap)
        double rY = Math.toRadians((double) (-side) * flapDeg);
        double cY = Math.cos(rY), sY = Math.sin(rY);
        double x3 = x2 * cY + z2 * sY;
        double y3 = y2;
        double z3 = -x2 * sY + z2 * cY;

        // 5. translate(side * hingeX, 0, hingeZ) then scale(scale)
        double x4 = (x3 + (double) side * hingeX) * scale;
        double y4 = y3 * scale;
        double z4 = (z3 + hingeZ) * scale;

        // 6. translate(0, anchorY, anchorZ)
        double x5 = x4;
        double y5 = y4 + anchorY;
        double z5 = z4 + anchorZ;

        // 7. rotateX(pitch) (sneak forward lean)
        double rP = Math.toRadians(pitchDeg);
        double cP = Math.cos(rP), sP = Math.sin(rP);
        double x6 = x5;
        double y6 = y5 * cP - z5 * sP;
        double z6 = y5 * sP + z5 * cP;

        // 8. rotateY(180 - bodyYaw)
        double rB = Math.toRadians(180.0 - bodyYawDeg);
        double cB = Math.cos(rB), sB = Math.sin(rB);
        double wx = x6 * cB + z6 * sB;
        double wy = y6;
        double wz = -x6 * sB + z6 * cB;

        return entityPos.add(wx, wy, wz);
    }

    /** Build deformed WingWorld for one side (-1 or +1) matching ho.O + ho.M + ho.e. */
    private static WingWorld buildWingWorld(V3 entityPos, float bodyYawDeg, float animTick, WingDamper dmp,
                                            float userScale, int side, int primary, int secondary) {
        float sneak = dmp.sneak;
        float walk = dmp.walk;
        float anchorY = 1.38f - 0.42f * sneak;
        float anchorZ = 0.16f;
        float pitchDeg = 18.0f * sneak;
        float walkSpread = 7.0f;
        float amplitude = 11.0f;
        float hingeX = 0.09f;
        float hingeZ = 0.025f;
        float splayBase = -6.0f - 3.0f * sneak;
        float wingPitch = -3.0f;
        float freq = 0.12f;

        float f4 = animTick * freq;
        float f5 = (float) (Math.sin(f4) + 0.16 * Math.sin(f4 * 2.0f)) * amplitude;
        float flapDeg = 18.0f + f5 + walk * walkSpread;
        float splayDeg = splayBase + 3.5f * (float) Math.cos(f4);

        // Deform 29 vertices (ho.M)
        ArrayList<Point3D> pts = new ArrayList<Point3D>(BASE_POINTS);
        Point3D d2 = pts.get(2);
        float pocketZ = 0.075f + 0.018f * (float) Math.sin(f4 - 0.7f);
        for (int i = 0; i < 13; i++) {
            Point3D mid = lerp(d2, pts.get(L[i]), 0.5f);
            pts.add(new Point3D(mid.x, mid.y, mid.z + (i % 3 != 0 ? pocketZ : 0.008f)));
        }
        float f7 = (float) Math.toRadians(8.0f + 7.0f * Math.sin(f4 - 0.65f) + 5.0f * walk + 7.0f * sneak);
        float f8 = (float) Math.toRadians(-4.0f * sneak + 2.0f * Math.sin(f4 - 0.95f));
        for (int i = 3; i < pts.size(); i++) {
            Point3D pt = pts.get(i);
            float f10 = Math.min(1.0f, Math.max(0.0f, pt.x / 0.48f));
            float f11 = f7 * f10;
            float f12 = f8 * f10;
            float dx = pt.x - d2.x, dy = pt.y - d2.y, dz = pt.z - d2.z;
            float rx = dx * (float) Math.cos(f11) + dz * (float) Math.sin(f11);
            float rz = -dx * (float) Math.sin(f11) + dz * (float) Math.cos(f11);
            pts.set(i, new Point3D(
                    d2.x + rx * (float) Math.cos(f12) - dy * (float) Math.sin(f12),
                    d2.y + rx * (float) Math.sin(f12) + dy * (float) Math.cos(f12),
                    d2.z + rz
            ));
        }

        V3[] worldPts = new V3[pts.size()];
        for (int i = 0; i < pts.size(); i++) {
            worldPts[i] = transformLocalPoint(entityPos, bodyYawDeg, pitchDeg, anchorY, anchorZ,
                    userScale, side, hingeX, hingeZ, flapDeg, splayDeg, wingPitch, pts.get(i));
        }
        V3 originW = transformLocalPoint(entityPos, bodyYawDeg, pitchDeg, anchorY, anchorZ,
                userScale, side, hingeX, hingeZ, flapDeg, splayDeg, wingPitch, new Point3D(0.0f, 0.0f, 0.0f));
        V3 normTipW = transformLocalPoint(entityPos, bodyYawDeg, pitchDeg, anchorY, anchorZ,
                userScale, side, hingeX, hingeZ, flapDeg, splayDeg, wingPitch, new Point3D(0.0f, 0.0f, 1.0f));
        V3 normal = normTipW.sub(originW).norm();
        float pulse = 0.88f + 0.12f * (float) Math.sin(f4 - 0.25f);

        return new WingWorld(worldPts, normal, primary, secondary, userScale, pulse);
    }

    /** ho.P: perpendicular dorsal ridge fin on main wing bones. */
    private static void drawRidgeFin(V3 a, V3 b, V3 normal, double width, int c1, int c2, V3 camPos) {
        V3 off = normal.mul(width * 0.4);
        int top1 = LarpGfx.mulAlpha(c1, 0.72), top2 = LarpGfx.mulAlpha(c2, 0.72);
        int bot1 = LarpGfx.mulAlpha(c1, 0.45), bot2 = LarpGfx.mulAlpha(c2, 0.45);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBegin(GL11.GL_QUADS);
        LarpGfx.vtx(a.add(off), camPos, top1);
        LarpGfx.vtx(b.add(off), camPos, top2);
        LarpGfx.vtx(b.sub(off), camPos, bot2);
        LarpGfx.vtx(a.sub(off), camPos, bot1);
        GL11.glEnd();
    }

    /** ho.j: 3D glowing diamond joint cap at wing knuckles (vertices 1 and 2). */
    private static void drawJointDiamond(V3 center, V3 prev, V3 next, V3 normal, double radius, int col, V3 camPos) {
        V3 tangent = next.sub(prev).norm().mul(radius);
        V3 bitangent = tangent.cross(normal).norm().mul(radius);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBegin(GL11.GL_QUADS);
        LarpGfx.vtx(center.add(tangent), camPos, col);
        LarpGfx.vtx(center.add(bitangent), camPos, LarpGfx.mulAlpha(col, 0.75));
        LarpGfx.vtx(center.sub(tangent), camPos, LarpGfx.mulAlpha(col, 0.55));
        LarpGfx.vtx(center.sub(bitangent), camPos, col);
        GL11.glEnd();
    }

    /** Render both wings for one player using LarpClient's 3-pass ho.B + ho.X pipeline. */
    private static void renderLuminousPair(Cam cam, WingWorld left, WingWorld right) {
        WingWorld[] pair = new WingWorld[]{left, right};

        // Pass 1 (ho.t.b): Wide additive perimeter halo
        LarpGfx.blend(true);
        for (WingWorld w : pair) {
            double haloW = 0.047 * w.size;
            for (int i = 0; i < 16; i++) {
                int j = (i + 1) % 16;
                LarpGfx.segment(cam, w.pts[i], w.pts[j], haloW, haloW, boneColor(w, i, true), boneColor(w, j, true));
            }
        }

        // Pass 2 (ho.t.w): Translucent obsidian-gradient membrane + 3D bone ribbons + dorsal ridges + joint diamonds
        LarpGfx.blend(false);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBegin(GL11.GL_QUADS);
        for (WingWorld w : pair) {
            for (QuadFace f : FACES) {
                LarpGfx.vtx(w.pts[f.a], cam.pos, membraneColor(w, f.a));
                LarpGfx.vtx(w.pts[f.b], cam.pos, membraneColor(w, f.b));
                LarpGfx.vtx(w.pts[f.c], cam.pos, membraneColor(w, f.c));
                LarpGfx.vtx(w.pts[f.d], cam.pos, membraneColor(w, f.d));
            }
        }
        GL11.glEnd();

        for (WingWorld w : pair) {
            for (BoneLine b : BONES) {
                int c1 = boneColor(w, b.a, false);
                int c2 = boneColor(w, b.b, false);
                double bw = b.width * w.size;
                LarpGfx.segment(cam, w.pts[b.a], w.pts[b.b], bw, bw, c1, c2);
                if (b.ridge) {
                    drawRidgeFin(w.pts[b.a], w.pts[b.b], w.normal, bw, c1, c2, cam.pos);
                }
            }
            drawJointDiamond(w.pts[1], w.pts[0], w.pts[2], w.normal, 0.045 * w.size, boneColor(w, 1, false), cam.pos);
            drawJointDiamond(w.pts[2], w.pts[1], w.pts[3], w.normal, 0.036 * w.size, boneColor(w, 2, false), cam.pos);
        }

        // Pass 3 (ho.t.G + ho.X): Sharp additive perimeter core + bloom contour + inner rib filaments
        LarpGfx.blend(true);
        for (WingWorld w : pair) {
            double coreW = 0.008 * w.size;
            double bloomW = 0.016 * w.size;
            double ribW = 0.01 * w.size;
            for (int i = 0; i < 16; i++) {
                int j = (i + 1) % 16;
                int c1 = boneColor(w, i, false);
                int c2 = boneColor(w, j, false);
                LarpGfx.segment(cam, w.pts[i], w.pts[j], bloomW, bloomW, LarpGfx.mulAlpha(c1, 0.55), LarpGfx.mulAlpha(c2, 0.55));
                LarpGfx.segment(cam, w.pts[i], w.pts[j], coreW, coreW, c1, c2);
            }
            for (BoneLine b : BONES) {
                if (b.a != 2) continue;
                LarpGfx.segment(cam, w.pts[b.a], w.pts[b.b], ribW, ribW,
                        boneColor(w, b.a, false), boneColor(w, b.b, false));
            }
        }
    }

    /** i9.v / i9.y with the independent airborne channel; 1.8.9 has no elytra glide pose. */
    private void renderDragonPair(V3 entityPos, float bodyYawDeg, WingDamper dmp, int entityId,
                                  float userSize, int tintArgb, V3 camPos) {
        float w = dmp.walk;
        float s = dmp.sneak;
        float a = dmp.airborne;
        float omega = 0.12566371f * (1.0f + 0.45f * w + 1.1f * a) * (1.0f - 0.25f * s);
        dmp.stepDragonPhase(omega);

        double gold = ((double) entityId * 0.6180339887498949) % 1.0;
        if (gold < 0.0) gold += 1.0;
        float phase = dmp.dragonPhase + (float) (gold * Math.PI * 2.0);
        float f10 = -85.0f + 7.0f * w;
        float f11 = -12.0f - 6.0f * w - 10.0f * s - 4.0f * a * (1.0f - w);
        float f12 = -28.0f + 16.0f * s;
        float f13 = -6.0f + 6.0f * w + 2.0f * s;
        float f14 = (0.16f + 0.06f * w + 0.3f * a * (1.0f - 0.35f * w)) * (1.0f - 0.6f * s);
        float wingX = (float) Math.toRadians(f10) - (float) Math.cos(phase) * 0.2f * f14;
        float wingY = (float) Math.toRadians(f11) + (float) Math.sin(phase - 0.6f) * 0.24f * f14;
        float wingZ = (float) Math.toRadians(f12) - (float) (Math.sin(phase) + 0.125) * 0.8f * f14;
        float tipZ = (float) Math.toRadians(f13) - (float) (Math.sin(phase + 2.0f) + 0.5) * 0.75f * 0.6f * f14;
        if (this.dragonModelFailed) return;

        GL11.glPushMatrix();
        try {
            if (this.dragonModel == null) this.dragonModel = WingsDragonModel.create();
            GL11.glTranslated(entityPos.x - camPos.x, entityPos.y - camPos.y, entityPos.z - camPos.z);
            GL11.glRotatef(180.0f - bodyYawDeg, 0.0f, 1.0f, 0.0f);
            // Upright torso fallback, converted to vanilla model coordinates (positive Y points down).
            GL11.glRotatef(18.0f * s, 1.0f, 0.0f, 0.0f);
            GL11.glTranslatef(0.0f, 1.501f - 0.42f * s, 0.0f);
            GL11.glScalef(-1.0f, -1.0f, 1.0f);
            this.dragonModel.draw(userSize, tintArgb, wingX, wingY, wingZ, tipZ);
        } catch (ReflectiveOperationException exception) {
            this.dragonModelFailed = true;
            Vape.logThrowable(exception);
        } catch (RuntimeException exception) {
            this.dragonModelFailed = true;
            Vape.logThrowable(exception);
        } finally {
            GL11.glPopMatrix();
        }
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        EntityPlayerSP localPlayer = Minecraft.thePlayer();
        WorldClient world = Minecraft.theWorld();
        if (localPlayer.isNull() || world.isNull()) {
            this.dampers.clear();
            this.animationWorld = null;
            this.dragonModelFailed = false;
            return;
        }
        if (this.animationWorld != world.getObject()) {
            this.dampers.clear();
            this.animationWorld = world.getObject();
            this.dragonModelFailed = false;
        }
        Set<Object> visible = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        int matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        event.getEntityRenderer().B(0.0);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            float partialTicks = (float) LarpGfx.clamp(event.getTicks(), 0.0, 1.0);
            // A game-tick clock pauses with the world and never casts an uptime-sized value to float.
            double renderTime = ((double) localPlayer.l() + partialTicks) * 0.05;
            Cam cam = LarpGfx.camera();
            LarpGfx.beginWorld();
            try {
                if (this.self.getValue() && Minecraft.gameSettings().x() != 0 && canWear(localPlayer)) {
                    visible.add(localPlayer.getObject());
                    this.renderWingsForEntity(localPlayer, partialTicks, renderTime, cam);
                }
                boolean showFriends = this.friends.getValue();
                boolean showOthers = this.others.getValue();
                if (showFriends || showOthers) {
                    int count = 0;
                    Collection<?> loaded = world.z();
                    for (Object obj : loaded) {
                        if (obj == null) continue;
                        if (count >= 32) break;
                        Entity entity = new Entity(obj);
                        if (!entity.isPlayer() || entity.equals(localPlayer) || !canWear(entity)
                                || entity.getDistanceToEntity(localPlayer) > 96.0f) continue;
                        boolean isFriend = Vape.INSTANCE.getFriendManager().isFriend(new EntityLivingBase(obj));
                        if (isFriend ? showFriends : showOthers) {
                            visible.add(obj);
                            this.renderWingsForEntity(entity, partialTicks, renderTime, cam);
                            count++;
                        }
                    }
                }
            } finally {
                LarpGfx.endWorld();
            }
        } finally {
            this.dampers.keySet().retainAll(visible);
            GL11.glPopAttrib();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            try {
                event.getEntityRenderer().O(0.0);
            } finally {
                GL11.glMatrixMode(matrixMode);
            }
        }
    }

    private static boolean canWear(Entity entity) {
        return !entity.isDead() && !entity.isInvisible()
                && !entity.h$src$Z$ftwoya() && !entity.Q$src$Z$fh9faz();
    }

    private void renderWingsForEntity(Entity entity, float partialTicks, double time, Cam cam) {
        double ix = entity.getPrevPosX() + (entity.getPosX() - entity.getPrevPosX()) * (double) partialTicks;
        double iy = entity.getPrevPosY() + (entity.getPosY() - entity.getPrevPosY()) * (double) partialTicks;
        double iz = entity.getPrevPosZ() + (entity.getPosZ() - entity.getPrevPosZ()) * (double) partialTicks;
        V3 entityPos = new V3(ix, iy, iz);

        float prevBodyYaw = entity.getPrevRenderYawOffset();
        float curBodyYaw = entity.getRenderYawOffset();
        float yawDelta = (curBodyYaw - prevBodyYaw) % 360.0f;
        if (yawDelta >= 180.0f) yawDelta -= 360.0f;
        if (yawDelta < -180.0f) yawDelta += 360.0f;
        float bodyYaw = prevBodyYaw + yawDelta * partialTicks;

        EntityLivingBase living = new EntityLivingBase(entity.getObject());
        float previousWalk = living.B$src$F$14s4b96();
        float walkSpeed = previousWalk + (living.H$src$F$14vf2tc() - previousWalk) * partialTicks;
        boolean sneaking = entity.isSneaking();
        boolean airborne = !entity.onGround() && !entity.h$src$Z$ftwoya() && !entity.Q$src$Z$fh9faz();
        float animTick = (float) entity.l() + partialTicks;

        int id = entity.getEntityId();
        Object wearer = entity.getObject();
        WingDamper dmp = this.dampers.get(wearer);
        if (dmp == null) {
            dmp = new WingDamper();
            this.dampers.put(wearer, dmp);
        }
        dmp.update(animTick, sneaking, walkSpeed, airborne, entityPos);

        float scaleVal = this.size.getValue().floatValue();
        boolean isDragon = this.style.getValue().equals(this.enderDragonOpt);
        if (isDragon) {
            int dragArgb = LarpGfx.argb(this.dragonColor.getDisplayColor());
            if ((dragArgb >>> 24) == 0) return;
            renderDragonPair(entityPos, bodyYaw, dmp, id, scaleVal, dragArgb, cam.pos);
            return;
        }

        int c1 = this.customColors.getValue() ? (LarpGfx.argb(this.color1.getDisplayColor())) : LarpGfx.THEME_A;
        int c2 = this.customColors.getValue() ? (LarpGfx.argb(this.color2.getDisplayColor())) : LarpGfx.THEME_F;
        // WingsModule.D and WingsModule.Z sinusoidal color cycle
        int primaryCol = LarpGfx.mix(c1, c2, (Math.sin(time * 2.0) + 1.0) * 0.5);
        int secondaryCol = LarpGfx.mix(c1, c2, (Math.sin(time * 2.0 + 2.1) + 1.0) * 0.5);

        WingWorld left = buildWingWorld(entityPos, bodyYaw, animTick, dmp, scaleVal, -1, primaryCol, secondaryCol);
        WingWorld right = buildWingWorld(entityPos, bodyYaw, animTick, dmp, scaleVal, 1, primaryCol, secondaryCol);
        renderLuminousPair(cam, left, right);
    }
}
