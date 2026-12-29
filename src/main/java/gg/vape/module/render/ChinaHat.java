package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventRender3D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.larp.LarpGfx;
import gg.vape.module.render.larp.LarpHats;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RenderManager;
import gg.vape.wrapper.impl.WorldClient;
import java.awt.Color;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.lwjgl.opengl.GL11;

/**
 * 1:1 port of LarpClient ChinaHatModule:
 * - Cone (ge.java)
 * - Kippah (jb.java)
 * - Crown (w_.java)
 * - Halo (ut.java)
 * - Horns (bl.java + g7.java)
 * - Dominus (tb.java)
 */
public class ChinaHat extends Mod {
    private final BooleanValue cone;
    private final BooleanValue kippah;
    private final BooleanValue crown;
    private final BooleanValue halo;
    private final BooleanValue horns;
    private final BooleanValue dominus;

    private final ColorValue kippahColor;
    private final ColorValue starColor;
    private final NumberValue kippahSize;
    private final NumberValue kippahHeight;
    private final NumberValue kippahOffset;
    private final NumberValue kippahOpacity;

    private final NumberValue accessorySize;
    private final NumberValue accessoryOpacity;

    private final BooleanValue self;
    private final BooleanValue otherPlayers;

    private final BooleanValue coneTheme;
    private final ColorValue topColor;
    private final ColorValue rimColor;
    private final NumberValue coneRadius;
    private final NumberValue coneHeight;
    private final NumberValue coneOffset;
    private final NumberValue opacity;
    private final BooleanValue outline;

    private final ColorValue hornColor;
    private final BooleanValue hornTheme;
    private final ColorValue fireColor;
    private final ColorValue fireCoreColor;
    private final BooleanValue fireTheme;
    private final NumberValue fireSize;
    private final NumberValue fireHeat;
    private final ColorValue dominusColor;

    private final Map<Integer, LarpHats.HornFire> fireByEntity = new HashMap<Integer, LarpHats.HornFire>();

    public ChinaHat() {
        super("China Hat", -16711936, Category.RENDER, "Wear any mix of cone, kippah, crown, halo, fiery horns and Dominus");

        this.cone = BooleanValue.create(this, "Cone", true, "Wear the cone hat");
        this.kippah = BooleanValue.create(this, "Kippah", false, "Wear the kippah");
        this.crown = BooleanValue.create(this, "Crown", false, "Wear the crown");
        this.halo = BooleanValue.create(this, "Halo", false, "Wear the halo");
        this.horns = BooleanValue.create(this, "Horns", false, "Wear the fiery horns");
        this.dominus = BooleanValue.create(this, "Dominus", false, "Wear the Dominus hood");

        this.kippahColor = ColorValue.create(this, "Kippah Color", new Color(0x17, 0x2B, 0x50));
        this.starColor = ColorValue.create(this, "Star Color", new Color(0xFF, 0xE2, 0xA3));
        this.kippahSize = NumberValue.create(this, "Kippah Size", "#.##", "m", 0.15, 0.22, 0.3, 0.01, "Skullcap radius in blocks");
        this.kippahHeight = NumberValue.create(this, "Kippah Height", "#.##", "m", 0.03, 0.08, 0.14, 0.01, "Rounded dome height in blocks");
        this.kippahOffset = NumberValue.create(this, "Kippah Offset", "#.###", "m", 0.0, 0.005, 0.1, 0.005, "Clearance above the head in blocks");
        this.kippahOpacity = NumberValue.create(this, "Kippah Opacity", "#.##", "", 0.1, 1.0, 1.0, 0.05, "Kippah fabric transparency");

        this.accessorySize = NumberValue.create(this, "Accessory Size", "#.##", "x", 0.6, 1.0, 1.4, 0.05, "Crown, halo, horns or Dominus scale");
        this.accessoryOpacity = NumberValue.create(this, "Accessory Opacity", "#.##", "", 0.1, 1.0, 1.0, 0.05, "Crown or halo transparency");

        this.self = BooleanValue.create(this, "Self", true, "Show your hat in third person");
        this.otherPlayers = BooleanValue.create(this, "Other Players", true, "Local preview on nearby players; never advertises their hats");

        this.coneTheme = BooleanValue.create(this, "Cone Theme", true, "Use the current theme gradient");
        this.topColor = ColorValue.create(this, "Top Color", new Color(0xCB, 0xAC, 0xDF));
        this.rimColor = ColorValue.create(this, "Rim Color", new Color(0x78, 0x55, 0xA4));
        this.coneRadius = NumberValue.create(this, "Cone Radius", "#.##", "m", 0.25, 0.6, 1.0, 0.05, "Brim radius in blocks");
        this.coneHeight = NumberValue.create(this, "Cone Height", "#.##", "m", 0.1, 0.3, 0.7, 0.05, "Cone height in blocks");
        this.coneOffset = NumberValue.create(this, "Cone Offset", "#.##", "m", 0.0, 0.04, 0.5, 0.01, "Height above the head");
        this.opacity = NumberValue.create(this, "Opacity", "#.##", "", 0.1, 0.65, 1.0, 0.05, "Cone transparency");
        this.outline = BooleanValue.create(this, "Outline", true, "Fine outline on the cone brim and kippah hem");

        this.hornColor = ColorValue.create(this, "Horn Color", new Color(0xFF, 0x11, 0x00));
        this.hornTheme = BooleanValue.create(this, "Horn Theme", false, "Horns use the theme's second color");
        this.fireColor = ColorValue.create(this, "Fire Color", new Color(0xFF, 0x59, 0x00));
        this.fireCoreColor = ColorValue.create(this, "Fire Core Color", new Color(0xFF, 0xF7, 0x00));
        this.fireTheme = BooleanValue.create(this, "Fire Theme", false, "Fire uses the theme accent");
        this.fireSize = NumberValue.create(this, "Fire Size", "#.##", "x", 0.5, 1.0, 2.0, 0.05, "Width and height of the fire between the horns");
        this.fireHeat = NumberValue.create(this, "Fire Heat", "#.##", "x", 0.5, 1.0, 2.0, 0.05, "How fast and high the flames rise");
        this.dominusColor = ColorValue.create(this, "Dominus Color", Color.WHITE);

        this.addValue(
                this.cone,
                this.kippah,
                this.crown,
                this.halo,
                this.horns,
                this.dominus,
                this.kippahColor,
                this.starColor,
                this.kippahSize,
                this.kippahHeight,
                this.kippahOffset,
                this.kippahOpacity,
                this.accessorySize,
                this.accessoryOpacity,
                this.self,
                this.otherPlayers,
                this.coneTheme,
                this.topColor,
                this.rimColor,
                this.coneRadius,
                this.coneHeight,
                this.coneOffset,
                this.opacity,
                this.outline,
                this.hornColor,
                this.hornTheme,
                this.fireColor,
                this.fireCoreColor,
                this.fireTheme,
                this.fireSize,
                this.fireHeat,
                this.dominusColor
        );
    }

