package gg.vape.module.utility;

import gg.vape.config.ClientSettings;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPrePlayerTick;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.rotation.RotationManager;
import gg.vape.utils.ItemStackScoreUtil;
import gg.vape.utils.TimerUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Enchantment;
import gg.vape.wrapper.impl.EnchantmentHelper;
import gg.vape.wrapper.impl.InventoryPlayer;
import gg.vape.wrapper.impl.Item;
import gg.vape.wrapper.impl.ItemStack;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RayTraceResult;

public class AutoTool extends Mod {
    private final BooleanValue instantSwap;
    private final BooleanValue swapBack;
    private final BooleanValue swapWeapon;
    private final BooleanValue swapFromInventory;
    private final BooleanValue requireMouseDown;
    private final BooleanValue onlyWhileSneaking;
    private final NumberValue swapToDelay;
    private final NumberValue swapBackDelay;

    private int originalSlot = -1;
    private boolean swapped;
    private boolean swapPending;
    private boolean swapBackPending;
    private final TimerUtil swapTimer = new TimerUtil();
    private final TimerUtil swapBackTimer = new TimerUtil();
    private final TimerUtil invSwapCooldown = new TimerUtil();

    private static final long MAGIC_ID = -983995720679623614L;

    public AutoTool() {
        super("AutoTool", (int)MAGIC_ID, Category.WORLD, "Automatically swaps your hand to the appropriate tool");
        this.instantSwap = BooleanValue.create(this, "Instant swap", true, "Swaps to tool or weapon instantly without delay");
        this.swapWeapon = BooleanValue.create(this, "Swap weapon", true, "Swaps to the strongest weapon on your hotbar when targeting entities");
        this.swapFromInventory = BooleanValue.create(this, "Swap from inventory", true, "Swaps tools from inventory if not available on hotbar");
        this.swapToDelay = NumberValue.create(this, "Swap to delay", "#", "ms", 0.0, 50.0, 500.0, 50.0, "How long to wait before swapping to tool");
        this.swapBack = BooleanValue.create(this, "Swap back", false, "Swaps back to your original item when not hovering over blocks");
        this.swapBackDelay = NumberValue.create(this, "Swap back delay", "#", "ms", 50.0, 350.0, 1000.0, 50.0, "How long to wait before swapping back");
        this.requireMouseDown = BooleanValue.create(this, "Require mouse down", true, "Only swaps tools while holding left click");
        this.onlyWhileSneaking = BooleanValue.create(this, "Only while sneaking", false, "Only swaps tools while sneaking");

        this.swapWeapon.addDependentValues(this.instantSwap);
        this.swapBack.addDependentValues(this.swapBackDelay);
        this.addValue(this.instantSwap, this.swapWeapon, this.swapFromInventory, this.swapToDelay, this.swapBack, this.swapBackDelay, this.requireMouseDown, this.onlyWhileSneaking);
    }

    private RayTraceResult getTargetRayTrace() {
        try {
            RayTraceResult rayTrace = Minecraft.p$src$Lgg_vape_wrapper_impl_RayTraceResult_$5rw6n0();
            if (rayTrace.isNotNull() && (rayTrace.isBlockHit() || rayTrace.isEntityHit())) {
                return rayTrace;
            }
        } catch (Exception ignored) {
        }
        try {
            RayTraceResult extended = RotationManager.INSTANCE.getExtendedReachRayTrace();
            if (extended.isNotNull() && (extended.isBlockHit() || extended.isEntityHit())) {
                return extended;
            }
        } catch (Exception ignored) {
        }
        return Minecraft.p$src$Lgg_vape_wrapper_impl_RayTraceResult_$5rw6n0();
    }

    private float getToolScore(ItemStack itemStack, int x, int y, int z) {
        if (itemStack == null || itemStack.isNull()) {
            return 1.0f;
        }
        float speed = itemStack.V(x, y, z);
        if (speed > 1.0f) {
            try {
                int eff = EnchantmentHelper.q(Enchantment.efficiency(), itemStack);
                if (eff > 0) {
                    speed += (float)(eff * eff + 1);
                }
            } catch (Exception ignored) {
            }
        }
        Item item = itemStack.getItem();
        if (item.isNotNull() && ItemStackScoreUtil.I(item) && ItemStackScoreUtil.K(itemStack)) {
            speed /= 2.0f;
        }
        return speed;
    }

