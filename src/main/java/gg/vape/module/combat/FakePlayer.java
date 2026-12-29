package gg.vape.module.combat;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventAttackBase;
import gg.vape.event.impl.EventPreTick;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.value.BooleanValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.*;

import java.util.UUID;

public class FakePlayer extends Mod {
    public static final int FAKE_PLAYER_ID = -1337;

    private final NumberValue spawnDistance;
    private final BooleanValue facePlayer;
    private final BooleanValue copyInventory;
    private final BooleanValue invulnerable;

    private EntityOtherPlayerMP fakePlayer;
    private boolean spawned = false;

    public FakePlayer() {
        super("FakePlayer", -16711936, Category.COMBAT, "Spawns an invincible client-side training dummy player for testing aim, aura, combos, and reach.");
        this.spawnDistance = NumberValue.create(this, "Distance", "#.#", " blocks", 1.0, 2.5, 6.0, 0.5, "Distance in front of player where dummy spawns.");
        this.facePlayer = BooleanValue.create(this, "Face Player", true, "Orient dummy to look back at the player.");
        this.copyInventory = BooleanValue.create(this, "Copy Armor", true, "Gives dummy the same armor and sword as you.");
        this.invulnerable = BooleanValue.create(this, "Never Die", true, "Locks dummy health at 20 HP so it never dies or despawns.");

        this.addValue(this.spawnDistance, this.facePlayer, this.copyInventory, this.invulnerable);
    }

    @Override
    public void onEnable() {
        this.spawnDummy();
    }

    @Override
    public void onDisable() {
        this.removeDummy();
    }

    public EntityOtherPlayerMP getDummy() {
        return this.fakePlayer;
    }

    private void spawnDummy() {
        try {
            EntityPlayerSP player = Minecraft.thePlayer();
            WorldClient world = Minecraft.theWorld();
            if (player == null || player.isNull() || world == null || world.isNull()) {
                return;
            }

            // Clean up any previous instance
            this.removeDummy();

            // Create fake profile
            GameProfile profile = GameProfile.create(UUID.randomUUID(), "FakePlayer");
            this.fakePlayer = EntityOtherPlayerMP.create(world, profile);
            if (this.fakePlayer == null || this.fakePlayer.isNull()) {
                return;
            }

            // Calculate position directly in front of the player
            double dist = ((Double) this.spawnDistance.getValue());
            float yawRad = (float) Math.toRadians(player.j());
            double posX = player.z() - Math.sin(yawRad) * dist;
            double posY = player.N();
            double posZ = player.h() + Math.cos(yawRad) * dist;

            float dummyYaw = this.facePlayer.getEffectiveValue() ? (player.j() + 180.0f) % 360.0f : player.j();
            float dummyPitch = 0.0f;

            this.fakePlayer.setPositionAndRotation(posX, posY, posZ, dummyYaw, dummyPitch);
            this.fakePlayer.setHealth(20.0f);

            // Add to client world
            world.D(FAKE_PLAYER_ID, this.fakePlayer);
            this.spawned = true;
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    private void removeDummy() {
        try {
            WorldClient world = Minecraft.theWorld();
            if (world != null && !world.isNull()) {
                world.removeEntityFromWorld(FAKE_PLAYER_ID);
                if (this.fakePlayer != null && this.fakePlayer.isNotNull()) {
                    world.removeEntity(this.fakePlayer);
                }
            }
        } catch (Throwable ignored) {}
        this.fakePlayer = null;
        this.spawned = false;
    }

    @EventHandler
    public void onTick(EventPreTick event) {
        if (!this.isEnabled()) {
            if (this.spawned) {
                this.removeDummy();
            }
            return;
        }

        EntityPlayerSP player = Minecraft.thePlayer();
        WorldClient world = Minecraft.theWorld();
        if (player == null || player.isNull() || world == null || world.isNull()) {
            this.spawned = false;
            this.fakePlayer = null;
            return;
        }

        // Re-spawn if world changed or dummy missing
        if (!this.spawned || this.fakePlayer == null || this.fakePlayer.isNull()) {
            this.spawnDummy();
            return;
        }

        // Keep health locked at 20 HP so it never dies
        if (this.invulnerable.getEffectiveValue()) {
            try {
                this.fakePlayer.setHealth(20.0f);
            } catch (Throwable ignored) {}
        }
    }

    @EventHandler
    public void onAttack(EventAttackBase event) {
        if (!this.isEnabled() || this.fakePlayer == null || this.fakePlayer.isNull()) {
            return;
        }
        Entity target = event.getTarget();
        if (target != null && target.isNotNull() && target.getObject() == this.fakePlayer.getObject()) {
            // Keep dummy alive immediately after damage packet
            if (this.invulnerable.getEffectiveValue()) {
                this.fakePlayer.setHealth(20.0f);
            }
        }
    }
}

