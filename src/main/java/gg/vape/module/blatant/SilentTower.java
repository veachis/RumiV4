package gg.vape.module.blatant;

import gg.vape.config.ClientSettings;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPrePlayerTick;
import gg.vape.event.impl.EventPreTick;
import gg.vape.mapping.MappedClasses;
import gg.vape.mapping.mappings.MEntity;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.rotation.AdaptiveRotationController;
import gg.vape.rotation.RotationManager;
import gg.vape.utils.BlockUtil;
import gg.vape.utils.MathUtil;
import gg.vape.utils.TimerUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Block;
import gg.vape.wrapper.impl.BlockPos;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.EnumFacing;
import gg.vape.wrapper.impl.InventoryPlayer;
import gg.vape.wrapper.impl.ItemStack;
import gg.vape.wrapper.impl.KeyBinding;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.PlayerControllerMP;
import gg.vape.wrapper.impl.Vec3;
import gg.vape.wrapper.impl.WorldClient;
import org.lwjgl.input.Keyboard;

public class SilentTower extends Mod {
    private final BooleanValue silent;
    private final NumberValue delay;
    private final BooleanValue towerMotion;
    private final NumberValue motionBoost;
    private final BooleanValue swapSlot;
    private final BooleanValue swapBack;
    private final BooleanValue spaceOnly;

    private int originalSlot = -1;
    private boolean swapped;
    private final TimerUtil placeTimer = new TimerUtil();
    private AdaptiveRotationController rotationController;
    private long lastProcessedTickTime = 0L;

    public SilentTower() {
        super("SilentTower", -16711936, Category.WORLD, "Silently places blocks beneath you when jumping without moving your camera");
        this.silent = BooleanValue.create(this, "Silent aim", true, "Silently aims down toward placement without moving camera");
        this.spaceOnly = BooleanValue.create(this, "Space key only", true, "Only places blocks while holding the jump key");
        this.delay = NumberValue.create(this, "Delay", "#", "ms", 0.0, 25.0, 300.0, 25.0, "Delay between block placements");
        this.towerMotion = BooleanValue.create(this, "Tower motion", true, "Applies vertical velocity boost when block is placed beneath you");
        this.motionBoost = NumberValue.create(this, "Motion boost", "#.##", "", 0.35, 0.42, 0.60, 0.02, "Vertical ascent velocity");
        this.swapSlot = BooleanValue.create(this, "Auto select block", true, "Automatically selects block on hotbar");
        this.swapBack = BooleanValue.create(this, "Swap back", true, "Restores previous hotbar item when tower stops");

        this.addValue(this.silent, this.spaceOnly, this.delay, this.towerMotion, this.motionBoost, this.swapSlot, this.swapBack);
    }

    private void releaseSilentRotation() {
        if (this.rotationController != null) {
            try {
                RotationManager.INSTANCE.releaseController(this.rotationController);
            } catch (Throwable ignored) {
            }
            this.rotationController = null;
        }
    }

