package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventRender3D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.unmap.ModeSelection;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityLivingBase;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.FontRenderer;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RenderManager;
import gg.vape.wrapper.impl.WorldClient;
import java.awt.Color;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.lwjgl.opengl.GL11;

/**
 * Ported directly from LarpClient (DamageMarkersModule and ct.java).
 * "Show dealt damage and your own health loss as floating numbers"
 */
public class DamageMarkers extends Mod {
    // Mode Options
    private final ModeSelection damageColorOpt = new ModeSelection("Damage");
    private final ModeSelection customColorOpt = new ModeSelection("Custom");

    // Exact Settings from LarpClient DamageMarkersModule
    private final NumberValue size;
    private final NumberValue lifeTime;
    private final BooleanValue selfDamage;
    private final BooleanValue friendHits;
    private final ModeValue color;
    private final ColorValue customColor;

    // Tracking state matching LarpClient ct.java
    private final Map<Integer, HealthRecord> healthTracker = new HashMap<Integer, HealthRecord>();
    private final List<DamageMarker> activeMarkers = new ArrayList<DamageMarker>();
    private final Random random = new Random(21463920019784013L);
    private long lastScanTime = 0L;

    public DamageMarkers() {
        super("Damage Markers", -16711936, Category.RENDER, "Show dealt damage and your own health loss as floating numbers");

        this.size = NumberValue.create(this, "Size", "#.##", "x", 0.5, 1.0, 2.5, 0.1, "Damage text size");
        this.lifeTime = NumberValue.create(this, "Life Time", "#", "ms", 300.0, 1000.0, 2500.0, 100.0, "Marker lifetime in milliseconds");
        this.selfDamage = BooleanValue.create(this, "Self Damage", true, "Show your own health loss");
        this.friendHits = BooleanValue.create(this, "Friend Hits", true, "Show damage attributed to friends");
        this.color = ModeValue.create((Object)this, "Color", this.damageColorOpt, this.damageColorOpt, this.customColorOpt);
        // -48060 -> 0xFFFF4444
        this.customColor = ColorValue.create(this, "Custom Color", new Color(0xFF, 0x44, 0x44, 0xFF));

        this.addValue(
                this.size,
                this.lifeTime,
                this.selfDamage,
                this.friendHits,
                this.color,
                this.customColor
        );
    }

    private static class HealthRecord {
        final float health;
        final long seenTime;
        HealthRecord(float health, long seenTime) {
            this.health = health;
            this.seenTime = seenTime;
        }
    }

    private static class DamageMarker {
        final String text;
        final float damage;
        final double x, y, z;
        final long born;
        final double lifetimeMs;

        DamageMarker(String text, float damage, double x, double y, double z, long born, double lifetimeMs) {
            this.text = text;
            this.damage = damage;
            this.x = x;
            this.y = y;
            this.z = z;
            this.born = born;
            this.lifetimeMs = lifetimeMs;
        }
    }

