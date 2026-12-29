package gg.vape.module.render.hud;

import gg.vape.module.render.hud.HudModule;
import gg.vape.module.render.hud.HudModuleGroup;
import gg.vape.ui.click.frame.impl.hud.FpsDisplayHudFrame;
import gg.vape.value.BooleanValue;
import gg.vape.value.NumberValue;
import java.util.Random;

public class FpsDisplayHudModule
extends HudModule {
    public final BooleanValue spoofFps;
    public final NumberValue minFps;
    public final NumberValue maxFps;

    private static final Random random = new Random();
    private static long lastUpdateTime = 0L;
    private static int currentSpoofedFps = 360;
    private static double targetFps = 360.0;

    public FpsDisplayHudModule() {
        super("FPS", HudModuleGroup.HUD, "fps", FpsDisplayHudFrame.class);
        this.setSuffix("Shows your current frames per second");

        this.spoofFps = BooleanValue.create(this, "Spoof FPS", false, "Simulates a realistic randomized legit FPS counter.");
        this.minFps = NumberValue.create(this, "Min FPS", "#", "", 30.0, 320.0, 2000.0, 10.0);
        this.maxFps = NumberValue.create(this, "Max FPS", "#", "", 30.0, 480.0, 2000.0, 10.0);

        this.spoofFps.addDependentValues(this.minFps, this.maxFps);
        this.addValue(this.spoofFps, this.minFps, this.maxFps);
    }

    public int getSpoofedFps() {
        int min = ((Double) this.minFps.getValue()).intValue();
        int max = ((Double) this.maxFps.getValue()).intValue();
        if (min > max) {
            int temp = min;
            min = max;
            max = temp;
        }

        long now = System.currentTimeMillis();
        // Update target every 250 - 450ms for realistic frame fluctuation
        if (now - lastUpdateTime > 280L) {
            lastUpdateTime = now;
            int range = Math.max(1, max - min);
            targetFps = min + random.nextInt(range);
        }

        // Smooth drift towards target with ±1 to 3 frame micro-jitter
        double delta = targetFps - currentSpoofedFps;
        currentSpoofedFps += (int) (delta * 0.35);
        currentSpoofedFps += random.nextInt(5) - 2;

        if (currentSpoofedFps < min) currentSpoofedFps = min;
        if (currentSpoofedFps > max) currentSpoofedFps = max;
        return currentSpoofedFps;
    }
}