    @Override
    public void onDisable() {
        this.fireByEntity.clear();
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        EntityPlayerSP localPlayer = Minecraft.thePlayer();
        WorldClient world = Minecraft.theWorld();
        if (localPlayer.isNull() || world.isNull()) {
            return;
        }

        float partialTicks = event.getTicks();
        double timeSec = LarpGfx.nowSeconds();
        LarpGfx.Cam cam = LarpGfx.camera();

        event.getEntityRenderer().B(0.0);
        try {
            if (this.self.getValue() && Minecraft.gameSettings().x() != 0) {
                renderCosmetics(localPlayer, partialTicks, timeSec, cam);
            }

            if (this.otherPlayers.getValue()) {
                Collection<?> loaded = world.z();
                for (Object obj : loaded) {
                    if (obj == null) continue;
                    Entity entity = new Entity(obj);
                    if (entity.isPlayer()) {
                        if (entity.equals(localPlayer)) continue;
                        if (entity.isDead()) continue;
                        renderCosmetics(entity, partialTicks, timeSec, cam);
                    }
                }
            }
        } finally {
            event.getEntityRenderer().O(0.0);
        }
    }

    private void renderCosmetics(Entity entity, float partialTicks, double timeSec, LarpGfx.Cam cam) {
        double prevX = entity.getPrevPosX();
        double prevY = entity.getPrevPosY();
        double prevZ = entity.getPrevPosZ();

        double posX = entity.getPosX();
        double posY = entity.getPosY();
        double posZ = entity.getPosZ();

        double worldX = prevX + (posX - prevX) * (double) partialTicks;
        double interpY = prevY + (posY - prevY) * (double) partialTicks;
        double neckWorldY = interpY + (entity.getEyeHeight() - 0.25f) - (entity.isSneaking() ? 0.17 : 0.0);
        double worldZ = prevZ + (posZ - prevZ) * (double) partialTicks;

        RenderManager rm = Minecraft.D();
        double renderPosX = rm.getRenderPosX();
        double renderPosY = rm.getRenderPosY();
        double renderPosZ = rm.getRenderPosZ();

        double rx = worldX - renderPosX;
        double ry = neckWorldY - renderPosY;
        double rz = worldZ - renderPosZ;

        float prevYaw = entity.getPrevRotationYawHead();
        float yawDiff = entity.getRotationYawHead() - prevYaw;
        while (yawDiff < -180.0f) yawDiff += 360.0f;
        while (yawDiff >= 180.0f) yawDiff -= 360.0f;
        float yaw = prevYaw + yawDiff * partialTicks;
        float pitch = entity.getPrevRotationPitch() + (entity.getRotationPitch() - entity.getPrevRotationPitch()) * partialTicks;

        float[] viewerHead = LarpHats.viewerInHeadSpace(-rx, -ry, -rz, yaw, pitch);
        double lit = 1.0;

        LarpGfx.begin3D();
        GL11.glPushMatrix();
        GL11.glTranslated(rx, ry, rz);
        GL11.glRotatef(180.0f - yaw, 0.0f, 1.0f, 0.0f);
        GL11.glRotatef(-pitch, 1.0f, 0.0f, 0.0f);

        double accScale = this.accessorySize.getValue();
        double accOpacity = this.accessoryOpacity.getValue();

        int hCol = this.hornTheme.getValue() ? LarpGfx.THEME_F : (this.hornColor.getDisplayColor().getRGB() | 0xFF000000);
        int fCol = this.fireTheme.getValue() ? LarpGfx.THEME_A : (this.fireColor.getDisplayColor().getRGB() | 0xFF000000);
        int cCol = this.fireTheme.getValue() ? LarpGfx.lerpColor(LarpGfx.THEME_A, -1, 0.45) : (this.fireCoreColor.getDisplayColor().getRGB() | 0xFF000000);

        if (this.horns.getValue()) {
            LarpHats.renderHornsMesh(accScale, hCol, fCol, cCol, lit);
        }

        if (this.dominus.getValue()) {
            int domCol = this.dominusColor.getDisplayColor().getRGB() | 0xFF000000;
            LarpHats.renderDominusMesh(accScale, domCol, lit);
        }

        if (this.crown.getValue()) {
            LarpHats.renderCrown(accScale, accOpacity, lit, viewerHead);
        }

        if (this.halo.getValue()) {
            LarpHats.renderHalo(accScale, accOpacity, timeSec, viewerHead);
        }

        if (this.kippah.getValue()) {
            double kOp = this.kippahOpacity.getValue();
            int kCol = LarpGfx.withAlpha(this.kippahColor.getDisplayColor().getRGB(), kOp);
            int sCol = LarpGfx.withAlpha(this.starColor.getDisplayColor().getRGB(), kOp);
            LarpHats.renderKippah(this.kippahSize.getValue(), this.kippahHeight.getValue(), this.kippahOffset.getValue(), kCol, sCol, this.outline.getValue(), lit);
        }

        if (this.cone.getValue()) {
            double cOp = this.opacity.getValue();
            int topC = LarpGfx.withAlpha(this.coneTheme.getValue() ? LarpGfx.THEME_A : this.topColor.getDisplayColor().getRGB(), cOp);
            int rimC = LarpGfx.withAlpha(this.coneTheme.getValue() ? LarpGfx.THEME_F : this.rimColor.getDisplayColor().getRGB(), cOp);
            LarpHats.renderCone(this.coneRadius.getValue(), this.coneHeight.getValue(), this.coneOffset.getValue(), topC, rimC, this.outline.getValue(), lit);
        }

        GL11.glPopMatrix();

        // Render world-space Horns Fire (g7.java) if Horns are enabled
        if (this.horns.getValue()) {
            LarpHats.HrnMesh mesh = LarpHats.getHornsMesh();
            if (mesh != null) {
                int entityId = entity.getEntityId();
                LarpHats.HornFire fire = this.fireByEntity.get(entityId);
                if (fire == null) {
                    fire = new LarpHats.HornFire(entityId);
                    this.fireByEntity.put(entityId, fire);
                }
                double[] off = LarpHats.headToWorldOffset(0.0, -0.5, mesh.centerZ * accScale, yaw, pitch);
                double fx = worldX + off[0];
                double fy = neckWorldY + off[1] + 0.24 * accScale;
                double fz = worldZ + off[2];
                fire.step(timeSec, fx, fy, fz, 0.0, 1.0, 0.0, accScale * this.fireSize.getValue(), this.fireHeat.getValue());
                fire.render(cam, fCol, cCol, 1.0);
            }
        }

        LarpGfx.end3D();
    }
}
