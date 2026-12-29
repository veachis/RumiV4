package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.EventPriority;
import gg.vape.event.impl.EventPreRenderTick;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.GameSettings;
import gg.vape.wrapper.impl.Minecraft;

public class CustomFov extends Mod {
    public final NumberValue fov;

    private float originalFov = -1.0f;

    public CustomFov() {
        super("CustomFOV", -16711936, Category.RENDER, "Sets your field of view to any value, including beyond the vanilla slider range.");
        this.fov = NumberValue.create(this, "FOV", "#", "°", 30.0, 90.0, 160.0, 1.0, "Field of view in degrees.");
        this.addValue(this.fov);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        try {
            GameSettings settings = Minecraft.gameSettings();
            if (settings != null) {
                this.originalFov = settings.g();
            }
        } catch (Throwable ignored) {
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRenderTick(EventPreRenderTick event) {
        if (!this.isEnabled()) {
            return;
        }
        try {
            GameSettings settings = Minecraft.gameSettings();
            if (settings == null) {
                return;
            }
            float target = ((Double) this.fov.getValue()).floatValue();
            if (Math.abs(settings.g() - target) > 0.01f) {
                settings.k(target);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onDisable() {
        super.onDisable();
        try {
            GameSettings settings = Minecraft.gameSettings();
            if (settings != null && this.originalFov > 0.0f) {
                settings.k(this.originalFov);
            }
        } catch (Throwable ignored) {
        }
    }
}

