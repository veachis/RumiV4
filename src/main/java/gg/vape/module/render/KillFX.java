package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPostAttack;
import gg.vape.event.impl.EventPostTick;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.lwjgl.opengl.GL11;

/**
 * Ported 1:1 from LarpClient KillFXModule + c.java + u8.java + yt.java:
 * Plays cinematic 3D finishers when a target you damaged dies.
 */
public class KillFX extends Mod {
    private static final String[] STYLES = {
            "Execution", "Singularity", "Soul Pyre", "Star of David",
            "Tung Tung", "Tung Tung Floss", "Sakura", "Shatter", "Rug Pull"
    };

    private static final double[][] PART_OFFSETS = {
            {0.0, -4.0, 0.0}, {0.0, 6.0, 0.0}, {-6.0, 6.0, 0.0},
            {6.0, 6.0, 0.0}, {-1.9, 18.0, 0.0}, {1.9, 18.0, 0.0}
    };
    private static final double[][] PART_DIMS = {
            {0.5, 0.5, 0.5}, {0.5, 0.75, 0.25}, {0.25, 0.75, 0.25},
            {0.25, 0.75, 0.25}, {0.25, 0.75, 0.25}, {0.25, 0.75, 0.25}
    };

    // yy.W Star of David 6 edges on unit circle
    private static final V3[][] STAR_EDGES = initStarEdges();

