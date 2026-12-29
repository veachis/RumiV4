package gg.vape.module.combat;

import gg.vape.Vape;
import gg.vape.config.ClientSettings;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPreRenderTick;
import gg.vape.input.AttackKeyController;
import gg.vape.input.KeyBindingHelper;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.runtime.NativeBridge;
import gg.vape.value.BooleanValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Item;
import gg.vape.wrapper.impl.ItemStack;
import gg.vape.wrapper.impl.KeyBinding;
import gg.vape.wrapper.impl.Minecraft;

import java.util.Random;

public class CPSBooster extends Mod {
    public final BooleanValue boostLeft;
    public final BooleanValue boostRight;
    public final NumberValue extraClicks;
    public final BooleanValue holdToBoost;
    public final NumberValue holdTargetCps;
    public final BooleanValue eatingProtection;

    private boolean prevPhysLeft = false;
    private boolean prevPhysRight = false;
    private int leftExtraRemaining = 0;
    private int rightExtraRemaining = 0;
    private long nextLeftBoostTime = 0L;
    private long nextRightBoostTime = 0L;
    private long nextHoldLeftTime = 0L;
    private long nextHoldRightTime = 0L;

    private final Random random = new Random();

    public CPSBooster() {
        super("CPSBooster", -16711936, Category.COMBAT, "Injects 1-3 extra clicks alongside legitimate mouse clicks with millisecond timing and eating protection.");
        this.boostLeft = BooleanValue.create(this, "Boost Left Click", true, "Squeezes 1-3 extra clicks alongside left clicks.");
        this.boostRight = BooleanValue.create(this, "Boost Right Click", true, "Squeezes 1-3 extra clicks alongside right clicks.");
        this.extraClicks = NumberValue.create(this, "Extra Clicks", "#", "", 1.0, 2.0, 3.0, 1.0, "Extra clicks injected per physical click (e.g. +2 = 3x CPS).");
        this.holdToBoost = BooleanValue.create(this, "Continuous Hold Boost", true, "Continues squeezing high CPS while holding mouse button down.");
        this.holdTargetCps = NumberValue.create(this, "Hold Target CPS", "#", " cps", 10.0, 16.0, 22.0, 1.0, "Target CPS speed when holding mouse button.");
        this.eatingProtection = BooleanValue.create(this, "Eating Protection", true, "Completely pauses right click boosting while eating/drinking.");

        this.addValue(this.boostLeft, this.boostRight, this.extraClicks, this.holdToBoost, this.holdTargetCps, this.eatingProtection);
    }

    @EventHandler
    public void onRenderTick(EventPreRenderTick event) {
        if (!this.isEnabled()) return;
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player == null || player.isNull() || Minecraft.currentScreen().isNotNull()) {
            this.leftExtraRemaining = 0;
            this.rightExtraRemaining = 0;
            return;
        }

        KeyBinding attackKey = Minecraft.gameSettings().O();
        KeyBinding useKey = Minecraft.gameSettings().b$src$Lgg_vape_wrapper_impl_KeyBinding_$1yi3362();

        boolean physLeft = ClientSettings.isPhysicalKeyDown(attackKey);
        boolean physRight = ClientSettings.isPhysicalKeyDown(useKey);
        long now = System.currentTimeMillis();

        // 1. Physical Left Click Event: schedule immediate rapid extra clicks
        if (this.boostLeft.getEffectiveValue()) {
            if (physLeft && !this.prevPhysLeft) {
                this.leftExtraRemaining = ((Double) this.extraClicks.getValue()).intValue();
                this.nextLeftBoostTime = now + 14 + this.random.nextInt(12);
                this.nextHoldLeftTime = now + 150;
            } else if (physLeft && this.holdToBoost.getEffectiveValue() && this.leftExtraRemaining == 0) {
                // Continuous hold boosting
                long holdDelay = (long) (1000.0 / Math.max(1.0, ((Double) this.holdTargetCps.getValue())));
                if (now >= this.nextHoldLeftTime) {
                    this.executeLeftClick();
                    this.nextHoldLeftTime = now + holdDelay + (this.random.nextInt(15) - 7);
                }
            }
        }