    private void handleSwapBack(EntityPlayerSP player) {
        this.releaseSilentRotation();
        if (this.swapBack.getEffectiveValue().booleanValue() && this.swapped && this.originalSlot != -1) {
            try {
                if (player != null && player.isNotNull()) {
                    player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.originalSlot);
                    Minecraft.playerController().Q();
                }
            } catch (Throwable ignored) {
            }
            this.swapped = false;
            this.originalSlot = -1;
        }
    }

    private boolean isJumpHeld() {
        try {
            if (Keyboard.isKeyDown(Keyboard.KEY_SPACE)) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            KeyBinding jumpKey = Minecraft.gameSettings().O();
            if (jumpKey.isNotNull()) {
                if (ClientSettings.isPhysicalKeyDown(jumpKey) || jumpKey.isKeyDown()) {
                    return true;
                }
                int code = jumpKey.getKeyCode();
                if (code > 0 && Keyboard.isKeyDown(code)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void applySilentAim(EntityPlayerSP player, float targetYaw, float targetPitch) {
        if (this.silent.getEffectiveValue().booleanValue()) {
            try {
                if (this.rotationController == null) {
                    this.rotationController = new AdaptiveRotationController(targetYaw, targetPitch);
                }
                this.rotationController.setRelativeMode(false);
                this.rotationController.setComplete(false);
                this.rotationController.setRetainAfterCompletion(true);
                this.rotationController.setTolerance(0.0f);
                this.rotationController.setSpeed(100.0f);
                this.rotationController.setCurrentYaw(targetYaw);
                this.rotationController.setCurrentPitch(targetPitch);
                this.rotationController.setTargetRotation(targetYaw, targetPitch);
                RotationManager.INSTANCE.setController(this.rotationController);
            } catch (Throwable ignored) {
            }
        } else {
            player.H(targetYaw);
            player.C(targetPitch);
        }
    }

    private float[] computeAimAngles(EntityPlayerSP player, double tx, double ty, double tz) {
        double eyeX = player.z();
        double eyeY = player.N() + (double)player.X();
        double eyeZ = player.h();
        double dx = tx - eyeX;
        double dy = ty - eyeY;
        double dz = tz - eyeZ;
        double distXZ = Math.sqrt(dx * dx + dz * dz);
        if (distXZ < 0.001) {
            return new float[]{player.J(), 89.5f};
        }
        float yaw = (float)(Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        float pitch = (float)(-(Math.atan2(dy, distXZ) * 180.0 / Math.PI));
        pitch = MathUtil.clamp(pitch, -90.0f, 89.8f);
        return new float[]{yaw, pitch};
    }

    private void runTowerTick() {
        long now = System.currentTimeMillis();
        if (now - this.lastProcessedTickTime < 15L) {
            return;
        }
        this.lastProcessedTickTime = now;

        EntityPlayerSP player = Minecraft.thePlayer();
        WorldClient world = Minecraft.theWorld();
        if (player.isNull() || world.isNull() || Minecraft.currentScreen().isNotNull()) {
            this.releaseSilentRotation();
            return;
        }

        boolean jumpHeld = this.isJumpHeld();
        boolean onGround = player.b$src$Z$fqlxe4();

        if (this.spaceOnly.getEffectiveValue().booleanValue() && !jumpHeld) {
            this.handleSwapBack(player);
            return;
        }

        if (onGround && !jumpHeld) {
            this.handleSwapBack(player);
            return;
        }

        InventoryPlayer inventory = player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6();
        if (inventory.isNull()) {
            return;
        }

        int currentSlot = inventory.v();
        int blockSlot = -1;

        if (this.swapSlot.getEffectiveValue().booleanValue()) {
            for (int i = 0; i < 9; i++) {
                ItemStack stack = inventory.c(i);
                if (stack.isNotNull() && stack.getItem().isNotNull() && stack.t() > 0 && stack.getItem().isInstance(MappedClasses.Vw)) {
                    blockSlot = i;
                    break;
                }
            }
        } else {
            ItemStack stack = inventory.c(currentSlot);
            if (stack.isNotNull() && stack.getItem().isNotNull() && stack.t() > 0 && stack.getItem().isInstance(MappedClasses.Vw)) {
                blockSlot = currentSlot;
            }
        }

        if (blockSlot == -1) {
            this.releaseSilentRotation();
            return;
        }

        if (this.originalSlot == -1) {
            this.originalSlot = currentSlot;
        }

        if (blockSlot != currentSlot) {
            inventory.g(blockSlot);
            Minecraft.playerController().Q();
            this.swapped = true;
        }

        double playerX = player.z();
        double playerY = player.N();
        double playerZ = player.h();

        int bx = (int)Math.floor(playerX);
        int by = (int)Math.floor(playerY) - 1;
        int bz = (int)Math.floor(playerZ);

        Block blockUnder = world.getBlockByPos(bx, by, bz);

        // If the block directly beneath feet is already solid (e.g. start of jump),
        // pre-aim silently straight down so rotation is ready the instant feet clear by + 1
        if (!BlockUtil.u(blockUnder)) {
            this.applySilentAim(player, player.J(), 89.5f);
            return;
        }

        long delayMs = ((Double)this.delay.getValue()).longValue();
        if (delayMs > 0L && !this.placeTimer.hasTimeElapsed(delayMs)) {
            return;
        }

        // Find support block & face to place into (bx, by, bz)
        int sx = bx;
        int sy = by - 1;
        int sz = bz;
        EnumFacing facing = null;
        double hx = (double)bx + 0.5;
        double hy = (double)by;
        double hz = (double)bz + 0.5;

        if (!BlockUtil.u(world.getBlockByPos(bx, by - 1, bz))) {
            sx = bx;
            sy = by - 1;
            sz = bz;
            facing = EnumFacing.g("up");
            hx = (double)bx + 0.5;
            hy = (double)by;
            hz = (double)bz + 0.5;
        } else if (!BlockUtil.u(world.getBlockByPos(bx - 1, by, bz))) {
            sx = bx - 1;
            sy = by;
            sz = bz;
            facing = EnumFacing.g("east");
            hx = (double)bx;
            hy = (double)by + 0.5;
            hz = (double)bz + 0.5;
        } else if (!BlockUtil.u(world.getBlockByPos(bx + 1, by, bz))) {
            sx = bx + 1;
            sy = by;
            sz = bz;
            facing = EnumFacing.g("west");
            hx = (double)bx + 1.0;
            hy = (double)by + 0.5;
            hz = (double)bz + 0.5;
        } else if (!BlockUtil.u(world.getBlockByPos(bx, by, bz - 1))) {
            sx = bx;
            sy = by;
            sz = bz - 1;
            facing = EnumFacing.g("south");
            hx = (double)bx + 0.5;
            hy = (double)by + 0.5;
            hz = (double)bz;
        } else if (!BlockUtil.u(world.getBlockByPos(bx, by, bz + 1))) {
            sx = bx;
            sy = by;
            sz = bz + 1;
            facing = EnumFacing.g("north");
            hx = (double)bx + 0.5;
            hy = (double)by + 0.5;
            hz = (double)bz + 1.0;
        } else if (!BlockUtil.u(world.getBlockByPos(bx - 1, by - 1, bz))) {
            sx = bx - 1;
            sy = by - 1;
            sz = bz;
            facing = EnumFacing.g("east");
            hx = (double)bx;
            hy = (double)by - 0.5;
            hz = (double)bz + 0.5;
        } else if (!BlockUtil.u(world.getBlockByPos(bx + 1, by - 1, bz))) {
            sx = bx + 1;
            sy = by - 1;
            sz = bz;
            facing = EnumFacing.g("west");
            hx = (double)bx + 1.0;
            hy = (double)by - 0.5;
            hz = (double)bz + 0.5;
        } else if (!BlockUtil.u(world.getBlockByPos(bx, by - 1, bz - 1))) {
            sx = bx;
            sy = by - 1;
            sz = bz - 1;
            facing = EnumFacing.g("south");
            hx = (double)bx + 0.5;
            hy = (double)by - 0.5;
            hz = (double)bz;
        } else if (!BlockUtil.u(world.getBlockByPos(bx, by - 1, bz + 1))) {
            sx = bx;
            sy = by - 1;
            sz = bz + 1;
            facing = EnumFacing.g("north");
            hx = (double)bx + 0.5;
            hy = (double)by - 0.5;
            hz = (double)bz + 1.0;
        }

        if (facing == null || facing.isNull()) {
            this.applySilentAim(player, player.J(), 89.5f);
            return;
        }

        float[] angles = this.computeAimAngles(player, hx, hy, hz);
        this.applySilentAim(player, angles[0], angles[1]);

        ItemStack heldStack = inventory.c(blockSlot);
        if (heldStack.isNull()) {
            return;
        }

        boolean placed = false;
        try {
            Minecraft.E(0);
            BlockPos supportPos = BlockPos.create(sx, sy, sz);
            Vec3 hitVec = Vec3.create(hx, hy, hz);
            placed = PlayerControllerMP.vapeInstance.getMappingsMapperCompat().hj.J(
                    Minecraft.playerController().getObject(),
                    player.getObject(),
                    world.getObject(),
                    heldStack.getObject(),
                    supportPos.getObject(),
                    facing.getObject(),
                    hitVec.getObject()
            );
            if (placed) {
                player.t$src$V$15jm1b0();
            }
        } catch (Throwable ignored) {
        }

        if (!placed) {
            try {
                Minecraft.gameSettings().b$src$Lgg_vape_wrapper_impl_KeyBinding_$1yi3362().onTick(1);
            } catch (Throwable ignored) {
            }
        }

        if (placed || !BlockUtil.u(world.getBlockByPos(bx, by, bz))) {
            this.placeTimer.reset();
            if (this.towerMotion.getEffectiveValue().booleanValue() && jumpHeld) {
                try {
                    double rawBoost = ((Double)this.motionBoost.getValue()).doubleValue();
                    double safeBoost = Math.min(0.42, Math.max(0.35, rawBoost));
                    MEntity.q(Entity.vapeInstance.getMappings().Rr, player.getObject(), safeBoost);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @EventHandler
    public void onPreTick(EventPreTick event) {
        this.runTowerTick();
    }

    @EventHandler
    public void onPlayerTick(EventPrePlayerTick event) {
        this.runTowerTick();
    }

    @Override
    public void onDisable() {
        this.handleSwapBack(Minecraft.thePlayer());
        this.originalSlot = -1;
        this.swapped = false;
    }
}
