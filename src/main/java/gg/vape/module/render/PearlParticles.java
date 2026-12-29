package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPostTick;
import gg.vape.event.impl.EventRender3D;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.larp.LarpGfx;
import gg.vape.module.render.larp.LarpGfx.Cam;
import gg.vape.module.render.larp.LarpGfx.V3;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.WorldClient;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Random;

/** Ported 1:1 from LarpClient PearlParticlesModule + jq pearl_bloom sprite renderer. */
public class PearlParticles extends Mod {
    private final ColorValue color;
    private final NumberValue spawnRate;
    private final NumberValue size;
    private final NumberValue lifetime;
    private final NumberValue spread;
    private final NumberValue gravity;
    private final NumberValue fadeSpeed;
    private final BooleanValue colorAnimation;

    private static final class PearlDot {
        V3 pos;
        V3 prev;
        V3 vel;
        final double grav;
        final double born;
        final int serial;

        PearlDot(V3 pos, V3 vel, double grav, double born, int serial) {
            this.pos = this.prev = pos;
            this.vel = vel;
            this.grav = grav;
            this.born = born;
            this.serial = serial;
        }

        boolean stepAndExpired(double now, double maxLife) {
            this.prev = this.pos;
            this.pos = this.pos.add(this.vel);
            this.vel = this.vel.add(0.0, -this.grav, 0.0).mul(0.96);
            return now - this.born >= maxLife;
        }
    }

    private final HashMap<Integer, Object> trackedPearls = new HashMap<Integer, Object>();
    private final ArrayList<PearlDot> dots = new ArrayList<PearlDot>();
    private final Random rnd = new Random();
    private V3 lastPlayerPos;
    private int serialCounter;

    public PearlParticles() {
        super("Pearl Particles", -16711936, Category.RENDER, "Add glowing trails to ender pearls");
        // -8866817 = 0xFF78B3FF
        this.color = ColorValue.create(this, "Color", new Color(0x78, 0xB3, 0xFF));
        this.spawnRate = NumberValue.create(this, "Spawn Rate", "#", "", 1.0, 10.0, 10.0, 1.0, "Particles per pearl each tick");
        this.size = NumberValue.create(this, "Size", "#.##", "m", 0.05, 0.3, 0.5, 0.01, "Billboard width in blocks");
        this.lifetime = NumberValue.create(this, "Lifetime", "#.#", "s", 0.5, 0.5, 3.0, 0.1, "Seconds");
        this.spread = NumberValue.create(this, "Spread", "#.##", "", 0.01, 0.2, 0.2, 0.01, "Initial velocity spread");
        this.gravity = NumberValue.create(this, "Gravity", "#.###", "", 0.0, 0.008, 0.03, 0.001, "Downward acceleration per tick");
        this.fadeSpeed = NumberValue.create(this, "Fade Speed", "#.#", "", 0.3, 2.0, 2.0, 0.1, "Opacity fade exponent");
        this.colorAnimation = BooleanValue.create(this, "Color Animation", false, "Animate the theme gradient");
        this.addValue(this.color, this.spawnRate, this.size, this.lifetime, this.spread, this.gravity, this.fadeSpeed, this.colorAnimation);
    }

    @Override
    public void onEnable() { this.reset(); }

    @Override
    public void onDisable() { this.reset(); }

    private void reset() {
        this.trackedPearls.clear();
        this.dots.clear();
        this.lastPlayerPos = null;
        this.serialCounter = 0;
    }

    private static double now() { return System.nanoTime() / 1.0E9; }

    /** PearlParticlesModule.m */
    private static double dotWidth(double baseSize, double progress, int serial) {
        int h = serial * -1640531527;
        h ^= h >>> 16;
        double jitter = 0.74 + 0.26 * (double) (h >>> 8 & 0xFFFF) / 65535.0;
        return baseSize * jitter * (1.0 - 0.55 * LarpGfx.smooth(progress));
    }

    private double fadeAlpha(PearlDot dot, double t) {
        double p = LarpGfx.clamp((t - dot.born) / this.lifetime.getValue(), 0.0, 1.0);
        return Math.pow(1.0 - p, this.fadeSpeed.getValue());
    }

