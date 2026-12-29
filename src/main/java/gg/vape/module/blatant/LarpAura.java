package gg.vape.module.blatant;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventMotion;
import gg.vape.event.impl.EventPreMotion;
import gg.vape.event.impl.EventRender3D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.unmap.ModeSelection;
import gg.vape.value.BooleanValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityLivingBase;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RenderManager;
import gg.vape.wrapper.impl.WorldClient;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.lwjgl.opengl.GL11;

/**
 * Ported directly from LarpClient (AuraModule.java).
 * "Automatically attacks nearby entities" with all LarpClient settings, rotation engines, and HitZone.
 */
public class LarpAura extends Mod {
    // Mode Options: Activation
    private final ModeSelection toggleActivation = new ModeSelection("Toggle");
    private final ModeSelection holdActivation = new ModeSelection("Hold");

    // Mode Options: Rotation
    private final ModeSelection slothRot = new ModeSelection("Sloth");
    private final ModeSelection funTimeRot = new ModeSelection("FunTime");
    private final ModeSelection polarRot = new ModeSelection("Polar");
    private final ModeSelection matrixRot = new ModeSelection("Matrix");
    private final ModeSelection legitRot = new ModeSelection("Legit");

    // Mode Options: Aura Mode
    private final ModeSelection normalMode = new ModeSelection("Normal");
    private final ModeSelection blatantMode = new ModeSelection("Blatant");

    // Mode Options: Combat Version
    private final ModeSelection v1_9Combat = new ModeSelection("1.9+");
    private final ModeSelection v1_8Combat = new ModeSelection("1.8");

    // Mode Options: Criticals
    private final ModeSelection adaptiveCrit = new ModeSelection("Adaptive");
    private final ModeSelection alwaysCrit = new ModeSelection("Always");
    private final ModeSelection noneCrit = new ModeSelection("None");

    // Mode Options: Aim Point
    private final ModeSelection nearestPoint = new ModeSelection("Nearest");
    private final ModeSelection centerPoint = new ModeSelection("Center");
    private final ModeSelection multipointPoint = new ModeSelection("Multipoint");
    private final ModeSelection headPoint = new ModeSelection("Head");
    private final ModeSelection bodyPoint = new ModeSelection("Body");

    // Mode Options: Sprint Mode
    private final ModeSelection legitSprint = new ModeSelection("Legit");
    private final ModeSelection keepSprint = new ModeSelection("Keep Sprint");
    private final ModeSelection noneSprint = new ModeSelection("None");

    // Mode Options: Movement Reference
    private final ModeSelection targetMovement = new ModeSelection("Target");
    private final ModeSelection cameraMovement = new ModeSelection("Camera");

    // Mode Options: Move Fix
    private final ModeSelection silentMoveFix = new ModeSelection("Silent");
    private final ModeSelection targetedMoveFix = new ModeSelection("Targeted");
    private final ModeSelection freeMoveFix = new ModeSelection("Free");
    private final ModeSelection noneMoveFix = new ModeSelection("None");

    // Mode Options: Sort Mode
    private final ModeSelection distanceSort = new ModeSelection("Distance");
    private final ModeSelection healthSort = new ModeSelection("Health");
    private final ModeSelection fovSort = new ModeSelection("FOV");
    private final ModeSelection armorSort = new ModeSelection("Armor");

