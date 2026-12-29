package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventAttackBase;
import gg.vape.event.impl.EventPreTick;
import gg.vape.event.impl.EventRender3D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.combat.SilentAura;
import gg.vape.unmap.ImageParser$Format;
import gg.vape.utils.render.GlImageTexture;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.ActiveRenderInfo;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityLivingBase;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.ForgeVersion;
import gg.vape.wrapper.impl.GlStateManager;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RenderManager;
import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import org.lwjgl.opengl.GL11;

public class KillEffect extends Mod {
    private final NumberValue particleScale;
    private final NumberValue particleDuration;
    private final ColorValue effectColor;
    private final BooleanValue playExplosion;
    private final BooleanValue spawnRings;
    private final NumberValue burstCount;

    private GlImageTexture iconTexture;
    private boolean textureLoadAttempted;

    private final List<KillParticle> particles = new ArrayList<>();
    private final List<ExplosionDebris> explosionBursts = new ArrayList<>();
    private final List<Shockwave> shockwaves = new ArrayList<>();
    private final Random random = new Random();

    // Only triggers on entities that WE personally hit/eliminate
    private EntityLivingBase lastAttackedEntity = null;
    private long lastAttackTime = 0L;

    public KillEffect() {
        super("KillEffect", -16711936, Category.RENDER, "Projects RumiV4 logo flat on the ground and floats gentle star sparkles only when YOU eliminate an enemy.");
        this.particleScale = NumberValue.create(this, "Ground Logo Scale", "#.##", "x", 0.5, 1.25, 2.5, 0.05);
        this.particleDuration = NumberValue.create(this, "Duration", "#", " ticks", 15.0, 36.0, 80.0, 1.0);
        this.effectColor = ColorValue.create(this, "Effect Color", new Color(110, 205, 255, 220));
        this.playExplosion = BooleanValue.create(this, "Floating Stars", true, "Spawns delicate floating pastel star sparkles.");
        this.spawnRings = BooleanValue.create(this, "Ground Wave", true, "Renders a gentle pastel expanding ground ripple.");
        this.burstCount = NumberValue.create(this, "Star Count", "#", "", 6.0, 16.0, 40.0, 2.0);

        this.addValue(this.particleScale, this.particleDuration, this.effectColor, this.playExplosion, this.spawnRings, this.burstCount);
    }

    private GlImageTexture ensureIconTexture() {
        if (this.iconTexture != null) {
            return this.iconTexture;
        }
        if (this.textureLoadAttempted) {
            return null;
        }
        this.textureLoadAttempted = true;
        try {
            InputStream stream = KillEffect.class.getResourceAsStream("/textures/custom_cape.png");
            if (stream == null) {
                stream = KillEffect.class.getResourceAsStream("/resources/textures/custom_cape.png");
            }
            if (stream == null) {
                byte[] bytes = Vape.readResource("textures/custom_cape.png");
                if (bytes != null && bytes.length > 0) {
                    stream = new ByteArrayInputStream(bytes);
                }
            }
            if (stream != null) {
                this.iconTexture = new GlImageTexture(stream, 9729, 33071, ImageParser$Format.RGBA);
            }
        } catch (Throwable t) {
            Vape.logThrowable(t);
        }
        return this.iconTexture;
    }

    @EventHandler
    public void onAttack(EventAttackBase event) {
        if (!this.isEnabled()) return;
        Entity target = event.getTarget();
        if (target != null && target.isNotNull()) {
            try {
                this.lastAttackedEntity = new EntityLivingBase(target.getObject());
                this.lastAttackTime = System.currentTimeMillis();
            } catch (Throwable ignored) {}
        }
    }

