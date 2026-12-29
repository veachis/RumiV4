package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventClickMouse;
import gg.vape.event.impl.EventPostAttack;
import gg.vape.event.impl.EventRender2D;
import gg.vape.event.impl.EventRightClickMouse;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.module.render.larp.LarpGfx;
import gg.vape.unmap.ModeSelection;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Minecraft;
import java.awt.Color;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Ported 1:1 from LarpClient ClickPulseModule: a ring pulses out of the crosshair when you click. */
public class ClickPulse extends Mod {
    private final ModeSelection bothOpt = new ModeSelection("Both");
    private final ModeSelection leftOpt = new ModeSelection("Left");
    private final ModeSelection rightOpt = new ModeSelection("Right");
    private final ModeSelection hitOpt = new ModeSelection("On Hit");

    private final ModeValue trigger;
    private final NumberValue size;
    private final NumberValue duration;
    private final NumberValue thickness;
    private final BooleanValue themeColor;
    private final ColorValue color;

    private final ArrayDeque<Long> pulses = new ArrayDeque<Long>();
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);

    public ClickPulse() {
        super("Click Pulse", -16711936, Category.RENDER, "A ring pulses out of the crosshair when you click");
        this.trigger = ModeValue.create((Object) this, "Trigger", this.bothOpt, this.bothOpt, this.leftOpt, this.rightOpt, this.hitOpt);
        this.size = NumberValue.create(this, "Size", "#", "px", 6.0, 14.0, 40.0, 1.0, "Final ring radius");
        this.duration = NumberValue.create(this, "Duration", "#", "ms", 120.0, 350.0, 1000.0, 10.0, "Milliseconds until the ring fades out");
        this.thickness = NumberValue.create(this, "Thickness", "#", "px", 2.0, 2.0, 8.0, 2.0, "Ring width in screen pixels");
        this.themeColor = BooleanValue.create(this, "Theme Color", true, "Follow the interface accent color");
        this.color = ColorValue.create(this, "Color", Color.WHITE);
        this.addValue(this.trigger, this.size, this.duration, this.thickness, this.themeColor, this.color);
    }

    @Override
    public void onEnable() {
        this.pulses.clear();
    }

    @Override
    public void onDisable() {
        this.pulses.clear();
    }

    private void push() {
        if (Minecraft.thePlayer().isNull()) return;
        if (this.pulses.size() >= 12) this.pulses.removeFirst();
        this.pulses.addLast(System.nanoTime());
    }

    @EventHandler
    public void onLeftClick(EventClickMouse event) {
        String m = this.trigger.getValue().getName();
        if (m.equals("Both") || m.equals("Left")) this.push();
    }

    @EventHandler
    public void onRightClick(EventRightClickMouse event) {
        String m = this.trigger.getValue().getName();
        if (m.equals("Both") || m.equals("Right")) this.push();
    }

    @EventHandler
    public void onHit(EventPostAttack event) {
        if (this.trigger.getValue().getName().equals("On Hit") && event.getTarget() != null && !event.getTarget().isNull()) this.push();
    }

    @EventHandler
    public void onRender2D(EventRender2D event) {
        if (this.pulses.isEmpty()) return;
        if (Minecraft.thePlayer().isNull()) { this.pulses.clear(); return; }

        long now = System.nanoTime();
        double dur = this.duration.getValue() * 1000000.0;
        while (!this.pulses.isEmpty() && (double) (now - this.pulses.peekFirst()) >= dur) this.pulses.removeFirst();
        if (this.pulses.isEmpty()) return;

        int base = this.themeColor.getValue() ? LarpGfx.THEME_A : LarpGfx.argb(this.color.getDisplayColor());
        int baseAlpha = base >>> 24;
        if (baseAlpha == 0) return;

        this.viewport.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, this.viewport);
        double scale = Math.max(1.0, (double) this.viewport.get(3) / Math.max(1, event.getDisplayHeight()));
        int steps = Math.max(1, (int) (this.thickness.getValue() / 2.0));
        double start = 3.0 * scale;
        double end = this.size.getValue() * scale;

        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glTranslated(event.getDisplayWidth() / 2.0, event.getDisplayHeight() / 2.0, 0.0);
        GL11.glScaled(1.0 / scale, 1.0 / scale, 1.0);
        try {
            for (long born : this.pulses) {
                double t = LarpGfx.clamp((double) (now - born) / dur, 0.0, 1.0);
                double ease = 1.0 - Math.pow(1.0 - t, 3.0);
                int a = (int) Math.round((double) baseAlpha * (1.0 - t) * (1.0 - t));
                if (a <= 0) continue;
                int col = a << 24 | base & 0xFFFFFF;
                int radius = (int) Math.round(start + (end - start) * ease);
                for (int i = 0; i < steps; i++) {
                    int r = radius - i * 2;
                    if (r < 2) break;
                    LarpGfx.color(col);
                    GL11.glBegin(GL11.GL_QUAD_STRIP);
                    for (int s = 0; s <= 64; s++) {
                        double ang = s * (Math.PI * 2.0 / 64.0);
                        double cs = Math.cos(ang), sn = Math.sin(ang);
                        GL11.glVertex2d(cs * (r - 2), sn * (r - 2));
                        GL11.glVertex2d(cs * r, sn * r);
                    }
                    GL11.glEnd();
                }
            }
        } finally {
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }
}