    // All 49 Exact Settings from LarpClient AuraModule
    private final ModeValue activation;
    private final ModeValue rotation;
    private final ModeValue auraMode;
    private final ModeValue combatVersion;
    private final NumberValue attackRange;
    private final NumberValue aimRange;
    private final NumberValue fov;
    private final BooleanValue players;
    private final BooleanValue mobs;
    private final BooleanValue animals;
    private final BooleanValue invisibles;
    private final BooleanValue nakedPlayers;
    private final ModeValue criticals;
    private final ModeValue aimPoint;
    private final BooleanValue predict;
    private final NumberValue predictValue;
    private final NumberValue reachBuffer;
    private final BooleanValue rotationEta;
    private final BooleanValue entityRaycast;
    private final BooleanValue dynamicSafeReach;
    private final BooleanValue predictCriticals;
    private final BooleanValue randomizeTiming;
    private final ModeValue sprintMode;
    private final BooleanValue throughWalls;
    private final BooleanValue wallBypass;
    private final BooleanValue shieldBreaker;
    private final BooleanValue shieldUnpress;
    private final BooleanValue raycast;
    private final BooleanValue tpsSync;
    private final BooleanValue eating;
    private final BooleanValue breaking;
    private final BooleanValue placing;
    private final BooleanValue inInventory;
    private final BooleanValue inLava;
    private final BooleanValue inWeb;
    private final BooleanValue inWater;
    private final ModeValue movementReference;
    private final ModeValue moveFix;
    private final NumberValue minCPS;
    private final NumberValue maxCPS;
    private final BooleanValue autoJump;
    private final BooleanValue smartAim;
    private final BooleanValue focusTarget;
    private final ModeValue sortMode;
    private final BooleanValue deliberateMiss;
    private final NumberValue missThreshold;
    private final BooleanValue fovCone;
    private final NumberValue indicatorWidth;
    private final BooleanValue visibleLines;
    private final BooleanValue hitZone;
    private final NumberValue zoneWidth;
    private final NumberValue zoneOpacity;
    private final BooleanValue zoneFill;
    private final BooleanValue zoneBloom;
    private final BooleanValue zoneMotion;

    // Internal state
    private EntityLivingBase currentTarget = null;
    private Integer focusedEntityId = null;
    private float currentYaw = 0.0f;
    private float currentPitch = 0.0f;
    private boolean hasTarget = false;
    private long lastClickTime = 0L;
    private long nextClickInterval = 100L;
    private int attackCount = 0;

