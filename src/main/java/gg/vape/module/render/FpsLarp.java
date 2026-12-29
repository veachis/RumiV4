package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPostTick;
import gg.vape.event.impl.EventPrePlayerTick;
import gg.vape.event.impl.EventPreRenderTick;
import gg.vape.event.impl.EventPreTick;
import gg.vape.event.impl.EventRender2D;
import gg.vape.event.impl.EventRender3D;
import gg.vape.mapping.MappedClasses;
import gg.vape.mapping.MappingField;
import gg.vape.mapping.mappings.MMinecraft;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.utils.TimerUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Minecraft;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Random;

public class FpsLarp extends Mod {
    private final NumberValue minFps;
    private final NumberValue maxFps;
    private final NumberValue updateInterval;
    private final BooleanValue fluctuate;

    private final TimerUtil timer = new TimerUtil();
    private final Random random = new Random();
    private volatile int currentFakeFps = 450;
    private volatile double targetFps = 450.0;
    private volatile boolean workerRunning = false;
    private Thread workerThread;

    private static Field mmFieldA;
    private static Field mcDebugFpsField;
    private static Field mcFpsCounterField;
    private static Field mcDebugStringField;
    private static boolean fieldsResolved = false;

    static {
        try {
            mmFieldA = MMinecraft.class.getDeclaredField("A");
            mmFieldA.setAccessible(true);
        } catch (Throwable ignored) {
        }
    }

    public FpsLarp() {
        super("FpsLarp", -16711936, Category.RENDER, "Fakes and fluctuates your displayed FPS in F3, Lunar HUD, and Vape HUD");
        this.minFps = NumberValue.create(this, "Min FPS", "#", "", 30.0, 320.0, 2000.0, 10.0, "Minimum fake FPS");
        this.maxFps = NumberValue.create(this, "Max FPS", "#", "", 30.0, 540.0, 2000.0, 10.0, "Maximum fake FPS");
        this.updateInterval = NumberValue.create(this, "Interval", "#", "ms", 50.0, 250.0, 2000.0, 50.0, "How often to fluctuate FPS");
        this.fluctuate = BooleanValue.create(this, "Fluctuate", true, "Dynamically fluctuates FPS to appear natural");

        this.addValue(this.minFps, this.maxFps, this.updateInterval, this.fluctuate);
    }

    public int getCurrentFakeFps() {
        return this.currentFakeFps;
    }

    private static void resolveMcFields(Object mcInstance) {
        if (fieldsResolved || mcInstance == null) {
            return;
        }
        Class<?> mcClass = MappedClasses.uP != null ? MappedClasses.uP : mcInstance.getClass();
        for (String name : new String[]{"debugFPS", "field_71470_ab", "ao"}) {
            try {
                Field f = mcClass.getDeclaredField(name);
                if (f.getType() == Integer.TYPE && Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    mcDebugFpsField = f;
                    break;
                }
            } catch (Throwable ignored) {
            }
        }
        for (String name : new String[]{"fpsCounter", "field_71420_M", "ap"}) {
            try {
                Field f = mcClass.getDeclaredField(name);
                if (f.getType() == Integer.TYPE && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    mcFpsCounterField = f;
                    break;
                }
            } catch (Throwable ignored) {
            }
        }
        for (String name : new String[]{"debug", "field_71426_K", "B"}) {
            try {
                Field f = mcClass.getDeclaredField(name);
                if (f.getType() == String.class && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    mcDebugStringField = f;
                    break;
                }
            } catch (Throwable ignored) {
            }
        }
        if (mcDebugStringField == null) {
            try {
                for (Field f : mcClass.getDeclaredFields()) {
                    if (f.getType() == String.class && !Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        Object val = f.get(mcInstance);
                        if (val instanceof String && ((String)val).contains(" fps (")) {
                            mcDebugStringField = f;
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        fieldsResolved = true;
    }

    private void updateFakeFpsValue() {
        long interval = ((Double)this.updateInterval.getValue()).longValue();
        if (this.timer.hasTimeElapsed(Math.max(30L, interval))) {
            int min = ((Double)this.minFps.getValue()).intValue();
            int max = ((Double)this.maxFps.getValue()).intValue();
            if (min > max) {
                int temp = min;
                min = max;
                max = temp;
            }

            if (this.fluctuate.getEffectiveValue().booleanValue()) {
                int range = Math.max(1, max - min + 1);
                this.targetFps = min + this.random.nextInt(range);
                double delta = this.targetFps - this.currentFakeFps;
                int next = this.currentFakeFps + (int)(delta * 0.45) + (this.random.nextInt(7) - 3);
                if (next < min) next = min;
                if (next > max) next = max;
                this.currentFakeFps = next;
            } else {
                this.currentFakeFps = max;
            }
            this.timer.reset();
        }
    }

    public void applyFakeFps() {
        this.updateFakeFpsValue();
        int fps = this.currentFakeFps;

        try {
            if (mmFieldA != null && Vape.INSTANCE != null && Vape.INSTANCE.getMappings() != null) {
                MappingField mappingField = (MappingField)mmFieldA.get(Vape.INSTANCE.getMappings().U);
                if (mappingField != null) {
                    mappingField.setInt(null, fps);
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            Object mc = Minecraft.i();
            if (mc != null) {
                resolveMcFields(mc);
                if (mcDebugFpsField != null) {
                    mcDebugFpsField.setInt(null, fps);
                }
                if (mcFpsCounterField != null) {
                    mcFpsCounterField.setInt(mc, fps);
                }
                if (mcDebugStringField != null) {
                    Object raw = mcDebugStringField.get(mc);
                    if (raw instanceof String) {
                        String s = (String)raw;
                        int idx = s.indexOf(" fps");
                        if (idx > 0) {
                            mcDebugStringField.set(mc, fps + s.substring(idx));
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onEnable() {
        int min = ((Double)this.minFps.getValue()).intValue();
        int max = ((Double)this.maxFps.getValue()).intValue();
        this.currentFakeFps = (min + max) / 2;
        this.targetFps = this.currentFakeFps;
        this.workerRunning = true;
        this.workerThread = new Thread(() -> {
            while (this.workerRunning && this.isEnabled()) {
                try {
                    this.applyFakeFps();
                    Thread.sleep(10L);
                } catch (Throwable ignored) {
                }
            }
        }, "Vape-FpsLarp-Worker");
        this.workerThread.setDaemon(true);
        this.workerThread.start();
    }

    @Override
    public void onDisable() {
        this.workerRunning = false;
    }

    @EventHandler
    public void onPreTick(EventPreTick event) {
        this.applyFakeFps();
    }

    @EventHandler
    public void onPostTick(EventPostTick event) {
        this.applyFakeFps();
    }

    @EventHandler
    public void onPlayerTick(EventPrePlayerTick event) {
        this.applyFakeFps();
    }

    @EventHandler
    public void onPreRenderTick(EventPreRenderTick event) {
        this.applyFakeFps();
    }

    @EventHandler
    public void onRender2D(EventRender2D event) {
        this.applyFakeFps();
    }

    @EventHandler
    public void onRender3D(EventRender3D event) {
        this.applyFakeFps();
    }
}