    /**
     * Exact formatting from LarpClient ct.m(float)
     */
    public static String formatDamage(float damage) {
        return BigDecimal.valueOf(damage).setScale(1, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * Exact damage tier colors from LarpClient ct.s(float):
     * f >= 5.0f ? -48060 : (f >= 3.0f ? -22016 : (f >= 1.0f ? -171 : -11141291))
     */
    public static Color getDamageTierColor(float damage) {
        if (damage >= 5.0f) {
            return new Color(0xFF, 0x44, 0x44); // Crimson
        } else if (damage >= 3.0f) {
            return new Color(0xFF, 0xAA, 0x00); // Orange
        } else if (damage >= 1.0f) {
            return new Color(0xFF, 0xFF, 0x55); // Yellow/Gold
        } else {
            return new Color(0x55, 0xFF, 0x55); // Green
        }
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        EntityPlayerSP localPlayer = Minecraft.thePlayer();
        WorldClient world = Minecraft.theWorld();
        if (localPlayer.isNull() || world.isNull()) {
            return;
        }

        long now = System.currentTimeMillis();

        // Health scan interval (every 40ms)
        if (now - this.lastScanTime > 40L) {
            this.lastScanTime = now;
            scanEntitiesHealth(localPlayer, world, now);
        }

        // Render markers
        if (this.activeMarkers.isEmpty()) {
            return;
        }

        event.getEntityRenderer().B(0.0);
        try {
            double camX = RenderManager.getInterpolatedRenderPosX();
            double camY = RenderManager.getInterpolatedRenderPosY();
            double camZ = RenderManager.getInterpolatedRenderPosZ();

            float userSize = this.size.getValue().floatValue();
            boolean useDamageColor = this.color.getValue().equals(this.damageColorOpt);
            Color customC = this.customColor.getDisplayColor();
            FontRenderer fontRenderer = Minecraft.getFontRenderer();

            GL11.glPushMatrix();
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDepthMask(false);

            Iterator<DamageMarker> it = this.activeMarkers.iterator();
            while (it.hasNext()) {
                DamageMarker marker = it.next();
                double progress = (double)(now - marker.born) / marker.lifetimeMs;
                if (progress >= 1.0) {
                    it.remove();
                    continue;
                }

                // Upward drift and alpha fade matching ct.Y
                double renderY = marker.y + progress * 0.55;
                double opacity = Math.max(0.0, 1.0 - progress);
                double scale = userSize * (1.0 + 0.12 * opacity);

                double rx = marker.x - camX;
                double ry = renderY - camY;
                double rz = marker.z - camZ;

                Color baseColor = useDamageColor ? getDamageTierColor(marker.damage) : customC;
                int alphaInt = (int)(opacity * 255.0);
                if (alphaInt <= 4) continue;

                GL11.glPushMatrix();
                GL11.glTranslated(rx, ry, rz);
                // Billboard rotation towards camera
                RenderManager rm = Minecraft.D();
                GL11.glRotatef(-rm.getPlayerViewX(), 0.0f, 1.0f, 0.0f);
                GL11.glRotatef(rm.getPlayerViewY(), 1.0f, 0.0f, 0.0f);
                float finalScale = -0.025f * (float)scale;
                GL11.glScalef(finalScale, finalScale, finalScale);

                String text = "-" + marker.text;
                int width = fontRenderer.getStringWidth(text);
                int colorWithAlpha = (alphaInt << 24) | (baseColor.getRed() << 16) | (baseColor.getGreen() << 8) | baseColor.getBlue();

                // Shadow and text
                fontRenderer.drawStringWithShadow(text, (double)(-width / 2.0f), 0.0, colorWithAlpha);

                GL11.glPopMatrix();
            }

            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glPopMatrix();
        } finally {
            event.getEntityRenderer().O(0.0);
        }
    }

    private void scanEntitiesHealth(EntityPlayerSP localPlayer, WorldClient world, long now) {
        Collection<?> entities = world.z();
        double maxLife = this.lifeTime.getValue();

        for (Object obj : entities) {
            if (obj == null) continue;
            Entity entity = new Entity(obj);
            EntityLivingBase living = new EntityLivingBase(obj);
            if (!entity.isEntityLivingBase()) continue;

            boolean isSelf = entity.equals(localPlayer);
            if (isSelf && !this.selfDamage.getValue()) continue;

            int id = entity.getEntityId();
            float currentHealth = living.getHealth();

            HealthRecord prev = this.healthTracker.get(id);
            if (prev != null) {
                float diff = prev.health - currentHealth;
                if (diff > 0.05f && diff < 100.0f) {
                    // Spawn marker with jitter matching ct.U
                    double randX = (this.random.nextDouble() - 0.5) * 0.5;
                    double randY = (this.random.nextDouble() - 0.5) * 0.25;
                    double randZ = (this.random.nextDouble() - 0.5) * 0.5;

                    double spawnX = entity.getPosX() + randX;
                    double spawnY = entity.getPosY() + entity.getEyeHeight() * 0.62 + randY;
                    double spawnZ = entity.getPosZ() + randZ;

                    if (this.activeMarkers.size() >= 256) {
                        this.activeMarkers.remove(0);
                    }
                    this.activeMarkers.add(new DamageMarker(
                            formatDamage(diff),
                            diff,
                            spawnX,
                            spawnY,
                            spawnZ,
                            now,
                            maxLife
                    ));
                }
            }
            this.healthTracker.put(id, new HealthRecord(currentHealth, now));
        }

        // Evict expired tracking records (after 3 seconds)
        this.healthTracker.entrySet().removeIf(entry -> now - entry.getValue().seenTime > 3000L);
    }
}
