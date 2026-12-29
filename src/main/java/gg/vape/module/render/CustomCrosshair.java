package gg.vape.module.render;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventRender2D;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.unmap.ModeOption;
import gg.vape.utils.render.GuiRenderPrimitives;
import gg.vape.value.BooleanValue;
import gg.vape.value.ColorValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Minecraft;
import java.awt.Color;
import java.lang.reflect.Field;
import org.lwjgl.opengl.GL11;

public class CustomCrosshair
extends Mod {
    private final ModeOption modeStar = new ModeOption("Star of David");
    private final ModeOption modeCross = new ModeOption("Classic Cross");
    private final ModeOption modeDot = new ModeOption("Dot");

    private final ModeOption cwMode = new ModeOption("Clockwise");
    private final ModeOption ccwMode = new ModeOption("Counter-Clockwise");

    private final ModeValue style;
    private final ColorValue color;
    private final NumberValue size;
    private final NumberValue thickness;
    private final BooleanValue spin;
    private final NumberValue spinSpeed;
    private final ModeValue spinDirection;
    private final BooleanValue fillCenter;
    private final BooleanValue outline;
    private final BooleanValue hideVanilla;
    private final BooleanValue rainbow;

    private double currentAngle = -90.0;
    private long lastFrameTimeMs = System.currentTimeMillis();

    public CustomCrosshair() {
        super("CustomCrosshair", -16711936, Category.RENDER, "Renders a clean, standalone custom crosshair and completely blocks the game's default crosshair.");
        this.style = ModeValue.create(this, "Style", this.modeStar, this.modeStar, this.modeCross, this.modeDot);
        this.color = ColorValue.create(this, "Color", new Color(0, 175, 255, 255));
        this.size = NumberValue.create(this, "Size", "#.#", "px", 1.5, 3.5, 12.0, 0.5);
        this.thickness = NumberValue.create(this, "Thickness", "#.#", "px", 0.5, 1.0, 3.0, 0.1);
        this.spin = BooleanValue.create(this, "Spin", false, "Smoothly rotates the crosshair.");
        this.spinSpeed = NumberValue.create(this, "Spin Speed", "#.#", "x", 0.2, 1.0, 6.0, 0.2);
        this.spinDirection = ModeValue.create(this, "Direction", this.cwMode, this.cwMode, this.ccwMode);
        this.fillCenter = BooleanValue.create(this, "Solid Core", true, "Fills the center core to completely conceal the vanilla crosshair.");
        this.outline = BooleanValue.create(this, "Outline", true, "Draws a subtle crisp outline.");
        this.hideVanilla = BooleanValue.create(this, "Hide Vanilla", true, "Suppresses and covers the default game crosshair.");
        this.rainbow = BooleanValue.create(this, "Rainbow", false, "Cycles RGB rainbow colors.");

        this.addValue(
                this.style,
                this.color,
                this.size,
                this.thickness,
                this.spin,
                this.spinSpeed,
                this.spinDirection,
                this.fillCenter,
                this.outline,
                this.hideVanilla,
                this.rainbow
        );
    }

    private static void setForgeCrosshairVisible(boolean visible) {
        try {
            Class<?> clazz = Class.forName("net.minecraftforge.client.GuiIngameForge");
            Field field = clazz.getField("renderCrosshairs");
            field.setBoolean(null, visible);
        }
        catch (Throwable ignored) {
        }
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (this.hideVanilla.getEffectiveValue().booleanValue()) {
            setForgeCrosshairVisible(false);
        }
    }

    @Override
    public void onDisable() {
        super.onDisable();
        setForgeCrosshairVisible(true);
    }

    @EventHandler
    public void onRender2D(EventRender2D event) {
        if (event.getThePlayer().isNull() || event.getWorld().isNull()) {
            return;
        }

        int displayWidth = Minecraft.J();
        int displayHeight = Minecraft.h();
        double centerX = (double)displayWidth / 4.0;
        double centerY = (double)displayHeight / 4.0;

        double radius = ((Double)this.size.getValue()).doubleValue();
        float lineWidth = ((Double)this.thickness.getValue()).floatValue();

        long now = System.currentTimeMillis();
        long deltaMs = Math.min(100L, Math.max(0L, now - this.lastFrameTimeMs));
        this.lastFrameTimeMs = now;

        if (this.spin.getEffectiveValue().booleanValue()) {
            double speed = ((Double)this.spinSpeed.getValue()).doubleValue();
            double dirMultiplier = (this.spinDirection.getValue() == this.ccwMode) ? -1.0 : 1.0;
            this.currentAngle = (this.currentAngle + dirMultiplier * ((double)deltaMs * 0.04 * speed)) % 360.0;
        } else {
            this.currentAngle = -90.0;
        }

        Color baseColor = this.color.getMutableColor();
        Color drawColor;
        if (this.rainbow.getEffectiveValue().booleanValue()) {
            float hue = (float)((double)(now % 8000L) / 8000.0);
            int rgb = Color.HSBtoRGB(hue, 0.85f, 1.0f);
            drawColor = new Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, baseColor.getAlpha());
        } else {
            drawColor = new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), baseColor.getAlpha());
        }

        Color outlineColor = new Color(0, 0, 0, Math.min(210, drawColor.getAlpha()));
        boolean hasOutline = this.outline.getEffectiveValue().booleanValue();

        // 1. Hide/Mask the vanilla crosshair
        if (this.hideVanilla.getEffectiveValue().booleanValue()) {
            setForgeCrosshairVisible(false);

            // Solid opaque backdrop directly over the vanilla crosshair center
            double maskR = Math.max(2.5, radius * 0.70);
            GuiRenderPrimitives.C(centerX - maskR, centerY - maskR, maskR * 2.0, maskR * 2.0, new Color(0, 0, 0, 220));
        }

        Object selectedStyle = this.style.getValue();

        // Mode: Dot
        if (selectedStyle == this.modeDot) {
            double dotR = Math.max(0.75, radius * 0.4);
            if (hasOutline) {
                GuiRenderPrimitives.C(centerX - dotR - 0.5, centerY - dotR - 0.5, (dotR + 0.5) * 2.0, (dotR + 0.5) * 2.0, outlineColor);
            }
            GuiRenderPrimitives.C(centerX - dotR, centerY - dotR, dotR * 2.0, dotR * 2.0, drawColor);
            return;
        }

        // Mode: Classic Cross
        if (selectedStyle == this.modeCross) {
            double gap = 1.6;
            double len = radius * 1.3;
            double rotRad = this.spin.getEffectiveValue().booleanValue() ? Math.toRadians(this.currentAngle + 90.0) : 0.0;
            double cos = Math.cos(rotRad);
            double sin = Math.sin(rotRad);

            drawRotatedArm(centerX, centerY, 0, -gap, 0, -gap - len, cos, sin, lineWidth, drawColor, hasOutline, outlineColor);
            drawRotatedArm(centerX, centerY, 0, gap, 0, gap + len, cos, sin, lineWidth, drawColor, hasOutline, outlineColor);
            drawRotatedArm(centerX, centerY, -gap, 0, -gap - len, 0, cos, sin, lineWidth, drawColor, hasOutline, outlineColor);
            drawRotatedArm(centerX, centerY, gap, 0, gap + len, 0, cos, sin, lineWidth, drawColor, hasOutline, outlineColor);

            if (this.fillCenter.getEffectiveValue().booleanValue()) {
                GuiRenderPrimitives.C(centerX - 0.75, centerY - 0.75, 1.5, 1.5, drawColor);
            }
            return;
        }

        // Mode: Star of David
        double baseRad = Math.toRadians(this.currentAngle);
        double[] t1x = new double[3];
        double[] t1y = new double[3];
        double[] t2x = new double[3];
        double[] t2y = new double[3];

        for (int i = 0; i < 3; ++i) {
            double a1 = baseRad + (double)i * (Math.PI * 2.0 / 3.0);
            t1x[i] = centerX + Math.cos(a1) * radius;
            t1y[i] = centerY + Math.sin(a1) * radius;

            double a2 = baseRad + Math.PI / 3.0 + (double)i * (Math.PI * 2.0 / 3.0);
            t2x[i] = centerX + Math.cos(a2) * radius;
            t2y[i] = centerY + Math.sin(a2) * radius;
        }

        // Solid Center Core fills the interior hexagon so vanilla crosshair CANNOT shine through
        if (this.fillCenter.getEffectiveValue().booleanValue()) {
            double coreR = radius * 0.58;
            Color coreColor = new Color(
                    (int)(drawColor.getRed() * 0.35f),
                    (int)(drawColor.getGreen() * 0.35f),
                    (int)(drawColor.getBlue() * 0.35f),
                    245
            );
            GuiRenderPrimitives.C(centerX - coreR, centerY - coreR, coreR * 2.0, coreR * 2.0, coreColor);
        }

        if (hasOutline) {
            float outlineWidth = lineWidth + 0.9f;
            drawTriangle(t1x, t1y, outlineWidth, outlineColor);
            drawTriangle(t2x, t2y, outlineWidth, outlineColor);
        }

        drawTriangle(t1x, t1y, lineWidth, drawColor);
        drawTriangle(t2x, t2y, lineWidth, drawColor);

        // Center dot
        GuiRenderPrimitives.C(centerX - 0.6, centerY - 0.6, 1.2, 1.2, drawColor);
    }

    private static void drawRotatedArm(double cx, double cy, double x1, double y1, double x2, double y2,
                                       double cos, double sin, float width, Color color, boolean hasOutline, Color outlineColor) {
        double rx1 = cx + (x1 * cos - y1 * sin);
        double ry1 = cy + (x1 * sin + y1 * cos);
        double rx2 = cx + (x2 * cos - y2 * sin);
        double ry2 = cy + (x2 * sin + y2 * cos);

        if (hasOutline) {
            GuiRenderPrimitives.u(rx1, ry1, rx2, ry2, width + 1.0f, outlineColor);
        }
        GuiRenderPrimitives.u(rx1, ry1, rx2, ry2, width, color);
    }

    private static void drawTriangle(double[] xs, double[] ys, float width, Color color) {
        GuiRenderPrimitives.u(xs[0], ys[0], xs[1], ys[1], width, color);
        GuiRenderPrimitives.u(xs[1], ys[1], xs[2], ys[2], width, color);
        GuiRenderPrimitives.u(xs[2], ys[2], xs[0], ys[0], width, color);
    }
}