    private int findBestToolSlot(RayTraceResult rayTraceResult, boolean includeWeapons) {
        if (rayTraceResult == null || rayTraceResult.isNull()) {
            return -1;
        }

        InventoryPlayer inventory = Minecraft.thePlayer().V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6();
        if (inventory.isNull()) {
            return -1;
        }

        if (rayTraceResult.isBlockHit()) {
            int x = rayTraceResult.g();
            int y = rayTraceResult.T();
            int z = rayTraceResult.a$src$I$8nuo9d();

            float bestScore = 1.0f;
            int bestSlot = -1;

            // 1. Hotbar check (slots 0..8)
            for (int i = 0; i < 9; ++i) {
                ItemStack itemStack = inventory.c(i);
                float score = this.getToolScore(itemStack, x, y, z);
                if (score > bestScore) {
                    bestScore = score;
                    bestSlot = i;
                }
            }

            if (bestSlot != -1) {
                return bestSlot;
            }

            // 2. Main inventory check (slots 9..35) if hotbar has no effective tool
            if (this.swapFromInventory.getEffectiveValue().booleanValue()) {
                int bestInvSlot = -1;
                for (int i = 9; i < 36; ++i) {
                    ItemStack itemStack = inventory.c(i);
                    float score = this.getToolScore(itemStack, x, y, z);
                    if (score > bestScore) {
                        bestScore = score;
                        bestInvSlot = i;
                    }
                }
                if (bestInvSlot != -1) {
                    return 100 + bestInvSlot;
                }
            }

            return -1;
        }

        if (rayTraceResult.isEntityHit() && includeWeapons) {
            float bestScore = 1.0f;
            int bestSlot = -1;
            for (int i = 0; i < 9; ++i) {
                ItemStack itemStack = inventory.c(i);
                if (itemStack.isNull() || itemStack.getItem().isNull() || (!ItemStackScoreUtil.h(itemStack.getItem()) && !ItemStackScoreUtil.I(itemStack.getItem()))) {
                    continue;
                }
                float score = (float)ClientSettings.getWeaponDamageScore(itemStack);
                if (ItemStackScoreUtil.h(itemStack.getItem())) {
                    score = (float)((double)score + 0.01);
                }
                if (score > bestScore) {
                    bestScore = score;
                    bestSlot = i;
                }
            }
            return bestSlot;
        }

        return -1;
    }

    @EventHandler
    public void onTick(EventPrePlayerTick eventPrePlayerTick) {
        if (eventPrePlayerTick.getThePlayer().isNull() || Minecraft.currentScreen().isNotNull()) {
            return;
        }

        RayTraceResult rayTraceResult = this.getTargetRayTrace();
        boolean mouseDown = ClientSettings.isAttackButtonDown();
        int currentSlot = eventPrePlayerTick.getThePlayer().V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().v();
        int bestSlot = this.findBestToolSlot(rayTraceResult, this.swapWeapon.getEffectiveValue().booleanValue());

        if (this.requireMouseDown.getEffectiveValue().booleanValue() && !mouseDown) {
            bestSlot = -1;
        }
        if (this.onlyWhileSneaking.getEffectiveValue().booleanValue() && !eventPrePlayerTick.getThePlayer().P()) {
            bestSlot = -1;
        }

        // Swap back logic
        if (this.swapped && this.swapBack.getEffectiveValue().booleanValue() && !this.swapBackPending && bestSlot == -1 && this.originalSlot != -1) {
            this.swapBackPending = true;
            this.swapBackTimer.reset();
        }

        if (this.swapBackPending) {
            if (this.swapped && this.swapBackTimer.hasTimeElapsed(((Double)this.swapBackDelay.getValue()).longValue())) {
                if (this.originalSlot != -1 && this.originalSlot >= 0 && this.originalSlot < 9) {
                    eventPrePlayerTick.getThePlayer().V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.originalSlot);
                }
                this.swapped = false;
                this.swapBackPending = false;
                this.originalSlot = -1;
            }
            return;
        }

        // Swap to tool logic
        if (bestSlot != -1) {
            if (bestSlot < 9) {
                // Hotbar slot swap
                if (bestSlot != currentSlot) {
                    if (this.instantSwap.getEffectiveValue().booleanValue()) {
                        if (this.originalSlot == -1) {
                            this.originalSlot = currentSlot;
                        }
                        eventPrePlayerTick.getThePlayer().V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(bestSlot);
                        this.swapped = true;
                        this.swapPending = false;
                    } else {
                        if (!this.swapPending) {
                            this.swapPending = true;
                            this.swapTimer.reset();
                        } else if (this.swapTimer.hasTimeElapsed(((Double)this.swapToDelay.getValue()).longValue())) {
                            if (this.originalSlot == -1) {
                                this.originalSlot = currentSlot;
                            }
                            eventPrePlayerTick.getThePlayer().V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(bestSlot);
                            this.swapped = true;
                            this.swapPending = false;
                        }
                    }
                } else {
                    this.swapPending = false;
                }
            } else if (bestSlot >= 100) {
                // Main inventory item swap into current hotbar slot
                int invSlot = bestSlot - 100;
                if (this.invSwapCooldown.hasTimeElapsed(200L)) {
                    if (this.originalSlot == -1) {
                        this.originalSlot = currentSlot;
                    }
                    try {
                        Minecraft.playerController().O(0, invSlot, currentSlot, 2, Minecraft.thePlayer());
                        this.swapped = true;
                        this.invSwapCooldown.reset();
                    } catch (Exception ignored) {
                    }
                }
            }
        } else {
            this.swapPending = false;
        }
    }
}