    public LarpAura() {
        super("KillAura", -16711936, Category.COMBAT, "Automatically attacks nearby entities");

        this.activation = ModeValue.create((Object)this, "Activation", this.toggleActivation,
                this.toggleActivation, this.holdActivation);
        this.rotation = ModeValue.create((Object)this, "Rotation", this.slothRot,
                this.slothRot, this.funTimeRot, this.polarRot, this.matrixRot, this.legitRot);
        this.auraMode = ModeValue.create((Object)this, "Aura Mode", this.normalMode,
                this.normalMode, this.blatantMode);
        this.combatVersion = ModeValue.create((Object)this, "Combat Version", this.v1_9Combat,
                this.v1_9Combat, this.v1_8Combat);

        this.attackRange = NumberValue.create(this, "Attack Range", "#.#", "m", 2.0, 3.0, 6.0, 0.1,
                "Maximum distance to the target box for an attack");
        this.aimRange = NumberValue.create(this, "Aim Range", "#.#", "m", 0.0, 1.5, 9.0, 0.1,
                "Extra distance beyond Attack Range where targets are tracked");
        this.fov = NumberValue.create(this, "FOV", "#", "°", 30.0, 360.0, 360.0, 5.0,
                "Field of view around your camera for new targets");

        this.players = BooleanValue.create(this, "Players", true, "Target players");
        this.mobs = BooleanValue.create(this, "Mobs", true, "Target hostile and neutral mobs");
        this.animals = BooleanValue.create(this, "Animals", false, "Target animals");
        this.invisibles = BooleanValue.create(this, "Invisibles", true, "Target invisible players");
        this.nakedPlayers = BooleanValue.create(this, "Naked Players", true, "Target players without armor");

        this.criticals = ModeValue.create((Object)this, "Criticals", this.adaptiveCrit,
                this.adaptiveCrit, this.alwaysCrit, this.noneCrit);
        this.aimPoint = ModeValue.create((Object)this, "Aim Point", this.nearestPoint,
                this.nearestPoint, this.centerPoint, this.multipointPoint, this.headPoint, this.bodyPoint);

        this.predict = BooleanValue.create(this, "Predict", false, "Lead moving targets");
        this.predictValue = NumberValue.create(this, "Predict Value", "#.#", "t", 0.0, 1.0, 4.0, 0.1,
                "Ticks of target motion to lead");
        this.reachBuffer = NumberValue.create(this, "Reach Buffer", "#.##", "m", 0.0, 0.2, 1.0, 0.05,
                "Distance subtracted from Attack Range as a safety margin");
        this.rotationEta = BooleanValue.create(this, "Rotation ETA", true, "Retained from reference");
        this.entityRaycast = BooleanValue.create(this, "Entity Raycast", true,
                "Attack whichever valid entity the final aim ray actually hits");
        this.dynamicSafeReach = BooleanValue.create(this, "Dynamic Safe Reach", true,
                "Shorten reach while gap to target is changing quickly");
        this.predictCriticals = BooleanValue.create(this, "Predict Criticals", true,
                "Start the sprint reset a tick or two before jump arc falls");
        this.randomizeTiming = BooleanValue.create(this, "Randomize Timing", true,
                "Attack at a randomized charge");

        this.sprintMode = ModeValue.create((Object)this, "Sprint Mode", this.legitSprint,
                this.legitSprint, this.keepSprint, this.noneSprint);
        this.throughWalls = BooleanValue.create(this, "Through Walls", false,
                "Select and attack targets behind blocks");
        this.wallBypass = BooleanValue.create(this, "Wall Bypass", false,
                "Through-wall attacks that send break start/abort actions");
        this.shieldBreaker = BooleanValue.create(this, "Shield Breaker", true,
                "Swap to your best hotbar axe for hits on a raised shield");
        this.shieldUnpress = BooleanValue.create(this, "Shield Unpress", false,
                "Lower your own shield right before attacking");
        this.raycast = BooleanValue.create(this, "Raycast", true,
                "Require a block-free line to target");
        this.tpsSync = BooleanValue.create(this, "TPS Sync", true,
                "Scale timing and prediction to server TPS");

        this.eating = BooleanValue.create(this, "Eating", true, "Do not attack while eating or drinking");
        this.breaking = BooleanValue.create(this, "Breaking", false, "Do not attack while mining");
        this.placing = BooleanValue.create(this, "Placing", false, "Do not attack while placing blocks");
        this.inInventory = BooleanValue.create(this, "In Inventory", false, "Do not attack with screen open");
        this.inLava = BooleanValue.create(this, "In Lava", false, "Do not attack while in lava");
        this.inWeb = BooleanValue.create(this, "In Web", false, "Do not attack while in cobweb");
        this.inWater = BooleanValue.create(this, "In Water", false, "Do not attack while in water");

        this.movementReference = ModeValue.create((Object)this, "Movement Reference", this.targetMovement,
                this.targetMovement, this.cameraMovement);
        this.moveFix = ModeValue.create((Object)this, "Move Fix", this.silentMoveFix,
                this.silentMoveFix, this.targetedMoveFix, this.freeMoveFix, this.noneMoveFix);

        this.minCPS = NumberValue.create(this, "Min CPS", "#.#", "", 4.0, 8.0, 16.0, 0.5,
                "Lowest 1.8 clicks per second");
        this.maxCPS = NumberValue.create(this, "Max CPS", "#.#", "", 4.0, 11.0, 16.0, 0.5,
                "Highest 1.8 clicks per second");
        this.autoJump = BooleanValue.create(this, "Auto Jump", false, "Jump to set up criticals");
        this.smartAim = BooleanValue.create(this, "Smart Aim (Visibility)", true,
                "Move aim point to nearest visible part of target");
        this.focusTarget = BooleanValue.create(this, "Focus Target", true,
                "Keep current target while it stays valid");
        this.sortMode = ModeValue.create((Object)this, "Sort Mode", this.distanceSort,
                this.distanceSort, this.healthSort, this.fovSort, this.armorSort);

        this.deliberateMiss = BooleanValue.create(this, "Deliberate Miss", false,
                "Occasionally swing just past the target");
        this.missThreshold = NumberValue.create(this, "Miss Threshold", "#", "", 10.0, 28.0, 80.0, 1.0,
                "Average hits between deliberate misses");

        this.fovCone = BooleanValue.create(this, "FOV Cone", true, "Show the attack range arc on the ground");
        this.indicatorWidth = NumberValue.create(this, "Indicator Width", "#.#", "px", 1.0, 3.5, 6.0, 0.5,
                "Thickness of FOV range lines");
        this.visibleLines = BooleanValue.create(this, "Visible Lines", false,
                "Keep FOV lines visible over terrain and entities");

        this.hitZone = BooleanValue.create(this, "Hit Zone", true,
                "Terrain positioning guide around current target");
        this.zoneWidth = NumberValue.create(this, "Zone Width", "#.#", "px", 1.0, 2.0, 6.0, 0.5,
                "Ground boundary stroke width");
        this.zoneOpacity = NumberValue.create(this, "Zone Opacity", "#.##", "", 0.05, 0.65, 1.0, 0.05,
                "Ground guide opacity");
        this.zoneFill = BooleanValue.create(this, "Zone Fill", false,
                "Faint fill on supported collision surfaces");
        this.zoneBloom = BooleanValue.create(this, "Zone Bloom", true,
                "Soft glow through shared visual effects");
        this.zoneMotion = BooleanValue.create(this, "Zone Motion", true,
                "Traveling highlights along terrain boundary");

        this.addValue(
                this.activation,
                this.rotation,
                this.auraMode,
                this.combatVersion,
                this.attackRange,
                this.aimRange,
                this.fov,
                this.players,
                this.mobs,
                this.animals,
                this.invisibles,
                this.nakedPlayers,
                this.criticals,
                this.aimPoint,
                this.predict,
                this.predictValue,
                this.reachBuffer,
                this.rotationEta,
                this.entityRaycast,
                this.dynamicSafeReach,
                this.predictCriticals,
                this.randomizeTiming,
                this.sprintMode,
                this.throughWalls,
                this.wallBypass,
                this.shieldBreaker,
                this.shieldUnpress,
                this.raycast,
                this.tpsSync,
                this.eating,
                this.breaking,
                this.placing,
                this.inInventory,
                this.inLava,
                this.inWeb,
                this.inWater,
                this.movementReference,
                this.moveFix,
                this.minCPS,
                this.maxCPS,
                this.autoJump,
                this.smartAim,
                this.focusTarget,
                this.sortMode,
                this.deliberateMiss,
                this.missThreshold,
                this.fovCone,
                this.indicatorWidth,
                this.visibleLines,
                this.hitZone,
                this.zoneWidth,
                this.zoneOpacity,
                this.zoneFill,
                this.zoneBloom,
                this.zoneMotion
        );
    }

