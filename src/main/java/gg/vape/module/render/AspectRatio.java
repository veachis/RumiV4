package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.EventPriority;
import gg.vape.event.impl.EventPostSetupCameraTransform;
import gg.vape.event.impl.EventRenderItemInFirstPerson;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.unmap.ModeOption;
import gg.vape.value.BooleanValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

public class AspectRatio extends Mod {
    private final ModeOption mode4_3 = new ModeOption("4:3");
    private final ModeOption mode16_9 = new ModeOption("16:9");
    private final ModeOption mode16_10 = new ModeOption("16:10");
    private final ModeOption mode5_4 = new ModeOption("5:4");
    private final ModeOption mode1_1 = new ModeOption("1:1");
    private final ModeOption modeCustom = new ModeOption("Custom");

    public final ModeValue mode;
    public final NumberValue customRatio;
    public final BooleanValue stretchWorld;
    public final BooleanValue stretchHands;
    public final BooleanValue invertFactor;

    public AspectRatio() {
        super("AspectRatio", -16711936, Category.RENDER, "Stretches your 3D perspective to competitive aspect ratios (4:3 stretched, 16:10, 5:4, or custom) without shrinking viewport or black bars.");
        this.mode = ModeValue.create(this, "Preset", this.mode4_3, this.mode4_3, this.mode16_9, this.mode16_10, this.mode5_4, this.mode1_1, this.modeCustom);
        this.customRatio = NumberValue.create(this, "Custom Ratio", "#.##", "", 0.50, 1.33, 2.50, 0.01, "Custom aspect ratio width/height.");
        this.stretchWorld = BooleanValue.create(this, "Stretch World", true, "Stretches the 3D world perspective (CS:GO style).");
        this.stretchHands = BooleanValue.create(this, "Stretch Hands", true, "Applies aspect ratio stretching to held items and hands.");
        this.invertFactor = BooleanValue.create(this, "Invert Stretch", false, "Inverts the stretch multiplier (wider vs narrower).");

        this.addValue(this.mode, this.customRatio, this.stretchWorld, this.stretchHands, this.invertFactor);
    }

    public float getTargetRatio() {
        String sel = this.mode.getValue().getName();
        switch (sel) {
            case "4:3":
                return 4.0f / 3.0f;
            case "16:9":
                return 16.0f / 9.0f;
            case "16:10":
                return 16.0f / 10.0f;
            case "5:4":
                return 5.0f / 4.0f;
            case "1:1":
                return 1.0f;
            case "Custom":
            default:
                return ((Double) this.customRatio.getValue()).floatValue();
        }
    }

    public float getStretchFactor() {
        float defaultAspect = (float) Math.max(1, Display.getWidth()) / (float) Math.max(1, Display.getHeight());
        float target = this.getTargetRatio();
        if (target <= 0.01f) target = 1.0f;
        float factor = defaultAspect / target;
        if (this.invertFactor != null && this.invertFactor.getEffectiveValue()) {
            factor = 1.0f / factor;
        }
        return factor;
    }

    private long lastLogTime = 0L;
    private long lastSetupNanos = 0L;

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPostSetupCamera(EventPostSetupCameraTransform event) {
        if (!this.isEnabled() || !this.stretchWorld.getEffectiveValue()) {
            return;
        }
        long now = System.nanoTime();
        // Prevent compounding when multiple passes or hooks occur within the same frame (3ms guard)
        if (now - this.lastSetupNanos < 3000000L) {
            return;
        }
        this.lastSetupNanos = now;

        float factor = this.getStretchFactor();
        if (System.currentTimeMillis() - this.lastLogTime > 4000L) {
            this.lastLogTime = System.currentTimeMillis();
            Vape.debugLog("[AspectRatio] Active stretch: factor=" + factor + " target=" + this.getTargetRatio());
        }
        if (Math.abs(factor - 1.0f) > 0.001f) {
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glScalef(factor, 1.0f, 1.0f);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRenderHand(EventRenderItemInFirstPerson event) {
        if (!this.isEnabled() || !this.stretchHands.getEffectiveValue()) {
            return;
        }
        ViewModel vm = Vape.INSTANCE.getModManager().getMod(ViewModel.class);
        if (vm != null && vm.isEnabled()) {
            return;
        }
        float factor = this.getStretchFactor();
        if (Math.abs(factor - 1.0f) > 0.001f) {
            GL11.glScalef(factor, 1.0f, 1.0f);
        }
    }
}