        // 2. Physical Right Click Event: schedule immediate rapid extra clicks
        if (this.boostRight.getEffectiveValue()) {
            if (physRight && !this.prevPhysRight) {
                if (!this.isPlayerEating(player)) {
                    this.rightExtraRemaining = ((Double) this.extraClicks.getValue()).intValue();
                    this.nextRightBoostTime = now + 14 + this.random.nextInt(12);
                    this.nextHoldRightTime = now + 150;
                }
            } else if (physRight && this.holdToBoost.getEffectiveValue() && this.rightExtraRemaining == 0) {
                if (!this.isPlayerEating(player)) {
                    long holdDelay = (long) (1000.0 / Math.max(1.0, ((Double) this.holdTargetCps.getValue())));
                    if (now >= this.nextHoldRightTime) {
                        this.executeRightClick();
                        this.nextHoldRightTime = now + holdDelay + (this.random.nextInt(15) - 7);
                    }
                }
            }
        }

        this.prevPhysLeft = physLeft;
        this.prevPhysRight = physRight;

        // 3. Process Pending Extra Left Clicks
        if (this.leftExtraRemaining > 0 && now >= this.nextLeftBoostTime) {
            this.leftExtraRemaining--;
            this.nextLeftBoostTime = now + 18 + this.random.nextInt(14);
            this.executeLeftClick();
        }

        // 4. Process Pending Extra Right Clicks
        if (this.rightExtraRemaining > 0) {
            if (this.isPlayerEating(player)) {
                this.rightExtraRemaining = 0; // Cancel boost immediately to preserve eating
            } else if (now >= this.nextRightBoostTime) {
                this.rightExtraRemaining--;
                this.nextRightBoostTime = now + 18 + this.random.nextInt(14);
                this.executeRightClick();
            }
        }
    }

    private void executeLeftClick() {
        try {
            AttackKeyController.requestSyntheticAttack(this);
            NativeBridge.smd(1, 513); // WM_LBUTTONDOWN
            NativeBridge.smd(1, 514); // WM_LBUTTONUP
            triggerClickSound();
        } catch (Throwable ignored) {}
    }

    private void executeRightClick() {
        try {
            KeyBinding useKey = Minecraft.gameSettings().b$src$Lgg_vape_wrapper_impl_KeyBinding_$1yi3362();
            KeyBindingHelper.updateKeyBinding(useKey, true, true);
            NativeBridge.smd(2, 516); // WM_RBUTTONDOWN
            NativeBridge.smd(2, 517); // WM_RBUTTONUP
            triggerClickSound();
        } catch (Throwable ignored) {}
    }

    private void triggerClickSound() {
        ClickSound cs = Vape.INSTANCE.getModManager().getMod(ClickSound.class);
        if (cs != null && cs.isEnabled()) {
            cs.playClick();
        }
    }

    private boolean isPlayerEating(EntityPlayerSP player) {
        if (!this.eatingProtection.getEffectiveValue()) {
            return false;
        }
        if (player.l$src$Z$1io4duf()) {
            return true;
        }
        ItemStack held = player.B$src$Lgg_vape_wrapper_impl_ItemStack_$impdvt();
        if (held.isNotNull() && held.getItem().isNotNull()) {
            Item item = held.getItem();
            if (item.isInstance(MappedClasses.Di)
                    || item.isInstance(MappedClasses.ITEM_FOOD)
                    || item.isInstance(MappedClasses.Vl)) {
                KeyBinding useKey = Minecraft.gameSettings().b$src$Lgg_vape_wrapper_impl_KeyBinding_$1yi3362();
                return ClientSettings.isPhysicalKeyDown(useKey);
            }
        }
        return false;
    }
}