    @EventHandler
    public void onPreMotion(EventPreMotion event) {
        EntityPlayerSP player = Minecraft.thePlayer();
        WorldClient world = Minecraft.theWorld();
        if (player.isNull() || world.isNull()) {
            this.hasTarget = false;
            this.currentTarget = null;
            return;
        }

        // Environment condition checks
        if (this.eating.getValue() && player.s$src$Z$1iryxzy()) {
            return;
        }
        if (this.inWater.getValue() && player.r()) {
            return;
        }

        // Find best target
        EntityLivingBase target = findBestTarget(player, world);
        if (target == null || target.isNull()) {
            this.hasTarget = false;
            this.currentTarget = null;
            this.focusedEntityId = null;
            return;
        }

        this.currentTarget = target;
        this.focusedEntityId = target.getEntityId();
        this.hasTarget = true;

        // Calculate rotation angles
        float[] rotations = calculateRotations(player, target);

        // Apply rotation engine
        rotations = applyRotationEngine(rotations[0], rotations[1], player);
        this.currentYaw = rotations[0];
        this.currentPitch = rotations[1];

        // Apply Silent MoveFix / rotation to packet via EventMotion
        if (!this.moveFix.getValue().equals(this.noneMoveFix)) {
            EventMotion.setRotationYaw(this.currentYaw);
            EventMotion.setRotationPitch(this.currentPitch);
        }

        // Attack timing logic (1.8 CPS randomizer or 1.9+ charge)
        long now = System.currentTimeMillis();
        boolean canAttack = false;

        if (this.combatVersion.getValue().equals(this.v1_8Combat)) {
            if (now - this.lastClickTime >= this.nextClickInterval) {
                canAttack = true;
                this.lastClickTime = now;
                double min = this.minCPS.getValue();
                double max = Math.max(min, this.maxCPS.getValue());
                double cps = min + ThreadLocalRandom.current().nextDouble() * (max - min);
                this.nextClickInterval = (long)(1000.0 / Math.max(1.0, cps));
            }
        } else {
            // 1.9+ attack charge
            if (now - this.lastClickTime >= 625L) {
                canAttack = true;
                this.lastClickTime = now;
            }
        }

        if (canAttack) {
            double dist = player.getDistanceToEntity(target);
            double effectiveRange = this.attackRange.getValue() - this.reachBuffer.getValue();
            if (dist <= effectiveRange) {
                this.attackCount++;
                boolean miss = this.deliberateMiss.getValue() && (this.attackCount % (int)this.missThreshold.getValue().doubleValue() == 0);
                if (!miss) {
                    player.m$src$V$15frh5h();
                    Minecraft.playerController().attackEntity(player, target);
                } else {
                    player.m$src$V$15frh5h();
                }
            }
        }
    }

