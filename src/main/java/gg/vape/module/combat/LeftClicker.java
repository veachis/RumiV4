package gg.vape.module.combat;

import gg.vape.Vape;
import gg.vape.click.ClickButton;
import gg.vape.click.ClickEngine;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPreRenderTick;
import gg.vape.event.impl.EventPreTick;
import gg.vape.input.InputEventDispatcher;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.control.SharedModuleControlClaims;
import gg.vape.module.none.ClientSettings;
import gg.vape.module.render.Animations;
import gg.vape.rotation.RotationManager;
import gg.vape.ui.click.component.GuiComponent;
import gg.vape.unmap.ItemLimitData;
import gg.vape.unmap.ModeOption;
import gg.vape.utils.TimerUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.LimitValue;
import gg.vape.value.ModeValue;
import gg.vape.value.RandomValue;
import gg.vape.wrapper.impl.Block;
import gg.vape.wrapper.impl.BlockPos;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.Packet;
import gg.vape.wrapper.impl.PlayerControllerMP;
import gg.vape.wrapper.impl.RayTraceResult;
import gg.vape.wrapper.impl.RayTraceResult_type;
import gg.vape.wrapper.impl.WorldClient;
import java.util.Arrays;

public class LeftClicker
extends ClickerMod {
    private boolean wasClicking = false;
    private long lastEntityTargetTime = 0L;
    private final BooleanValue jitter;
    private final ModeOption normalMode;
    private final ModeOption extraPlusMode;
    private final LimitValue blockBreakItems;
    private final ModeOption extraMode;
    private final RandomValue cps;
    private final BooleanValue breakBlocks;
    private final BooleanValue triggerMode;
    private final LimitValue itemWhitelist;
    private final BooleanValue breakBlocksWhitelist;
    private final BooleanValue limitItems;
    private final BooleanValue holdToClick = BooleanValue.create(this, "Hold to click", true);
    private final TimerUtil breakBlockTimer;
    private volatile boolean blocked = false;
    private final RandomValue breakBlocksDelay;
    private final ModeValue randomization;

    @Override
    public boolean shouldSimulateBlockHit(ClickEngine clickEngine, EntityPlayerSP player) {
        Animations animations = Vape.INSTANCE.getModManager().getMod(Animations.class);
        if (Packet.A()) {
            boolean animationsEnabled = animations.shouldBlock();
            GuiComponent.setLegacyComponentState(new GuiComponent[2]);
            return animationsEnabled;
        }
        return animations != null && animations.shouldBlock();
    }

    @Override
    public boolean isTriggerModeEnabled() {
        return this.triggerMode.getEffectiveValue();
    }

    private boolean isTargetingEntity() {
        try {
            RayTraceResult extended = RotationManager.INSTANCE.getExtendedReachRayTrace();
            if (extended != null && extended.isNotNull() && extended.getTypeOfHit().equals(RayTraceResult_type.entity()) && extended.getEntity().isNotNull()) {
                return true;
            }
            RayTraceResult normal = RotationManager.INSTANCE.getNormalReachRayTrace();
            if (normal != null && normal.isNotNull() && normal.getTypeOfHit().equals(RayTraceResult_type.entity()) && normal.getEntity().isNotNull()) {
                return true;
            }
            RayTraceResult mcMouseOver = Minecraft.p$src$Lgg_vape_wrapper_impl_RayTraceResult_$5rw6n0();
            if (mcMouseOver != null && mcMouseOver.isNotNull() && mcMouseOver.getTypeOfHit().equals(RayTraceResult_type.entity()) && mcMouseOver.getEntity().isNotNull()) {
                return true;
            }
        }
        catch (Throwable ignored) {
        }
        return false;
    }

    private boolean isValidBreakableBlock(RayTraceResult ray) {
        if (ray == null || ray.isNull()) {
            return false;
        }
        try {
            if (!ray.getTypeOfHit().equals(RayTraceResult_type.block())) {
                return false;
            }
            WorldClient world = Minecraft.theWorld();
            if (world == null || world.isNull()) {
                return true;
            }
            BlockPos pos = ray.getBlockPos();
            if (pos != null && pos.isNotNull()) {
                Block block = world.getBlockByPos(pos.getX(), pos.getY(), pos.getZ());
                if (block != null && block.isNotNull()) {
                    String name = block.U();
                    if (name != null) {
                        String lower = name.toLowerCase();
                        if (lower.contains("air") || lower.contains("water") || lower.contains("lava")) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }
        catch (Throwable ignored) {
            return true;
        }
    }

    private boolean isTargetingSolidBlock() {
        try {
            RayTraceResult mcMouseOver = Minecraft.p$src$Lgg_vape_wrapper_impl_RayTraceResult_$5rw6n0();
            if (this.isValidBreakableBlock(mcMouseOver)) {
                return true;
            }
            RayTraceResult normal = RotationManager.INSTANCE.getNormalReachRayTrace();
            if (this.isValidBreakableBlock(normal)) {
                return true;
            }
        }
        catch (Throwable ignored) {
        }
        return false;
    }

    private boolean computeBlocked() {
        if (!ClientSettings.INSTANCE.isInputEnabled()) {
            return true;
        }
        if (!InputEventDispatcher.getInstance().getFocusState().isFocused()) {
            return true;
        }
        if (SharedModuleControlClaims.mouseButtons.isLocked()) {
            return true;
        }
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNull()) {
            return true;
        }
        if (!this.shouldAllowClick(player)) {
            if (gg.vape.config.ClientSettings.isAttackButtonDown()) {
                this.suppressNextRelease = true;
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean isHitSelectActive() {
        HitSelect hitSelect = Vape.INSTANCE.getModManager().getMod(HitSelect.class);
        if (hitSelect == null) {
            return false;
        }
        return hitSelect.isEnabled() && hitSelect.isRightClickCancelActive();
    }

    public boolean shouldAllowClick(EntityPlayerSP player) {
        if (!gg.vape.config.ClientSettings.isAttackButtonDown()) {
            this.breakBlockTimer.reset();
            return true;
        }
        if (!this.breakBlocks.getEffectiveValue().booleanValue()) {
            return true;
        }
        if (Minecraft.currentScreen().isInstance(MappedClasses.Ft)) {
            return true;
        }
        if (this.breakBlocksWhitelist.getEffectiveValue().booleanValue() && !this.blockBreakItems.matches(player.getHeldItemHand())) {
            return true;
        }
        if (this.isTargetingEntity()) {
            this.lastEntityTargetTime = System.currentTimeMillis();
            this.breakBlockTimer.reset();
            return true;
        }
        boolean controllerHittingBlock = false;
        float blockDamage = 0.0f;
        try {
            PlayerControllerMP controller = Minecraft.playerController();
            if (controller != null && controller.isNotNull()) {
                controllerHittingBlock = controller.a();
                blockDamage = controller.c();
            }
        }
        catch (Throwable ignored) {
        }
        if (blockDamage > 0.0f || controllerHittingBlock) {
            if (this.isTargetingSolidBlock()) {
                return false;
            }
        }
        if (System.currentTimeMillis() - this.lastEntityTargetTime < 150L && blockDamage <= 0.0f) {
            this.breakBlockTimer.reset();
            return true;
        }
        if (this.isTargetingSolidBlock()) {
            long delay = (long)this.breakBlocksDelay.getRandomValue();
            if (delay <= 15L || this.breakBlockTimer.hasTimeElapsed(delay)) {
                return false;
            }
            return true;
        }
        this.breakBlockTimer.reset();
        return true;
    }

    @Override
    public boolean isClickCycleBlocked() {
        return this.blocked;
    }

    @EventHandler
    public void onPreRenderTickBlockCheck(EventPreRenderTick eventPreRenderTick) {
        this.blocked = this.computeBlocked();
    }

    @EventHandler
    public void updateBlockedState(EventPreTick eventPreTick) {
        this.blocked = this.computeBlocked();
        ClickEngine clickEngine = this.getClickEngine();
        if (this.blocked && InputEventDispatcher.getInstance().getFocusState().isFocused() && ClientSettings.INSTANCE.inputEnabled && Minecraft.currentScreen().isNull() && clickEngine.isActivationHeld()) {
            this.suppressNextRelease = true;
            if (!Minecraft.gameSettings().F().isKeyDown() || !this.wasClicking) {
                this.wasClicking = true;
                clickEngine.pressClickButton();
            }
        } else {
            this.wasClicking = false;
        }
    }

    @Override
    public String getDetailedSuffix() {
        return this.cps.getDisplayValue() + "cps";
    }

    public LeftClicker() {
        super("AutoClicker");
        this.normalMode = new ModeOption("Normal");
        this.extraMode = new ModeOption("Extra");
        this.extraPlusMode = new ModeOption("Extra+");
        this.randomization = ModeValue.create((Object)this, "Randomization", this.extraMode, this.normalMode, this.extraMode, this.extraPlusMode);
        this.jitter = BooleanValue.create(this, "Jitter", false);
        this.cps = RandomValue.create(this, "CPS", "#.#", "", 1.0, 6.0, 13.0, 20.0);
        this.limitItems = BooleanValue.create(this, "Limit items", false);
        this.itemWhitelist = LimitValue.create(this, "autoclicker-allowed-items", "Item whitelist", LimitValue.ALLOW_LIST_COLOR, new ItemLimitData("swords"));
        this.triggerMode = BooleanValue.create(this, "Trigger mode", false, "Only clicks while hovering an entity");
        this.breakBlocks = BooleanValue.create(this, "Break blocks", true);
        this.breakBlocksDelay = RandomValue.create(this, "Break blocks delay", "#", "", 0.0, 0.0, 0.0, 2000.0);
        this.breakBlocksWhitelist = BooleanValue.create(this, "Break blocks whitelist", false);
        this.blockBreakItems = LimitValue.create(this, "autoclicker-blockbreak-items", "Items", LimitValue.ALLOW_LIST_COLOR, Arrays.asList(new ItemLimitData("pickaxes"), new ItemLimitData("shovels")));
        this.breakBlockTimer = new TimerUtil();
        this.limitItems.addDependentValues(this.itemWhitelist);
        this.limitItems.setCompactListValue(this.itemWhitelist);
        this.breakBlocks.addDependentValues(this.breakBlocksDelay, this.breakBlocksWhitelist);
        this.breakBlocksWhitelist.setCompactListValue(this.blockBreakItems);
        this.breakBlocksWhitelist.addDependentValues(this.blockBreakItems);
        this.addValue(this.holdToClick, this.triggerMode, this.breakBlocks, this.breakBlocksDelay, this.breakBlocksWhitelist, this.blockBreakItems, this.cps, this.randomization, this.jitter, this.limitItems, this.itemWhitelist);
        ClickEngine clickEngine = new ClickEngine(ClickButton.LEFT, this.cps, this.limitItems, this.itemWhitelist, this.holdToClick, this.randomization, this.jitter);
        this.setClickEngine(clickEngine);
        this.cps.setMaximumFractionDigits(0);
    }
}