    @EventHandler
    public void onTick(EventPreTick event) {
        if (!this.isEnabled()) {
            this.particles.clear();
            this.explosionBursts.clear();
            this.shockwaves.clear();
            return;
        }

        // 1. Check if the entity WE personally attacked has died
        if (this.lastAttackedEntity != null && this.lastAttackedEntity.isNotNull()) {
            long diff = System.currentTimeMillis() - this.lastAttackTime;
            if (diff < 4000L) {
                float health = 100.0f;
                try {
                    health = this.lastAttackedEntity.w$src$F$15l9epb();
                } catch (Throwable ignored) {}
                boolean isDead = (health <= 0.0f) || this.lastAttackedEntity.M$src$Z$ff28xj();
                if (isDead) {
                    // Spawn floor seal and floating stars right at their death coordinates
                    this.spawnKillEffect(
                            this.lastAttackedEntity.z(),
                            this.lastAttackedEntity.N(),
                            this.lastAttackedEntity.h()
                    );
                    this.lastAttackedEntity = null;
                }
            } else {
                this.lastAttackedEntity = null;
            }
        }

        // 2. Check if the entity SilentAura was actively hitting has died
        SilentAura aura = Vape.INSTANCE.getModManager().getMod(SilentAura.class);
        if (aura != null && aura.isEnabled()) {
            EntityLivingBase target = aura.getTarget();
            if (target != null && target.isNotNull()) {
                float h = 100.0f;
                try {
                    h = target.w$src$F$15l9epb();
                } catch (Throwable ignored) {}
                if (h <= 0.0f || target.M$src$Z$ff28xj()) {
                    this.spawnKillEffect(target.z(), target.N(), target.h());
                }
            }
        }

        // 3. Update ground seal particles
        int maxTicks = ((Double) this.particleDuration.getValue()).intValue();
        Iterator<KillParticle> it = this.particles.iterator();
        while (it.hasNext()) {
            KillParticle p = it.next();
            p.age++;
            if (p.age >= maxTicks) {
                it.remove();
            }
        }

        // 4. Update floating stars
        Iterator<ExplosionDebris> debIt = this.explosionBursts.iterator();
        while (debIt.hasNext()) {
            ExplosionDebris d = debIt.next();
            d.age++;
            d.prevX = d.x;
            d.prevY = d.y;
            d.prevZ = d.z;
            d.x += d.vx;
            d.y += d.vy;
            d.z += d.vz;
            d.vx *= 0.94;
            d.vy = (d.vy - 0.003) * 0.94;
            d.vz *= 0.94;
            d.size *= 0.965f;
            d.rotation += d.rotSpeed;

            if (d.age >= 26) {
                debIt.remove();
            }
        }

        // 5. Update ground ripple
        Iterator<Shockwave> swIt = this.shockwaves.iterator();
        while (swIt.hasNext()) {
            Shockwave s = swIt.next();
            s.age++;
            if (s.age >= 24) {
                swIt.remove();
            }
        }
    }