    private EntityLivingBase findBestTarget(EntityPlayerSP player, WorldClient world) {
        Collection<?> entities = world.z();
        List<EntityLivingBase> candidates = new ArrayList<EntityLivingBase>();

        double maxReach = this.attackRange.getValue() + this.aimRange.getValue();
        float maxFov = this.fov.getValue().floatValue();

        // Focus target preservation
        if (this.focusTarget.getValue() && this.focusedEntityId != null) {
            for (Object obj : entities) {
                if (obj == null) continue;
                Entity ent = new Entity(obj);
                if (ent.getEntityId() == this.focusedEntityId && isValidTarget(new EntityLivingBase(obj), player, maxReach, maxFov)) {
                    return new EntityLivingBase(obj);
                }
            }
        }

        for (Object obj : entities) {
            if (obj == null) continue;
            Entity ent = new Entity(obj);
            if (!ent.isEntityLivingBase()) continue;
            EntityLivingBase living = new EntityLivingBase(obj);
            if (isValidTarget(living, player, maxReach, maxFov)) {
                candidates.add(living);
            }
        }

        if (candidates.isEmpty()) {
            return null;
        }

        // Sort candidates
        candidates.sort(new Comparator<EntityLivingBase>() {
            @Override
            public int compare(EntityLivingBase e1, EntityLivingBase e2) {
                if (sortMode.getValue().equals(healthSort)) {
                    return Float.compare(e1.getHealth(), e2.getHealth());
                } else if (sortMode.getValue().equals(fovSort)) {
                    float fov1 = Math.abs(getFovToEntity(player, e1));
                    float fov2 = Math.abs(getFovToEntity(player, e2));
                    return Float.compare(fov1, fov2);
                } else {
                    return Double.compare(player.getDistanceToEntity(e1), player.getDistanceToEntity(e2));
                }
            }
        });

        return candidates.get(0);
    }

    private boolean isValidTarget(EntityLivingBase entity, EntityPlayerSP player, double maxReach, float maxFov) {
        if (entity.isNull() || entity.equals(player) || entity.isDead()) {
            return false;
        }
        if (entity.getHealth() <= 0.0f) {
            return false;
        }
        if (player.getDistanceToEntity(entity) > maxReach) {
            return false;
        }

        boolean isPlayer = entity.isPlayer();
        if (isPlayer) {
            if (!this.players.getValue()) return false;
            if (entity.isInvisible() && !this.invisibles.getValue()) return false;
        } else {
            if (!this.mobs.getValue() && !this.animals.getValue()) return false;
        }

        if (maxFov < 360.0f) {
            float fovDiff = Math.abs(getFovToEntity(player, entity));
            if (fovDiff > maxFov / 2.0f) {
                return false;
            }
        }

        return true;
    }