    private static V3[][] initStarEdges() {
        V3[] v = new V3[6];
        for (int i = 0; i < 6; i++) {
            double a = (double) i * Math.PI / 3.0 - 1.5707963267948966;
            v[i] = new V3(Math.cos(a), 0.0, Math.sin(a));
        }
        V3[][] edges = new V3[6][2];
        int k = 0;
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 3; j++) {
                edges[k][0] = v[i + j * 2];
                edges[k][1] = v[i + (j * 2 + 2) % 6];
                k++;
            }
        }
        return edges;
    }

    private final ModeSelection randomOpt = new ModeSelection("Random");
    private final ModeSelection[] styleOpts = new ModeSelection[STYLES.length];
    private final ModeSelection styleColOpt = new ModeSelection("Style");
    private final ModeSelection themeColOpt = new ModeSelection("Theme");
    private final ModeSelection customColOpt = new ModeSelection("Custom");

    private final ModeValue style;
    private final ModeValue colors;
    private final ColorValue primaryColor;
    private final ColorValue secondaryColor;
    private final BooleanValue bloom;
    private final BooleanValue sound;
    private final NumberValue volume;
    private final NumberValue renderDistance;

    // Damage tracking & active finishers
    private static final class DamagedEntry {
        V3 lastPos;
        float lastYaw;
        double hitTime;
        boolean wasAlive;
    }

    private static final class Finisher {
        final int styleIdx; // 0..8 matching STYLES
        final V3 origin;
        final double yawRad;
        final double startTime;
        final long seed;
        final int primary;
        final int secondary;
        final boolean bloom;
        final boolean sound;
        final double volume;
        double retireTime = Double.NaN;
        boolean midSoundPlayed;

        // u8 physics state for falling body parts
        final V3[] partPos = new V3[6];
        final V3[] partVel = new V3[6];
        final double[] partRot = new double[6];
        final boolean[] partLanded = new boolean[6];
        boolean partsInitialized;
        double lastStepTime;

        // Rug Pull chart curve
        final double[] chartX = new double[49];
        final double[] chartY = new double[49];

        Finisher(int styleIdx, V3 origin, double yawRad, double startTime, long seed,
                 int primary, int secondary, boolean bloom, boolean sound, double volume) {
            this.styleIdx = styleIdx;
            this.origin = origin;
            this.yawRad = yawRad;
            this.startTime = startTime;
            this.seed = seed;
            this.primary = primary;
            this.secondary = secondary;
            this.bloom = bloom;
            this.sound = sound;
            this.volume = volume;
            this.lastStepTime = startTime;

            double denom = Math.exp(2.4) - 1.0;
            double p0 = hash(15000) * Math.PI * 2.0;
            double p1 = hash(15001) * Math.PI * 2.0;
            double p2 = hash(15002) * Math.PI * 2.0;
            for (int n = 0; n <= 48; n++) {
                double d3 = (double) n / 48.0;
                double d4 = (Math.exp(2.4 * d3) - 1.0) / denom;
                double d5 = Math.sin(d3 * Math.PI * 5.0 + p0) * 0.5
                        + Math.sin(d3 * Math.PI * 9.0 + p1) * 0.25
                        + Math.sin(d3 * Math.PI * 15.0 + p2) * 0.17;
                this.chartX[n] = -2.35 + 2.03 * d3;
                this.chartY[n] = 0.6 + 2.7 * d4 + d5 * 0.16 * Math.sin(Math.PI * d3);
            }
        }

        /** u8.P deterministic hash in [0, 1). */
        double hash(int n) {
            long l2 = this.seed + (long) n * -7046029254386353131L;
            l2 = (l2 ^ l2 >>> 30) * -4658895280553007687L;
            l2 = (l2 ^ l2 >>> 27) * -7723592293110705685L;
            return (double) ((l2 ^ l2 >>> 31) >>> 11) * (double) 1.110223E-16f;
        }

        double duration() {
            if (this.styleIdx == 5) return 7.5; // Tung Tung Floss
            if (this.styleIdx == 6) return 8.0; // Sakura
            if (this.styleIdx == 8) return 6.4; // Rug Pull
            return 4.6;
        }

        boolean isRetiring() {
            return !Double.isNaN(this.retireTime);
        }

        void retire(double now) {
            if (!isRetiring()) this.retireTime = now;
        }

        double fade(double now) {
            return isRetiring() ? 1.0 - LarpGfx.smooth((now - this.retireTime) / 0.45) : 1.0;
        }

        boolean expired(double now) {
            return (now - this.startTime >= duration()) || (isRetiring() && now - this.retireTime >= 0.45);
        }

        V3 partOffset(int n) {
            double d2 = PART_OFFSETS[n][0] / 16.0 * 0.9375;
            return new V3(d2 * Math.cos(this.yawRad), (24.0 - PART_OFFSETS[n][1]) / 16.0 * 0.9375, d2 * Math.sin(this.yawRad));
        }

        void stepPhysics(double now) {
            double releaseAge = this.styleIdx == 0 ? 1.25 : (this.styleIdx == 7 ? 1.32 : Double.POSITIVE_INFINITY);
            double age = now - this.startTime;
            double dt = LarpGfx.clamp(now - this.lastStepTime, 0.0, 0.05);
            this.lastStepTime = now;
            if (!Double.isFinite(releaseAge) || age < releaseAge) return;

            if (!this.partsInitialized) {
                this.partsInitialized = true;
                for (int i = 0; i < 6; i++) {
                    this.partPos[i] = this.origin.add(partOffset(i)).add(0.0, this.styleIdx == 0 ? 1.7 : 0.35, 0.0);
                    double ang = (double) i * Math.PI * 2.0 / 6.0 + hash(i) * 0.6;
                    double spd = 1.1 + hash(i + 8);
                    this.partVel[i] = new V3(Math.cos(ang) * spd, 0.65 + hash(i + 15), Math.sin(ang) * spd);
                }
            }
            for (int i = 0; i < 6; i++) {
                if (this.partLanded[i] || dt <= 0.0) continue;
                this.partVel[i] = this.partVel[i].add(0.0, -8.8 * dt, 0.0);
                V3 next = this.partPos[i].add(this.partVel[i].mul(dt));
                double groundY = this.origin.y + (i == 0 ? 0.27 : 0.15);
                if (next.y <= groundY) {
                    this.partPos[i] = new V3(next.x, groundY, next.z);
                    this.partVel[i] = new V3(0.0, 0.0, 0.0);
                    this.partLanded[i] = true;
                } else {
                    this.partPos[i] = next;
                    this.partRot[i] += dt * (2.8 + hash(i + 22) * 2.0);
                }
            }
        }
    }

    private final Map<Integer, DamagedEntry> damaged = new HashMap<Integer, DamagedEntry>();
    private final HashSet<Integer> triggeredDeaths = new HashSet<Integer>();
    private final List<Finisher> finishers = new ArrayList<Finisher>();
    private int lastRandomIdx = -1;
    private long serialSeed = 1L;

    public KillFX() {
        super("KillFX", -16711936, Category.RENDER, "Play cinematic finishers when a player you damaged dies");
        ModeSelection[] allStyles = new ModeSelection[1 + STYLES.length];
        allStyles[0] = this.randomOpt;
        for (int i = 0; i < STYLES.length; i++) {
            this.styleOpts[i] = new ModeSelection(STYLES[i]);
            allStyles[1 + i] = this.styleOpts[i];
        }
        this.style = ModeValue.create((Object) this, "Style", this.randomOpt, allStyles);
        this.colors = ModeValue.create((Object) this, "Colors", this.styleColOpt, this.styleColOpt, this.themeColOpt, this.customColOpt);
        // -10101505 = 0xFF65DFDF, -32547 = 0xFFFF80DD
        this.primaryColor = ColorValue.create(this, "Primary Color", new Color(0x65, 0xDF, 0xDF));
        this.secondaryColor = ColorValue.create(this, "Secondary Color", new Color(0xFF, 0x80, 0xDD));
        this.bloom = BooleanValue.create(this, "Bloom", true, "Use the shared world bloom pass");
        this.sound = BooleanValue.create(this, "Sound", true, "Local windup and finishing cues");
        this.volume = NumberValue.create(this, "Volume", "#.##", "", 0.0, 0.55, 1.0, 0.05, "Local sound volume");
        this.renderDistance = NumberValue.create(this, "Render Distance", "#", "m", 8.0, 48.0, 64.0, 4.0, "Maximum distance in blocks");

        this.addValue(this.style, this.colors, this.primaryColor, this.secondaryColor,
                this.bloom, this.sound, this.volume, this.renderDistance);
    }

    @Override
    public void onEnable() { this.reset(); }

    @Override
    public void onDisable() { this.reset(); }

    private void reset() {
        this.damaged.clear();
        this.triggeredDeaths.clear();
        this.finishers.clear();
    }

    private static double now() { return System.nanoTime() / 1.0E9; }

    /** u8.o window envelope. */
    private static double win(double t, double a, double b) {
        return (t < a || t >= b) ? 0.0 : LarpGfx.smooth((t - a) / 0.09) * LarpGfx.smooth((b - t) / 0.22);
    }

    private int pickStyleIndex() {
        String s = this.style.getValue().getName();
        if (!s.equals("Random")) {
            for (int i = 0; i < STYLES.length; i++) {
                if (STYLES[i].equals(s)) return i;
            }
        }
        int n = STYLES.length;
        int idx = (int) Math.abs((this.serialSeed * 31L + System.nanoTime()) % n);
        if (idx == this.lastRandomIdx) idx = (idx + 1) % n;
        this.lastRandomIdx = idx;
        return idx;
    }

    /** KillFXModule.t palette table. */
    private int[] resolvePalette(int styleIdx) {
        String cm = this.colors.getValue().getName();
        if (cm.equals("Custom")) {
            return new int[]{
                    LarpGfx.argb(this.primaryColor.getDisplayColor()) | 0xFF000000,
                    LarpGfx.argb(this.secondaryColor.getDisplayColor()) | 0xFF000000
            };
        }
        if (cm.equals("Theme")) {
            return new int[]{LarpGfx.THEME_A, LarpGfx.THEME_F};
        }
        switch (styleIdx) {
            case 1: return new int[]{-5144321, -8328705};   // Singularity
            case 2: return new int[]{-19633, -8915729};     // Soul Pyre
            case 3: return new int[]{-8474625, -1444097};   // Star of David
            case 4:
            case 5: return new int[]{-18594, -5188};        // Tung Tung / Floss
            case 6: return new int[]{-22842, -3337};        // Sakura
            case 7: return new int[]{-7938817, -1114881};   // Shatter
            case 8: return new int[]{-13242230, -50360};    // Rug Pull
            default: return new int[]{-10101505, -32547};   // Execution
        }
    }

    private void playCue(String soundName, float vol, float pitch) {
        EntityPlayerSP me = Minecraft.thePlayer();
        if (me.isNull() || vol <= 0.0f) return;
        try {
            EntityPlayerSP.vapeInstance.getMappings().CC.X.invokeVoid(me.getObject(), soundName, vol, pitch);
        } catch (Throwable ignored) {}
    }

    private void spawnFinisher(V3 pos, float yawDeg, double t) {
        int st = this.pickStyleIndex();
        int[] pal = this.resolvePalette(st);
        long seed = Double.doubleToLongBits(pos.x) ^ Double.doubleToLongBits(pos.z) ^ (++this.serialSeed * 0x9E3779B97F4A7C15L);

        int activeCount = 0;
        Finisher oldest = null;
        for (Finisher f : this.finishers) {
            if (!f.isRetiring()) {
                activeCount++;
                if (oldest == null) oldest = f;
            }
        }
        if (activeCount >= 4 && oldest != null) {
            oldest.retire(t);
        }
        while (this.finishers.size() >= 8) {
            this.finishers.remove(0);
        }

        Finisher fin = new Finisher(st, pos, Math.toRadians(yawDeg), t, seed, pal[0], pal[1],
                this.bloom.getValue(), this.sound.getValue(), this.volume.getValue());
        this.finishers.add(fin);

        if (fin.sound && fin.volume > 0.0) {
            String cue = st == 2 ? "mob.ghast.fireball" : (st == 7 ? "random.glass" : (st == 8 ? "random.orb" : "mob.wither.spawn"));
            this.playCue(cue, (float) fin.volume * 0.75f, 0.85f);
        }
    }

    @EventHandler
    public void onPostAttack(EventPostAttack event) {
        Entity target = event.getTarget();
        EntityPlayerSP me = Minecraft.thePlayer();
        if (target == null || target.isNull() || me.isNull() || target.equals(me)) return;
        if (!target.isEntityLivingBase()) return;

        int id = target.getEntityId();
        DamagedEntry de = this.damaged.get(id);
        if (de == null) {
            de = new DamagedEntry();
            this.damaged.put(id, de);
        }
        de.lastPos = new V3(target.getPosX(), target.getPosY(), target.getPosZ());
        de.lastYaw = target.getRotationYaw();
        de.hitTime = now();
        de.wasAlive = true;
        this.triggeredDeaths.remove(id);
    }

    @EventHandler
    public void onTick(EventPostTick event) {
        EntityPlayerSP me = Minecraft.thePlayer();
        WorldClient world = Minecraft.theWorld();
        if (me.isNull() || world.isNull()) {
            this.reset();
            return;
        }

        double t = now();
        double maxDistSq = this.renderDistance.getValue() * this.renderDistance.getValue();
        V3 mePos = new V3(me.getPosX(), me.getPosY(), me.getPosZ());

        Collection<?> loaded = world.z();
        HashSet<Integer> presentIds = new HashSet<Integer>();
        for (Object obj : loaded) {
            if (obj == null) continue;
            Entity e = new Entity(obj);
            int id = e.getEntityId();
            presentIds.add(id);
            DamagedEntry de = this.damaged.get(id);
            if (de == null) continue;
            if (t - de.hitTime > 8.0) continue;

            de.lastPos = new V3(e.getPosX(), e.getPosY(), e.getPosZ());
            de.lastYaw = e.getRotationYaw();

            EntityLivingBase liv = new EntityLivingBase(obj);
            boolean dead = e.isDead() || liv.getHealth() <= 0.0f;
            if (dead && de.wasAlive && !this.triggeredDeaths.contains(id)) {
                de.wasAlive = false;
                this.triggeredDeaths.add(id);
                if (de.lastPos.distSq(mePos) <= maxDistSq) {
                    this.spawnFinisher(de.lastPos, de.lastYaw, t);
                }
            }
        }

        // Also trigger if an entity we damaged very recently (< 1.5s) was despawned on death by the server
        Iterator<Map.Entry<Integer, DamagedEntry>> dit = this.damaged.entrySet().iterator();
        while (dit.hasNext()) {
            Map.Entry<Integer, DamagedEntry> en = dit.next();
            int id = en.getKey();
            DamagedEntry de = en.getValue();
            if (t - de.hitTime > 8.0) {
                dit.remove();
                this.triggeredDeaths.remove(id);
                continue;
            }
            if (!presentIds.contains(id) && de.wasAlive && (t - de.hitTime) <= 1.25 && !this.triggeredDeaths.contains(id)) {
                de.wasAlive = false;
                this.triggeredDeaths.add(id);
                if (de.lastPos.distSq(mePos) <= maxDistSq) {
                    this.spawnFinisher(de.lastPos, de.lastYaw, t);
                }
            }
        }

        Iterator<Finisher> fit = this.finishers.iterator();
        while (fit.hasNext()) {
            Finisher f = fit.next();
            if (f.expired(t)) {
                fit.remove();
                continue;
            }
            f.stepPhysics(t);
            double age = t - f.startTime;
            if (!f.midSoundPlayed && f.sound && f.volume > 0.0 && age >= 1.25) {
                f.midSoundPlayed = true;
                String impactCue = f.styleIdx == 7 ? "random.anvil_land" : (f.styleIdx == 8 ? "random.Break" : "random.explode");
                this.playCue(impactCue, (float) f.volume * 0.85f, 1.15f);
            }
        }
    }

    // ================================================================= c.java & f1.java primitives

    /** f1.E: 64-segment 3D ring oriented along normal (nx, ny, nz). */
    private static void ringOriented(V3 center, double radius, double thickness, int col, double nx, double ny, double nz, V3 camPos) {
        if ((col >>> 24) == 0 || radius <= 0.001) return;
        V3 n = new V3(nx, ny, nz).norm();
        V3 ref = Math.abs(n.y) < 0.9 ? new V3(0.0, 1.0, 0.0) : new V3(1.0, 0.0, 0.0);
        V3 u = n.cross(ref).norm();
        V3 v = n.cross(u).norm();
        int outerCol = LarpGfx.mulAlpha(col, 0.12);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        int segs = 48;
        for (int i = 0; i <= segs; i++) {
            double a = (i % segs) * (Math.PI * 2.0 / segs);
            double cs = Math.cos(a), sn = Math.sin(a);
            V3 dir = u.mul(cs).add(v.mul(sn));
            V3 pIn = center.add(dir.mul(radius)).sub(camPos);
            V3 pOut = center.add(dir.mul(radius + thickness)).sub(camPos);
            LarpGfx.color(col);
            GL11.glVertex3d(pIn.x, pIn.y, pIn.z);
            LarpGfx.color(outerCol);
            GL11.glVertex3d(pOut.x, pOut.y, pOut.z);
        }
        GL11.glEnd();
    }

    /** c.u: horizontal ground/air ring. */
    private static void ringFlat(V3 center, double radius, double thickness, int color, double alpha, V3 camPos) {
        if (alpha <= 0.001 || radius <= 0.001) return;
        ringOriented(center, radius, thickness, LarpGfx.mulAlpha(color, alpha), 0.0, 1.0, 0.0, camPos);
    }

    /** c.E: outer gradient ribbon + bright white-tinted inner core. */
    private static void beam(Cam cam, V3 a, V3 b, double width, int c1, int c2, double alpha) {
        if (alpha <= 0.001 || width <= 0.001) return;
        LarpGfx.segment(cam, a, b, width, width, LarpGfx.mulAlpha(c1, alpha * 0.5), LarpGfx.mulAlpha(c2, alpha * 0.5));
        LarpGfx.segment(cam, a, b, width * 0.3, width * 0.3,
                LarpGfx.mulAlpha(LarpGfx.mix(c1, -1, 0.75), alpha), LarpGfx.mulAlpha(-1, alpha));
    }

    private static void starSprite(Cam cam, double x, double y, double z, double size, double rot, int col) {
        if ((col >>> 24) == 0 || size <= 0.0005) return;
        LarpGfx.spriteBegin(0, true);
        LarpGfx.sprite(cam, x, y, z, size, rot, col, LarpGfx.SH_L, 0, 0, 0);
        LarpGfx.spriteEnd();
    }

    /** c.k: radial parabolic burst of streaks + star tips. */
    private static void burst(Cam cam, Finisher f, double age, V3 origin, int c1, int c2, int count, double speed, double alphaMul) {
        if (age < 0.0 || age > 1.2) return;
        double env = win(age, 0.0, 1.2) * alphaMul;
        if (env <= 0.001) return;
        for (int i = 0; i < count; i++) {
            double ang = f.hash(i + 400) * Math.PI * 2.0;
            V3 vel = new V3(Math.cos(ang) * speed, (f.hash(i + 500) - 0.3) * speed, Math.sin(ang) * speed);
            V3 head = origin.add(vel.mul(age)).add(0.0, -age * age * 0.9, 0.0);
            V3 tail = head.sub(vel.mul(0.06));
            beam(cam, tail, head, 0.022, c1, c2, env);
            starSprite(cam, head.x, head.y, head.z, 0.027, ang, LarpGfx.mulAlpha(c2, env));
        }
    }

    /** Render the 6 articulated victim body parts (head, torso, arms, legs) with emissive wireframe + shaded fill. */
    private static void drawBodyPart(V3 pos, double rx, double ry, double rz, double scale, int c1, int c2, double alpha, int partIdx, V3 camPos) {
        if (alpha <= 0.001 || scale <= 0.001) return;
        double hx = PART_DIMS[partIdx][0] * 0.5 * scale;
        double hy = PART_DIMS[partIdx][1] * 0.5 * scale;
        double hz = PART_DIMS[partIdx][2] * 0.5 * scale;

        GL11.glPushMatrix();
        GL11.glTranslated(pos.x - camPos.x, pos.y - camPos.y, pos.z - camPos.z);
        GL11.glRotated(Math.toDegrees(ry), 0.0, 1.0, 0.0);
        GL11.glRotated(Math.toDegrees(rx), 1.0, 0.0, 0.0);
        GL11.glRotated(Math.toDegrees(rz), 0.0, 0.0, 1.0);

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        int fillTop = LarpGfx.mulAlpha(c1, alpha * 0.38);
        int fillBot = LarpGfx.mulAlpha(c2, alpha * 0.24);
        GL11.glBegin(GL11.GL_QUADS);
        // Front & Back
        LarpGfx.color(fillTop);
        GL11.glVertex3d(-hx, hy, hz); GL11.glVertex3d(hx, hy, hz);
        LarpGfx.color(fillBot);
        GL11.glVertex3d(hx, -hy, hz); GL11.glVertex3d(-hx, -hy, hz);

        LarpGfx.color(fillTop);
        GL11.glVertex3d(hx, hy, -hz); GL11.glVertex3d(-hx, hy, -hz);
        LarpGfx.color(fillBot);
        GL11.glVertex3d(-hx, -hy, -hz); GL11.glVertex3d(hx, -hy, -hz);

        // Left & Right
        LarpGfx.color(fillTop);
        GL11.glVertex3d(-hx, hy, -hz); GL11.glVertex3d(-hx, hy, hz);
        LarpGfx.color(fillBot);
        GL11.glVertex3d(-hx, -hy, hz); GL11.glVertex3d(-hx, -hy, -hz);

        LarpGfx.color(fillTop);
        GL11.glVertex3d(hx, hy, hz); GL11.glVertex3d(hx, hy, -hz);
        LarpGfx.color(fillBot);
        GL11.glVertex3d(hx, -hy, -hz); GL11.glVertex3d(hx, -hy, hz);

        // Top & Bottom
        LarpGfx.color(fillTop);
        GL11.glVertex3d(-hx, hy, -hz); GL11.glVertex3d(hx, hy, -hz);
        GL11.glVertex3d(hx, hy, hz); GL11.glVertex3d(-hx, hy, hz);
        LarpGfx.color(fillBot);
        GL11.glVertex3d(-hx, -hy, hz); GL11.glVertex3d(hx, -hy, hz);
        GL11.glVertex3d(hx, -hy, -hz); GL11.glVertex3d(-hx, -hy, -hz);
        GL11.glEnd();

        GL11.glPopMatrix();
    }

    // ================================================================= 9 Finisher Renderers

    /** 0: Execution (c.N + u8.H) */
    private static void renderExecution(Cam cam, Finisher f, double d2, int n, int n2, double d3) {
        double d5 = 1.7 * LarpGfx.smooth(d2 / 0.85);
        double d6 = win(d2, 0.0, 1.4) * d3;
        ringFlat(f.origin.add(0.0, 0.035, 0.0), 0.65 + 0.35 * LarpGfx.smooth(d2 / 0.8), 0.035, n, d6, cam.pos);
        ringFlat(f.origin.add(0.0, 0.04, 0.0), 1.08, 0.012, n2, d6 * 0.6, cam.pos);

        // Double helix
        for (int h = 0; h < 2; h++) {
            V3 prev = null;
            for (int i = 0; i <= 40; i++) {
                double p = (double) i / 40.0;
                double ang = p * Math.PI * 3.0 + d2 * 4.0 + (double) h * Math.PI;
                V3 cur = f.origin.add(Math.cos(ang) * 0.64, d5 + p * 1.95, Math.sin(ang) * 0.64);
                if (prev != null) beam(cam, prev, cur, 0.022, n, n2, d6 * Math.sin(p * Math.PI));
                prev = cur;
            }
        }
        // Three katana slash arcs
        for (int s = 0; s < 3; s++) {
            double d8 = d2 - (0.82 + (double) s * 0.14);
            double d4 = win(d8, 0.0, 0.55) * d3;
            if (d4 <= 0.0) continue;
            V3 center = f.origin.add(0.0, 2.25 + (double) s * 0.55, 0.0);
            V3 prev = null;
            for (int i = 0; i <= 28; i++) {
                double d9 = (double) i / 28.0;
                double d10 = -2.7 + d9 * 4.6 + Math.min(d8 / 0.12, 1.0) * 0.5;
                V3 cur = center.add(Math.cos(d10) * 1.1, Math.sin(d10) * 0.3 * (s == 1 ? -1 : 1), Math.sin(d10) * 1.1);
                if (prev != null) beam(cam, prev, cur, 0.085 * Math.sin(d9 * Math.PI), n, n2, d4);
                prev = cur;
            }
            ringFlat(center, 0.45 + d8 * 2.0, 0.028, n2, d4 * 0.55, cam.pos);
        }
        burst(cam, f, d2 - 1.25, f.origin.add(0.0, 2.65, 0.0), n, n2, 48, 1.7, d3);
        double d11 = d2 - 1.25;
        ringFlat(f.origin.add(0.0, 0.035, 0.0), 0.2 + Math.max(0.0, d11) * 2.6, 0.07, n2, win(d11, 0.0, 0.75) * d3, cam.pos);

        // 6 body pieces (lifted then dropped onto terrain)
        double fadeOut = LarpGfx.smooth((4.6 - d2) / 0.75) * d3;
        for (int i = 0; i < 6; i++) {
            if (d2 < 1.25 || !f.partsInitialized) {
                double d8 = LarpGfx.smooth(d2 / 0.8);
                V3 p = f.origin.add(f.partOffset(i)).add(0.0, d5, 0.0);
                drawBodyPart(p, i < 2 ? -0.07 * d8 : 0.0, f.yawRad, i == 2 ? -0.32 * d8 : (i == 3 ? 0.32 * d8 : 0.0), 1.0, n, n2, fadeOut, i, cam.pos);
            } else {
                double r = f.partRot[i];
                boolean ld = f.partLanded[i];
                drawBodyPart(f.partPos[i], ld ? 1.5708 : r * 0.75, r * 0.45, r, 1.0, n, n2, fadeOut, i, cam.pos);
                if (ld) {
                    starSprite(cam, f.partPos[i].x, f.partPos[i].y + 0.01, f.partPos[i].z, 0.11, 0.0, LarpGfx.mulAlpha(n, fadeOut * 0.6));
                }
            }
        }
    }

    /** 1: Singularity (c.T + u8.R) */
    private static void renderSingularity(Cam cam, Finisher f, double d2, int n, int n2, double d3) {
        double d7 = win(d2, 0.0, 2.05) * d3;
        V3 core = f.origin.add(0.0, 1.15, 0.0);
        double d8 = LarpGfx.smooth((d2 - 1.45) / 0.45);
        for (int arm = 0; arm < 3; arm++) {
            V3 prev = null;
            for (int i = 0; i <= 56; i++) {
                double d6 = (double) i / 56.0;
                double d5 = d6 * Math.PI * 5.0 - d2 * 5.0 + (double) arm * Math.PI * 2.0 / 3.0;
                double d4 = (1.45 * (1.0 - d6) + 0.08) * (1.0 - d8);
                V3 cur = core.add(Math.cos(d5) * d4, (d6 - 0.5) * 1.4 * (1.0 - d8), Math.sin(d5) * d4);
                if (prev != null) beam(cam, prev, cur, 0.032, n, n2, d7 * Math.sin(d6 * Math.PI));
                prev = cur;
            }
        }
        ringFlat(f.origin.add(0.0, 0.04, 0.0), 1.3 * (1.0 - d8), 0.05, n, d7, cam.pos);
        double d9 = win(d2, 1.83, 2.3) * d3;
        starSprite(cam, core.x, core.y, core.z, 0.2 + d9 * 0.5, d2, LarpGfx.mulAlpha(n2, d9));
        ringFlat(core, Math.max(0.0, d2 - 1.85) * 4.0, 0.065, n2, d9, cam.pos);
        burst(cam, f, d2 - 1.9, core, n, n2, 56, 2.4, d3);

        for (int i = 0; i < 48; i++) {
            double d6 = (d2 * 0.75 + f.hash(i)) % 1.0;
            double d5 = f.hash(i + 70) * Math.PI * 2.0 + d2 * 3.0;
            double d4 = (1.0 - d6) * 2.2;
            V3 p = core.add(Math.cos(d5) * d4, (f.hash(i + 140) - 0.5) * d4, Math.sin(d5) * d4);
            starSprite(cam, p.x, p.y, p.z, 0.025 + 0.035 * d6, d5, LarpGfx.mulAlpha(LarpGfx.mix(n, n2, d6), d7 * Math.sin(d6 * Math.PI)));
        }

        // Collapsing body parts into singularity
        double d10 = LarpGfx.smooth((d2 - 0.45) / 1.45);
        if (d10 < 1.0) {
            double d11 = d10 * 8.5;
            double cs = Math.cos(d11), sn = Math.sin(d11);
            for (int i = 0; i < 6; i++) {
                V3 rel = f.partOffset(i).add(0.0, -1.05, 0.0).mul(1.0 - d10);
                V3 rot = new V3(rel.x * cs - rel.z * sn, rel.y, rel.x * sn + rel.z * cs);
                V3 pos = f.origin.add(0.0, 1.05 + 0.35 * Math.sin(d10 * Math.PI), 0.0).add(rot);
                drawBodyPart(pos, d10 * 2.0, d11, d10 * 1.2, Math.max(0.0, 1.0 - d10), n, n2, (1.0 - d10) * d3, i, cam.pos);
            }
        }
    }

    /** 2: Soul Pyre (c.e + u8.I) */
    private static void renderSoulPyre(Cam cam, Finisher f, double d2, int n, int n2, double d3) {
        double d7 = win(d2, 0.0, 2.9) * d3;
        ringFlat(f.origin.add(0.0, 0.04, 0.0), 0.65 + Math.sin(d2 * 3.0) * 0.06, 0.045, n, d7, cam.pos);
        for (int arm = 0; arm < 3; arm++) {
            V3 prev = null;
            for (int i = 0; i <= 36; i++) {
                double d6 = (double) i / 36.0;
                double d5 = d6 * 5.0 + d2 * 2.0 + (double) arm * Math.PI * 2.0 / 3.0;
                double d4 = 0.45 * (1.0 - d6) + 0.05;
                V3 cur = f.origin.add(Math.cos(d5) * d4, 0.2 + d6 * 3.4, Math.sin(d5) * d4);
                if (prev != null) beam(cam, prev, cur, 0.04 * (1.0 - d6), n, n2, d7 * Math.sin(d6 * Math.PI));
                prev = cur;
            }
        }
        for (int i = 0; i < 88; i++) {
            double d8 = f.hash(i) * 1.5 + 0.3;
            double d6 = d2 - d8;
            if (d6 < 0.0 || d6 > 2.0) continue;
            double d5 = f.hash(i + 100) * Math.PI * 2.0 + d6 * 1.4;
            double d4 = (0.12 + f.hash(i + 200) * 0.5) * (1.0 - d6 / 2.0);
            V3 head = f.origin.add(Math.cos(d5) * d4, f.hash(i + 300) * 1.8 + d6 * 1.65, Math.sin(d5) * d4);
            V3 tail = head.add(-Math.cos(d5) * 0.02, -0.1 - d6 * 0.03, -Math.sin(d5) * 0.02);
            double d9 = win(d6, 0.0, 2.0) * d3;
            beam(cam, tail, head, 0.025, n, n2, d9);
            starSprite(cam, head.x, head.y, head.z, 0.035, d5, LarpGfx.mulAlpha(LarpGfx.mix(n, n2, d6 / 2.0), d9));
        }
        ringFlat(f.origin.add(0.0, 0.05, 0.0), Math.max(0.0, d2 - 1.55) * 1.9, 0.045, n2, win(d2, 1.55, 2.5) * d3, cam.pos);

        // Dissolving body parts
        for (int i = 0; i < 6; i++) {
            V3 off = f.partOffset(i);
            double d14 = LarpGfx.smooth((d2 - 0.35 - (1.8 - off.y) * 0.3) / 1.2);
            if (d14 < 1.0) {
                V3 pos = f.origin.add(off).add(Math.sin(d2 * 2.0 + (double) i) * d14 * 0.04, d14 * 0.38, 0.0);
                drawBodyPart(pos, d14 * 0.1, f.yawRad, 0.0, 1.0, n, n2, (1.0 - d14) * d3, i, cam.pos);
            }
        }
    }

    /** 3: Star of David (c.J + yt) */
    private static void renderStarOfDavid(Cam cam, Finisher f, double d2, int n, int n2, double d3) {
        double d6 = LarpGfx.smooth((d2 - 0.85) / 1.0);
        double d7 = LarpGfx.smooth((4.6 - d2) / 0.75);
        double d8 = win(d2, 0.0, 1.55) * d3;
        double d9 = 1.7 * LarpGfx.smooth(d2 / 0.85);
        ringFlat(f.origin.add(0.0, 0.04, 0.0), 0.65 + 0.2 * Math.sin(d2 * 3.0), 0.025, n, d8, cam.pos);

        for (int h = 0; h < 2; h++) {
            V3 prev = null;
            for (int i = 0; i <= 30; i++) {
                double p = (double) i / 30.0;
                double ang = p * Math.PI * 3.0 + d2 * 4.0 + (double) h * Math.PI;
                V3 cur = f.origin.add(Math.cos(ang) * 0.52, d9 + p * 1.8, Math.sin(ang) * 0.52);
                if (prev != null) beam(cam, prev, cur, 0.025, n, n2, d8 * Math.sin(p * Math.PI));
                prev = cur;
            }
        }

        double bob = Math.sin(Math.max(0.0, d2 - 1.85) * 2.4) * 0.045;
        V3 starCenter = f.origin.add(0.0, 2.75 + bob, 0.0);
        V3 normal = cam.pos.sub(starCenter).norm();
        V3 right = cam.right.sub(normal.mul(cam.right.dot(normal))).norm();
        V3 up = normal.cross(right).norm();

        double d11 = win(d2, 1.75, 2.5);
        double d5 = d6 * d7 * d3 * (0.6 + 0.12 * Math.sin(d2 * 4.0) + d11 * 0.35);
        for (int i = 0; i < 6; i++) {
            V3 planeC = starCenter.add(normal.mul(i < 3 ? 0.035 : -0.035));
            V3 from = planeC.add(right.mul(STAR_EDGES[i][0].x * 1.02)).add(up.mul(-STAR_EDGES[i][0].z * 1.02));
            V3 to = planeC.add(right.mul(STAR_EDGES[i][1].x * 1.02)).add(up.mul(-STAR_EDGES[i][1].z * 1.02));
            V3 mid = from.lerp(to, 0.5);
            V3 a = mid.lerp(from, d6);
            V3 b = mid.lerp(to, d6);
            beam(cam, a, b, 0.065, n, n2, d5);
            starSprite(cam, from.x, from.y, from.z, 0.07 + d11 * 0.055, d2 + i, LarpGfx.mulAlpha(n2, d5));
            for (int k = 0; k < 3; k++) {
                double t = (d2 * 0.45 + (double) i * 0.13 + (double) k / 3.0) % 1.0;
                V3 sp = a.lerp(b, t).add(normal.mul(0.13));
                starSprite(cam, sp.x, sp.y, sp.z, 0.025, 0.0, LarpGfx.mulAlpha(n2, d5 * 0.7));
            }
        }
        double d13 = (d6 * 0.6 + d11 * 0.4) * d7 * d3;
        if (d13 > 0.001) {
            ringOriented(starCenter, 1.173 + d11 * 0.18, 0.018, LarpGfx.mulAlpha(n, d13 * 0.55), normal.x, normal.y, normal.z, cam.pos);
        }
        double d4 = d2 - 3.8;
        if (d4 >= 0.0) {
            double d14 = win(d4, 0.0, 0.8) * d3;
            for (int i = 0; i < 24; i++) {
                double d15 = f.hash(i + 700) * Math.PI * 2.0;
                double d16 = 1.02 + d4 * (0.4 + f.hash(i + 730));
                V3 p = starCenter.add(right.mul(Math.cos(d15) * d16)).add(up.mul(Math.sin(d15) * d16));
                starSprite(cam, p.x, p.y, p.z, 0.025, d15, LarpGfx.mulAlpha(n2, d14));
            }
        }
    }

    /** 4 & 5: Tung Tung & Tung Tung Floss (c.i) */
    private static void renderTungTung(Cam cam, Finisher f, double d2, int n, int n2, double d3, boolean floss) {
        V3 feet = f.origin.add(-Math.sin(f.yawRad) * 1.15, 0.0, Math.cos(f.yawRad) * 1.15);
        double d5 = win(d2, 0.0, 1.8) * d3;
        ringFlat(feet.add(0.0, 0.035, 0.0), 0.72, 0.024, n, d5 * 0.65, cam.pos);
        ringFlat(feet.add(0.0, 0.04, 0.0), 0.92, 0.01, n2, d5 * 0.35, cam.pos);
        double d6 = win(d2, 0.0, 0.85) * d3;
        for (int i = 0; i < 24; i++) {
            double d7 = (double) i / 24.0;
            double d4 = d7 * Math.PI * 5.0 + d2 * 5.0;
            V3 p = feet.add(Math.cos(d4) * 0.52, d7 * 3.6, Math.sin(d4) * 0.52);
            starSprite(cam, p.x, p.y, p.z, 0.025, d4, LarpGfx.mulAlpha(n2, d6 * Math.sin(d7 * Math.PI)));
        }

        // Articulated Sahur figure + bat swing / floss dance
        double appear = LarpGfx.smooth(d2 / 0.55) * LarpGfx.smooth((f.duration() - d2) / 0.65) * d3;
        if (appear > 0.01) {
            V3 bodyBase = floss && d2 > 1.62 ? f.origin.add(0.0, 0.25, 0.0) : feet;
            double jumpY = floss && d2 < 1.62 ? Math.sin(LarpGfx.clamp(d2 / 1.62, 0.0, 1.0) * Math.PI) * 1.6 : 0.0;
            double sway = floss && d2 > 2.0 ? Math.sin((d2 - 2.0) * 8.5) * 0.35 : 0.0;
            V3 torso = bodyBase.add(sway * 0.2, 1.65 + jumpY, 0.0);
            V3 head = bodyBase.add(-sway * 0.15, 2.85 + jumpY, 0.0);
            drawBodyPart(torso, 0.0, f.yawRad, sway * 0.25, 1.85, n, n2, appear, 1, cam.pos);
            drawBodyPart(head, 0.0, f.yawRad, -sway * 0.15, 1.75, n, n2, appear, 0, cam.pos);

            // Bat swing arc on strike
            if (!floss) {
                double d8 = win(d2, 1.28, 1.86) * d3;
                if (d8 > 0.001) {
                    V3 prev = null;
                    for (int i = 0; i <= 16; i++) {
                        double t = (double) i / 16.0;
                        double ang = -1.2 + t * 2.6;
                        V3 tip = torso.add(Math.sin(f.yawRad) * Math.sin(ang) * 1.6, Math.cos(ang) * 1.6 + 0.5, -Math.cos(f.yawRad) * Math.sin(ang) * 1.6);
                        if (prev != null) beam(cam, prev, tip, 0.085 * t, n, n2, d8 * t);
                        prev = tip;
                    }
                }
            } else {
                // Floss swinging arms
                double d7 = win(d2, 2.16, 6.94) * d3;
                for (int side = -1; side <= 1; side += 2) {
                    V3 hand = torso.add(Math.cos(f.yawRad) * (side * 0.55 + sway), -0.35, Math.sin(f.yawRad) * (side * 0.55 + sway));
                    beam(cam, torso.add(0.0, 0.35, 0.0), hand, 0.055, n, n2, appear);
                    starSprite(cam, hand.x, hand.y, hand.z, 0.045, 0.0, LarpGfx.mulAlpha(n2, d7 * 0.75));
                }
            }
        }

        double strikeTime = floss ? 1.62 : 1.56;
        double d4 = d2 - strikeTime;
        double d9 = win(d4, 0.0, 0.65) * d3;
        V3 impact = f.origin.add(0.0, floss ? 0.42 : 1.65, 0.0);
        starSprite(cam, impact.x, impact.y, impact.z, 0.18 + d9 * 0.22, d2, LarpGfx.mulAlpha(n2, d9));
        ringFlat(f.origin.add(0.0, 0.04, 0.0), 0.15 + Math.max(0.0, d4) * 3.1, 0.06, n, d9, cam.pos);
        ringFlat(f.origin.add(0.0, 0.045, 0.0), 0.12 + Math.max(0.0, d4) * 2.35, 0.018, n2, d9 * 0.7, cam.pos);
        burst(cam, f, d4, impact, n, n2, 40, 1.7, d3);
    }

    /** 6: Sakura (g2.c) */
    private static void renderSakura(Cam cam, Finisher f, double d2, int n, int n2, double d3) {
        // Initial petal shockwave
        double shock = win(d2, 0.0, 1.45) * d3;
        ringFlat(f.origin.add(0.0, 0.04, 0.0), 0.25 + d2 * 2.4, 0.055, n, shock, cam.pos);
        ringFlat(f.origin.add(0.0, 0.05, 0.0), 0.15 + d2 * 1.7, 0.025, n2, shock * 0.75, cam.pos);

        // Swirling blossom sphere + pillar of light (1.0s .. 5.2s)
        double bloomEnv = win(d2, 0.8, 5.2) * d3;
        V3 sphereCenter = f.origin.add(0.0, 2.1, 0.0);
        if (bloomEnv > 0.001) {
            // Pillar of light
            beam(cam, f.origin, f.origin.add(0.0, 5.2, 0.0), 0.42 * bloomEnv, n, n2, bloomEnv * 0.65);
            for (int i = 0; i < 96; i++) {
                double u = f.hash(i + 2000);
                double theta = f.hash(i + 2200) * Math.PI * 2.0 + d2 * (2.2 + u * 1.6);
                double phi = Math.acos(2.0 * u - 1.0);
                double rad = 1.15 * LarpGfx.smooth(Math.min(1.0, (d2 - 0.8) / 0.9));
                if (d2 > 3.2) rad += (d2 - 3.2) * (1.4 + f.hash(i + 2400) * 1.8);
                V3 p = sphereCenter.add(
                        Math.sin(phi) * Math.cos(theta) * rad,
                        Math.cos(phi) * rad,
                        Math.sin(phi) * Math.sin(theta) * rad
                );
                int col = LarpGfx.mulAlpha(LarpGfx.mix(n, n2, f.hash(i + 2600)), bloomEnv);
                LarpGfx.spriteBegin(0, true);
                LarpGfx.sprite(cam, p.x, p.y, p.z, 0.045, theta, col, LarpGfx.SH_T, 0, 0, 0);
                LarpGfx.spriteEnd();
            }
        }

        // Burst at 3.2s
        burst(cam, f, d2 - 3.2, sphereCenter, n, n2, 56, 2.2, d3);

        // Glowing Yin-Yang ground seal (4.2s .. 8.0s)
        double sealEnv = win(d2, 3.8, 8.0) * d3;
        if (sealEnv > 0.001) {
            V3 ground = f.origin.add(0.0, 0.035, 0.0);
            double sealR = 1.45;
            double rot = d2 * 0.85;
            ringFlat(ground, sealR, 0.04, n, sealEnv * 0.85, cam.pos);
            ringFlat(ground, sealR * 0.94, 0.015, n2, sealEnv * 0.65, cam.pos);
            // S-curve divider + twin eyes
            V3 prev = null;
            for (int i = 0; i <= 40; i++) {
                double t = (double) i / 40.0 * 2.0 - 1.0;
                double localX = t * sealR;
                double localZ = Math.sin(t * Math.PI) * sealR * 0.48;
                double cs = Math.cos(rot), sn = Math.sin(rot);
                V3 cur = ground.add(localX * cs - localZ * sn, 0.01, localX * sn + localZ * cs);
                if (prev != null) beam(cam, prev, cur, 0.035, n, n2, sealEnv * 0.85);
                prev = cur;
            }
            for (int s = -1; s <= 1; s += 2) {
                double ex = s * sealR * 0.48 * Math.cos(rot);
                double ez = s * sealR * 0.48 * Math.sin(rot);
                ringFlat(ground.add(ex, 0.015, ez), 0.16, 0.03, s < 0 ? n : n2, sealEnv * 0.9, cam.pos);
            }
        }
    }

    /** 7: Shatter (g0.B) */
    private static void renderShatter(Cam cam, Finisher f, double d2, int n, int n2, double d3) {
        double freezeEnv = win(d2, 0.0, 1.35) * d3;
        if (freezeEnv > 0.001) {
            double climb = LarpGfx.smooth(d2 / 0.95);
            ringFlat(f.origin.add(0.0, 0.035, 0.0), 0.85 * climb, 0.04, n, freezeEnv, cam.pos);
            // Frozen body + spreading cracks of light
            for (int i = 0; i < 6; i++) {
                V3 p = f.origin.add(f.partOffset(i)).add(0.0, 0.2, 0.0);
                drawBodyPart(p, 0.0, f.yawRad, 0.0, 1.0, n, n2, freezeEnv, i, cam.pos);
            }
            for (int c = 0; c < 8; c++) {
                double a0 = f.hash(c + 11000) * Math.PI * 2.0;
                double a1 = a0 + (f.hash(c + 11100) - 0.5) * 1.4;
                V3 p0 = f.origin.add(Math.cos(a0) * 0.32, 0.3 + (c / 8.0) * 1.3 * climb, Math.sin(a0) * 0.32);
                V3 p1 = f.origin.add(Math.cos(a1) * 0.38, 0.5 + (c / 8.0) * 1.4 * climb, Math.sin(a1) * 0.38);
                beam(cam, p0, p1, 0.03, n2, -1, freezeEnv);
            }
        }

        // Shatter explosion at 1.32s
        double shAge = d2 - 1.32;
        if (shAge >= 0.0) {
            double shEnv = win(shAge, 0.0, 2.8) * d3;
            ringFlat(f.origin.add(0.0, 0.04, 0.0), 0.2 + shAge * 2.8, 0.06, n, win(shAge, 0.0, 0.7) * d3, cam.pos);
            burst(cam, f, shAge, f.origin.add(0.0, 1.1, 0.0), n, n2, 54, 2.3, d3);

            // Tumbling ice shards & body pieces
            double melt = LarpGfx.smooth((4.6 - d2) / 0.9) * d3;
            for (int i = 0; i < 6 && f.partsInitialized; i++) {
                double r = f.partRot[i];
                boolean ld = f.partLanded[i];
                drawBodyPart(f.partPos[i], ld ? 1.5708 : r * 0.75, r * 0.45, r, Math.max(0.2, melt), n, n2, melt, i, cam.pos);
            }
            for (int s = 0; s < 36; s++) {
                double ang = f.hash(s + 12000) * Math.PI * 2.0;
                double spd = 1.0 + f.hash(s + 12100) * 2.0;
                double vy0 = 0.8 + f.hash(s + 12200) * 1.6;
                double t = Math.min(shAge, 1.6);
                double x = f.origin.x + Math.cos(ang) * spd * t;
                double z = f.origin.z + Math.sin(ang) * spd * t;
                double y = Math.max(f.origin.y + 0.04, f.origin.y + 1.0 + vy0 * t - 4.9 * t * t);
                int col = LarpGfx.mulAlpha(LarpGfx.mix(n, n2, f.hash(s + 12300)), shEnv);
                LarpGfx.spriteBegin(0, true);
                LarpGfx.sprite(cam, x, y, z, 0.055 * melt, ang + shAge * 4.0, col, LarpGfx.SH_N, 0, 0, 0);
                LarpGfx.spriteEnd();
            }
        }
    }

    /** 8: Rug Pull (e8.b) */
    private static void renderRugPull(Cam cam, Finisher f, double d2, int n, int n2, double d3) {
        double env = win(d2, 0.0, 6.4) * d3;
        if (env <= 0.001) return;

        V3 normal = cam.pos.sub(f.origin.add(0.0, 1.8, 0.0)).norm();
        V3 right = cam.right.sub(normal.mul(cam.right.dot(normal))).norm();
        V3 up = new V3(0.0, 1.0, 0.0);

        // Glowing rug under the victim, yanked away at 2.6s
        double yank = d2 < 2.6 ? 0.0 : LarpGfx.smooth((d2 - 2.6) / 0.38) * 3.2;
        double rugAlpha = env * (1.0 - LarpGfx.smooth((d2 - 2.85) / 0.4));
        if (rugAlpha > 0.01) {
            V3 rugC = f.origin.add(right.mul(yank)).add(0.0, 0.03, 0.0);
            ringFlat(rugC, 0.95, 0.06, n, rugAlpha, cam.pos);
            ringFlat(rugC, 0.55, 0.03, n2, rugAlpha * 0.8, cam.pos);
        }

        // Victim body lifted during pump, then slammed through floor on crash (2.3s)
        double pumpH = d2 < 2.3 ? 1.25 * LarpGfx.smooth(d2 / 2.1) : Math.max(-0.6, 1.25 - (d2 - 2.3) * 6.5);
        double bodyAlpha = env * (1.0 - LarpGfx.smooth((d2 - 2.9) / 0.5));
        if (bodyAlpha > 0.01) {
            for (int i = 0; i < 6; i++) {
                V3 p = f.origin.add(f.partOffset(i)).add(0.0, pumpH, 0.0);
                drawBodyPart(p, d2 >= 2.3 ? (d2 - 2.3) * 3.5 : 0.0, f.yawRad, 0.0, 1.0, n, n2, bodyAlpha, i, cam.pos);
            }
        }

        // Trading chart beside the victim: pumps $0 -> $1,000 (0..2.3s), then red candle crashes at 2.3s
        double pumpProgress = LarpGfx.clamp(d2 / 2.25, 0.0, 1.0);
        int maxIdx = (int) Math.round(pumpProgress * 48.0);
        int greenCol = 0xFF33E86A;
        int redCol = 0xFFFF3B38;
        V3 prev = null;
        for (int i = 0; i <= maxIdx; i++) {
            V3 pt = f.origin.add(right.mul(f.chartX[i] * 0.65)).add(up.mul(f.chartY[i] * 0.85));
            if (prev != null) beam(cam, prev, pt, 0.042, greenCol, greenCol, env);
            prev = pt;
        }
        if (d2 >= 2.3 && prev != null) {
            double crashP = LarpGfx.smooth((d2 - 2.3) / 0.35);
            V3 crashBot = f.origin.add(right.mul((f.chartX[48] + 0.22) * 0.65)).add(up.mul(f.chartY[48] * 0.85 - crashP * 3.2));
            beam(cam, prev, crashBot, 0.095, redCol, redCol, env);
            starSprite(cam, crashBot.x, crashBot.y, crashBot.z, 0.16, d2 * 3.0, LarpGfx.mulAlpha(redCol, env));
            burst(cam, f, d2 - 2.3, f.origin.add(0.0, 0.2, 0.0), redCol, n2, 36, 1.9, d3);
        }
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        if (this.finishers.isEmpty() || Minecraft.thePlayer().isNull()) return;

        event.getEntityRenderer().B(0.0);
        try {
            double t = now();
            double maxDistSq = this.renderDistance.getValue() * this.renderDistance.getValue();
            Cam cam = LarpGfx.camera();

            LarpGfx.beginWorld();
            try {
                LarpGfx.blend(true);
                for (Finisher f : this.finishers) {
                    if (f.origin.distSq(cam.pos) > maxDistSq) continue;
                    double age = Math.max(0.0, t - f.startTime);
                    double fade = LarpGfx.clamp(f.fade(t), 0.0, 1.0);
                    if (fade <= 0.001) continue;

                    switch (f.styleIdx) {
                        case 0: renderExecution(cam, f, age, f.primary, f.secondary, fade); break;
                        case 1: renderSingularity(cam, f, age, f.primary, f.secondary, fade); break;
                        case 2: renderSoulPyre(cam, f, age, f.primary, f.secondary, fade); break;
                        case 3: renderStarOfDavid(cam, f, age, f.primary, f.secondary, fade); break;
                        case 4: renderTungTung(cam, f, age, f.primary, f.secondary, fade, false); break;
                        case 5: renderTungTung(cam, f, age, f.primary, f.secondary, fade, true); break;
                        case 6: renderSakura(cam, f, age, f.primary, f.secondary, fade); break;
                        case 7: renderShatter(cam, f, age, f.primary, f.secondary, fade); break;
                        case 8: renderRugPull(cam, f, age, f.primary, f.secondary, fade); break;
                    }
                }
            } finally {
                LarpGfx.endWorld();
            }
        } finally {
            event.getEntityRenderer().O(0.0);
        }
    }
}