    public void spawnKillEffect(double x, double y, double z) {
        // Ground-level logo
        KillParticle p = new KillParticle(x, y, z);
        this.particles.add(p);
        this.shockwaves.add(new Shockwave(x, y, z));

        // Floating upward star sparkles ("o yıldızlar kalsın")
        if (this.playExplosion.getEffectiveValue()) {
            int count = ((Double) this.burstCount.getValue()).intValue();
            for (int i = 0; i < count; i++) {
                double angle = this.random.nextDouble() * Math.PI * 2.0;
                double speed = 0.08 + this.random.nextDouble() * 0.12;
                double vx = Math.cos(angle) * speed;
                double vy = 0.06 + this.random.nextDouble() * 0.10; // floating gently up
                double vz = Math.sin(angle) * speed;
                float sz = 0.12f + this.random.nextFloat() * 0.10f;
                this.explosionBursts.add(new ExplosionDebris(x, y + 0.3, z, vx, vy, vz, sz));
            }
        }
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        if (!this.isEnabled()) return;
        if (this.particles.isEmpty() && this.explosionBursts.isEmpty() && this.shockwaves.isEmpty()) return;

        EntityPlayerSP player = event.getThePlayer();
        if (player == null || player.isNull() || event.getWorld().isNull()) return;

        GlImageTexture texture = this.ensureIconTexture();

        float partialTicks = event.getTicks();
        double camX = RenderManager.getInterpolatedRenderPosX();
        double camY = RenderManager.getInterpolatedRenderPosY();
        double camZ = RenderManager.getInterpolatedRenderPosZ();

        if (ForgeVersion.MC_1_16_5.d() && Minecraft.gameSettings().x() != 0) {
            ActiveRenderInfo info = Minecraft.m$src$Lgg_vape_wrapper_impl_EntityRenderer_$13begmf().l();
            camX = info.o().getX();
            camY = info.o().getY();
            camZ = info.o().getZ();
        }

        event.getEntityRenderer().B(0.0);

        GL11.glPushMatrix();
        GlStateManager.enableBlend();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDepthMask(false);

        Color col = this.effectColor.getMutableColor();
        float r = col.getRed() / 255.0f;
        float g = col.getGreen() / 255.0f;
        float b = col.getBlue() / 255.0f;
        float baseScale = ((Double) this.particleScale.getValue()).floatValue();
        int maxTicks = ((Double) this.particleDuration.getValue()).intValue();

        // 1. Render PASTE Logo FLAT ON THE GROUND ("sadece yere vericek, dairesiz")
        if (texture != null) {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            texture.bind();

            for (KillParticle p : this.particles) {
                double px = p.x - camX;
                double py = p.y - camY;
                double pz = p.z - camZ;

                float life = (float) p.age / (float) maxTicks;
                float alpha = (float) Math.sin(Math.min(1.0f, life) * Math.PI);
                float scaleAnim = (0.85f + 0.15f * life) * baseScale;

                float iconW = 1.6f * scaleAnim;
                float iconH = iconW * ((float) texture.height / (float) texture.width);

                GL11.glColor4f(1.0f, 1.0f, 1.0f, alpha * 0.95f);
                GL11.glBegin(GL11.GL_QUADS);
                // Flat horizontal ground quad on X-Z plane at ground Y + 0.02
                GL11.glTexCoord2f(0.0f, 0.0f); GL11.glVertex3d(px - iconW / 2.0, py + 0.02, pz - iconH / 2.0);
                GL11.glTexCoord2f(1.0f, 0.0f); GL11.glVertex3d(px + iconW / 2.0, py + 0.02, pz - iconH / 2.0);
                GL11.glTexCoord2f(1.0f, 1.0f); GL11.glVertex3d(px + iconW / 2.0, py + 0.02, pz + iconH / 2.0);
                GL11.glTexCoord2f(0.0f, 1.0f); GL11.glVertex3d(px - iconW / 2.0, py + 0.02, pz + iconH / 2.0);
                GL11.glEnd();
            }
            GL11.glDisable(GL11.GL_TEXTURE_2D);
        }

        // 2. Render Delicate Floating Star Sparkles ("o yıldızlar kalsın")
        for (ExplosionDebris d : this.explosionBursts) {
            double dx = d.prevX + (d.x - d.prevX) * partialTicks - camX;
            double dy = d.prevY + (d.y - d.prevY) * partialTicks - camY;
            double dz = d.prevZ + (d.z - d.prevZ) * partialTicks - camZ;

            float alpha = Math.max(0.0f, 1.0f - ((float) d.age / 26.0f));

            GL11.glPushMatrix();
            GL11.glTranslated(dx, dy, dz);
            GL11.glRotatef(-player.j(), 0.0f, 1.0f, 0.0f);
            GL11.glRotatef(player.D(), 1.0f, 0.0f, 0.0f);
            GL11.glRotatef(d.rotation, 0.0f, 0.0f, 1.0f);

            float s = d.size;

            // Soft pastel star
            GL11.glColor4f(r, g, b, alpha * 0.70f);
            drawStar(s, s * 0.35f, d.starPoints);

            // Delicate white star core
            GL11.glColor4f(1.0f, 1.0f, 1.0f, alpha * 0.75f);
            drawStar(s * 0.45f, s * 0.15f, d.starPoints);

            GL11.glPopMatrix();
        }

        // 3. Ground Ripple Wave
        if (this.spawnRings.getEffectiveValue()) {
            for (Shockwave s : this.shockwaves) {
                double sx = s.x - camX;
                double sy = s.y - camY;
                double sz = s.z - camZ;
                float t = (s.age + partialTicks) / 24.0f;
                float alpha = Math.max(0.0f, 1.0f - t);

                float rInner = t * 2.8f;
                float rOuter = rInner + 0.15f;
                float ringA = alpha * 0.30f;

                GL11.glBegin(GL11.GL_QUAD_STRIP);
                for (int deg = 0; deg <= 360; deg += 15) {
                    double rad = Math.toRadians(deg);
                    double cos = Math.cos(rad);
                    double sin = Math.sin(rad);

                    GL11.glColor4f(r, g, b, ringA);
                    GL11.glVertex3d(sx + cos * rInner, sy + 0.02, sz + sin * rInner);

                    GL11.glColor4f(1.0f, 1.0f, 1.0f, 0.0f);
                    GL11.glVertex3d(sx + cos * rOuter, sy + 0.02, sz + sin * rOuter);
                }
                GL11.glEnd();
            }
        }

        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GlStateManager.disableBlend();
        GL11.glColor4f(1.0f, 1.0f, 1.0f, 1.0f);
        GL11.glPopMatrix();
        event.getEntityRenderer().O(0.0);
    }

    public static void drawStar(float outerRadius, float innerRadius, int points) {
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glVertex2f(0.0f, 0.0f);
        double step = Math.PI / points;
        for (int i = 0; i <= points * 2; i++) {
            double angle = i * step;
            float rad = (i % 2 == 0) ? outerRadius : innerRadius;
            GL11.glVertex2d(Math.cos(angle) * rad, Math.sin(angle) * rad);
        }
        GL11.glEnd();
    }

    private static class Shockwave {
        final double x, y, z;
        int age;

        Shockwave(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.age = 0;
        }
    }

    private static class KillParticle {
        double x, y, z;
        int age;

        KillParticle(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.age = 0;
        }
    }

    private static class ExplosionDebris {
        double x, y, z;
        double prevX, prevY, prevZ;
        double vx, vy, vz;
        float size;
        int age;
        float rotation;
        float rotSpeed;
        int starPoints;

        ExplosionDebris(double x, double y, double z, double vx, double vy, double vz, float size) {
            this.x = this.prevX = x;
            this.y = this.prevY = y;
            this.z = this.prevZ = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.size = size;
            this.age = 0;
            this.rotation = (float)(Math.random() * 360.0);
            this.rotSpeed = (float)((Math.random() - 0.5) * 14.0);
            this.starPoints = Math.random() > 0.4 ? 4 : 5;
        }
    }
}