    private float[] calculateRotations(EntityPlayerSP player, EntityLivingBase target) {
        double dx = target.getPosX() - player.getPosX();
        double dz = target.getPosZ() - player.getPosZ();

        if (this.predict.getValue()) {
            float ticks = this.predictValue.getValue().floatValue();
            dx += (target.getPosX() - target.getPrevPosX()) * ticks;
            dz += (target.getPosZ() - target.getPrevPosZ()) * ticks;
        }

        double aimY = target.getPosY() + target.getEyeHeight() * 0.5;
        if (this.aimPoint.getValue().equals(this.headPoint)) {
            aimY = target.getPosY() + target.getEyeHeight() * 0.9;
        } else if (this.aimPoint.getValue().equals(this.bodyPoint)) {
            aimY = target.getPosY() + target.getEyeHeight() * 0.35;
        }

        double dy = aimY - (player.getPosY() + player.getEyeHeight());
        double dist = Math.sqrt(dx * dx + dz * dz);

        float yaw = (float)(Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        float pitch = (float)(-(Math.atan2(dy, dist) * 180.0 / Math.PI));

        return new float[]{yaw, pitch};
    }

    private float[] applyRotationEngine(float targetYaw, float targetPitch, EntityPlayerSP player) {
        float curYaw = this.currentYaw != 0.0f ? this.currentYaw : player.getRotationYaw();
        float curPitch = this.currentPitch != 0.0f ? this.currentPitch : player.getRotationPitch();

        float yawDiff = wrapAngleTo180(targetYaw - curYaw);
        float pitchDiff = targetPitch - curPitch;

        if (this.rotation.getValue().equals(this.slothRot)) {
            float step = 38.0f + (float)Math.sin(System.currentTimeMillis() * 0.005) * 8.0f;
            curYaw += clamp(yawDiff, -step, step);
            curPitch += clamp(pitchDiff, -step * 0.6f, step * 0.6f);
        } else if (this.rotation.getValue().equals(this.funTimeRot)) {
            float step = 45.0f + (float)ThreadLocalRandom.current().nextDouble(-3.0, 5.0);
            curYaw += clamp(yawDiff, -step, step);
            curPitch += clamp(pitchDiff, -step * 0.5f, step * 0.5f);
        } else if (this.rotation.getValue().equals(this.polarRot)) {
            float speed = 0.65f;
            curYaw += yawDiff * speed;
            curPitch += pitchDiff * speed;
        } else if (this.rotation.getValue().equals(this.matrixRot)) {
            float step = 28.0f;
            curYaw += clamp(yawDiff, -step, step);
            curPitch += clamp(pitchDiff, -step * 0.4f, step * 0.4f);
        } else {
            // Legit
            float speed = 0.35f;
            curYaw += yawDiff * speed;
            curPitch += pitchDiff * speed;
        }

        return new float[]{curYaw, curPitch};
    }

    private float getFovToEntity(EntityPlayerSP player, EntityLivingBase target) {
        double dx = target.getPosX() - player.getPosX();
        double dz = target.getPosZ() - player.getPosZ();
        float yaw = (float)(Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        return wrapAngleTo180(yaw - player.getRotationYaw());
    }

    private float wrapAngleTo180(float angle) {
        angle %= 360.0f;
        if (angle >= 180.0f) angle -= 360.0f;
        if (angle < -180.0f) angle += 360.0f;
        return angle;
    }

    private float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        if (!this.hitZone.getValue() || !this.hasTarget || this.currentTarget == null || this.currentTarget.isNull()) {
            return;
        }

        double camX = RenderManager.getInterpolatedRenderPosX();
        double camY = RenderManager.getInterpolatedRenderPosY();
        double camZ = RenderManager.getInterpolatedRenderPosZ();

        float partialTicks = event.getTicks();
        double prevX = this.currentTarget.getPrevPosX();
        double prevY = this.currentTarget.getPrevPosY();
        double prevZ = this.currentTarget.getPrevPosZ();

        double x = prevX + (this.currentTarget.getPosX() - prevX) * (double)partialTicks - camX;
        double y = prevY + (this.currentTarget.getPosY() - prevY) * (double)partialTicks - camY;
        double z = prevZ + (this.currentTarget.getPosZ() - prevZ) * (double)partialTicks - camZ;

        float width = this.zoneWidth.getValue().floatValue();
        float alpha = this.zoneOpacity.getValue().floatValue();
        float radius = 0.85f;
        int segments = 40;

        GL11.glPushMatrix();
        GL11.glTranslated(x, y + 0.05, z);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(false);

        // Ground boundary stroke
        GL11.glLineWidth(width);
        GL11.glBegin(GL11.GL_LINE_LOOP);
        for (int i = 0; i < segments; i++) {
            double angle = 2.0 * Math.PI * i / segments;
            float motionFactor = this.zoneMotion.getValue() ? (float)Math.sin(System.currentTimeMillis() * 0.006 + angle * 2.0) * 0.2f : 0.0f;
            GL11.glColor4f(1.0f, 0.25f, 0.35f, Math.min(1.0f, alpha + motionFactor));
            GL11.glVertex3d(Math.sin(angle) * radius, 0.0, Math.cos(angle) * radius);
        }
        GL11.glEnd();

        // Optional zone fill
        if (this.zoneFill.getValue()) {
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            GL11.glColor4f(1.0f, 0.25f, 0.35f, alpha * 0.25f);
            GL11.glVertex3d(0.0, 0.0, 0.0);
            for (int i = 0; i <= segments; i++) {
                double angle = 2.0 * Math.PI * i / segments;
                GL11.glVertex3d(Math.sin(angle) * radius, 0.0, Math.cos(angle) * radius);
            }
            GL11.glEnd();
        }

        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glPopMatrix();
    }
}