    private int dotColor(PearlDot dot, double t) {
        if (this.colorAnimation.getValue()) {
            return LarpGfx.mix(LarpGfx.THEME_A, LarpGfx.THEME_F, 0.5 + 0.5 * Math.sin(t * 2.0 + (double) dot.serial * 0.04));
        }
        return LarpGfx.argb(this.color.getDisplayColor()) | 0xFF000000;
    }

    @EventHandler
    public void onTick(EventPostTick event) {
        EntityPlayerSP me = Minecraft.thePlayer();
        WorldClient world = Minecraft.theWorld();
        if (me.isNull() || world.isNull()) {
            this.reset();
            return;
        }

        V3 mePos = new V3(me.getPosX(), me.getPosY(), me.getPosZ());
        if (this.lastPlayerPos != null && mePos.distSq(this.lastPlayerPos) > 256.0) {
            this.reset();
        }
        this.lastPlayerPos = mePos;

        double t = now();
        HashSet<Integer> seenIds = new HashSet<Integer>();
        int observed = 0;
        double sp = this.spread.getValue();
        double grav = this.gravity.getValue();
        int rate = this.spawnRate.getValue().intValue();

        Collection<?> entities = world.z();
        for (Object obj : entities) {
            if (obj == null) continue;
            Entity e = new Entity(obj);
            if (!e.isInstance(MappedClasses.Zg) || e.isDead()) continue;
            V3 ePos = new V3(e.getPosX(), e.getPosY(), e.getPosZ());
            if (ePos.distSq(mePos) > 16384.0) continue;
            if (++observed > 32) break;

            int id = e.getEntityId();
            seenIds.add(id);
            if (this.trackedPearls.get(id) == obj) {
                for (int i = 0; i < rate && this.dots.size() < 4096; i++) {
                    V3 vel = new V3(
                            (this.rnd.nextDouble() * 2.0 - 1.0) * sp,
                            (this.rnd.nextDouble() * 2.0 - 1.0) * sp * 0.25,
                            (this.rnd.nextDouble() * 2.0 - 1.0) * sp
                    );
                    this.dots.add(new PearlDot(ePos, vel, grav, t, this.serialCounter++));
                }
            }
            if (this.trackedPearls.size() < 32 || this.trackedPearls.containsKey(id)) {
                this.trackedPearls.put(id, obj);
            }
        }

        this.trackedPearls.keySet().retainAll(seenIds);
        double maxLife = this.lifetime.getValue();
        Iterator<PearlDot> it = this.dots.iterator();
        while (it.hasNext()) {
            if (it.next().stepAndExpired(t, maxLife)) {
                it.remove();
            }
        }
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        if (this.dots.isEmpty() || Minecraft.thePlayer().isNull()) return;

        event.getEntityRenderer().B(0.0);
        try {
            float partial = event.getTicks();
            double t = now();
            double life = this.lifetime.getValue();
            double baseSz = this.size.getValue();
            Cam cam = LarpGfx.camera();

            LarpGfx.beginWorld();
            try {
                LarpGfx.spriteBegin(2, true);
                for (PearlDot dot : this.dots) {
                    double alpha = this.fadeAlpha(dot, t);
                    if (alpha < 0.001) continue;
                    V3 renderPos = dot.prev.lerp(dot.pos, partial);
                    int col = this.dotColor(dot, t);
                    double p = LarpGfx.clamp((t - dot.born) / life, 0.0, 1.0);
                    col = LarpGfx.mix(col, (col & 0xFF000000) | 0xFFFFFF, 0.22 * Math.pow(1.0 - p, 4.0));
                    int finalCol = LarpGfx.mulAlpha(col, alpha);
                    if ((finalCol >>> 24) == 0) continue;
                    LarpGfx.pearlSprite(cam, renderPos, dotWidth(baseSz, p, dot.serial), finalCol);
                }
                LarpGfx.spriteEnd();
            } finally {
                LarpGfx.endWorld();
            }
        } finally {
            event.getEntityRenderer().O(0.0);
        }
    }
}
