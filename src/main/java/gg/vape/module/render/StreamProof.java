package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventRender2D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.runtime.NativeBridge;

public class StreamProof
extends Mod {
    private boolean applied;

    public StreamProof() {
        super("StreamProof", -16711936, Category.RENDER, "Hides the game window from OBS, Discord screen share, and screenshots.");
    }

    private void applyAffinity(boolean enabled) {
        try {
            NativeBridge.ss(enabled ? "streamproof_on" : "streamproof_off");
        }
        catch (Throwable ignored) {
        }
    }

    @Override
    public void onEnable() {
        super.onEnable();
        this.applied = false;
        this.applyAffinity(true);
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.applied = false;
        this.applyAffinity(false);
    }

    @EventHandler
    public void onRender2D(EventRender2D event) {
        if (!this.applied) {
            this.applied = true;
            this.applyAffinity(true);
        }
    }
}
