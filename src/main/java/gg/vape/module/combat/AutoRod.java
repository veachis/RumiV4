package gg.vape.module.combat;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPreTick;
import gg.vape.input.KeyBindingInputState;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.utils.TimerUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.*;

import java.util.ArrayList;
import java.util.List;

public class AutoRod extends Mod {
    public final NumberValue maxRange;
    public final NumberValue minRange;
    public final NumberValue castDelay;
    public final NumberValue cooldown;
    public final BooleanValue onlyInCombat;
    public final BooleanValue onlyLooking;

    private final TimerUtil timer = new TimerUtil();
    private final TimerUtil cooldownTimer = new TimerUtil();
    private int phase = 0;
    private int originalSlot = -1;

    public AutoRod() {
        super("AutoRod", -16711936, Category.COMBAT, "Automatically casts fishing rod at enemies to stun and combo them, then instantly switches back to weapon.");
        this.maxRange = NumberValue.create(this, "Max Range", "#.#", "m", 3.0, 7.0, 12.0, 0.5, "Maximum distance to cast rod.");
        this.minRange = NumberValue.create(this, "Min Range", "#.#", "m", 1.0, 2.5, 6.0, 0.5, "Minimum distance before rodding.");
        this.castDelay = NumberValue.create(this, "Cast Delay", "#", "ms", 20.0, 60.0, 200.0, 10.0, "Time between rod cast and retract.");
        this.cooldown = NumberValue.create(this, "Cooldown", "#", "ms", 200.0, 600.0, 2000.0, 50.0, "Cooldown between rod attempts.");
        this.onlyInCombat = BooleanValue.create(this, "Only In Combat", false, "Only trigger when actively holding weapon or in combat.");
        this.onlyLooking = BooleanValue.create(this, "Only Looking", true, "Only trigger when crosshair is pointing towards target.");

        this.addValue(this.maxRange, this.minRange, this.castDelay, this.cooldown, this.onlyInCombat, this.onlyLooking);
    }

    private void reset() {
        this.phase = 0;
        this.originalSlot = -1;
    }

    private int findRodSlot() {
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player == null || player.isNull()) return -1;
        try {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack stack = player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().c(slot);
                if (stack == null || stack.isNull() || stack.getItem().isNull()) continue;
                String name = stack.getItem().getItemStackDisplayName(stack).toLowerCase();
                String registryName = String.valueOf(Item.f(stack.getItem())).toLowerCase();
                if (name.contains("rod") || registryName.contains("fishing_rod") || registryName.contains("fishingrod")) {
                    return slot;
                }
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    private EntityLivingBase findTarget(EntityPlayerSP player) {
        SilentAura sa = Vape.INSTANCE.getModManager().getMod(SilentAura.class);
        if (sa != null && sa.isEnabled() && sa.getTarget() != null && sa.getTarget().isNotNull()) {
            return sa.getTarget();
        }

        double maxR = ((Double) this.maxRange.getValue()).doubleValue();
        double minR = ((Double) this.minRange.getValue()).doubleValue();
        double bestDist = maxR * maxR;
        EntityLivingBase found = null;

        try {
            World world = Minecraft.theWorld();
            if (world != null && world.isNotNull()) {
                List list = new ArrayList(world.z());
                for (Object obj : list) {
                    if (obj == null) continue;
                    Entity entity = new Entity(obj);
                    if (!entity.isInstance(MappedClasses.zm)) continue;
                    if (entity.equals(player)) continue;

                    EntityLivingBase living = new EntityLivingBase(obj);
                    if (living.M$src$Z$ff28xj()) continue;

                    double dx = living.z() - player.z();
                    double dy = living.N() - player.N();
                    double dz = living.h() - player.h();
                    double distSq = dx * dx + dy * dy + dz * dz;

                    if (distSq < minR * minR || distSq > bestDist) continue;

                    if (this.onlyLooking.getEffectiveValue()) {
                        double yawTo = Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
                        double diff = Math.abs((yawTo - player.p()) % 360.0);
                        if (diff > 180.0) diff = 360.0 - diff;
                        if (diff > 50.0) continue;
                    }

                    bestDist = distSq;
                    found = living;
                }
            }
        } catch (Throwable ignored) {}

        return found;
    }

    @EventHandler
    public void onTick(EventPreTick event) {
        if (!this.isEnabled()) {
            this.reset();
            return;
        }

        EntityPlayerSP player = Minecraft.thePlayer();
        if (player == null || player.isNull() || Minecraft.theWorld().isNull()) {
            this.reset();
            return;
        }

        if (Minecraft.currentScreen().isNotNull()) {
            return;
        }

        long cd = ((Double) this.cooldown.getValue()).longValue();
        long delay = ((Double) this.castDelay.getValue()).longValue();

        switch (this.phase) {
            case 0: {
                if (!this.cooldownTimer.hasTimeElapsed(cd)) {
                    return;
                }

                EntityLivingBase target = this.findTarget(player);
                if (target == null || target.isNull()) {
                    return;
                }

                int rodSlot = this.findRodSlot();
                if (rodSlot == -1) {
                    return;
                }

                int curSlot = player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().v();
                if (curSlot == rodSlot) {
                    return;
                }

                this.originalSlot = curSlot;
                player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(rodSlot);
                KeyBindingInputState.sendUseKeyDown();
                KeyBindingInputState.sendUseKeyUp();
                this.timer.reset();
                this.phase = 1;
                break;
            }
            case 1: {
                if (this.timer.hasTimeElapsed(delay)) {
                    KeyBindingInputState.sendUseKeyDown();
                    KeyBindingInputState.sendUseKeyUp();
                    this.timer.reset();
                    this.phase = 2;
                }
                break;
            }
            case 2: {
                if (this.originalSlot != -1) {
                    player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.originalSlot);
                }
                this.cooldownTimer.reset();
                this.reset();
                break;
            }
        }
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.reset();
    }
}

