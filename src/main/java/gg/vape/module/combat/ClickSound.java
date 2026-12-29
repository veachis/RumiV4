package gg.vape.module.combat;

import gg.vape.Vape;
import gg.vape.config.ClientSettings;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPreTick;
import gg.vape.mapping.mappings.MEntityPlayerSP;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.unmap.ModeOption;
import gg.vape.value.BooleanValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.KeyBinding;
import gg.vape.wrapper.impl.Minecraft;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ClickSound extends Mod {
    public final BooleanValue leftClick;
    public final BooleanValue rightClick;
    public final BooleanValue continuousHold;
    public final NumberValue holdCps;
    public final ModeValue soundProfile;
    public final NumberValue volume;

    private final ModeOption modeOmron = new ModeOption("Omron D2FC");
    private final ModeOption modeRazer = new ModeOption("Razer Optical");
    private final ModeOption modeVanilla = new ModeOption("Vanilla Click");

    private boolean prevLeft = false;
    private boolean prevRight = false;
    private long lastLeftHoldTime = 0L;
    private long lastRightHoldTime = 0L;

    private static final Random random = new Random();
    private static final ExecutorService audioPool = Executors.newFixedThreadPool(2);
    private static byte[] omronPcm = null;
    private static byte[] razerPcm = null;

    public ClickSound() {
        super("ClickSound", -16711936, Category.COMBAT, "Plays authentic, tactile mechanical mouse switch click sounds on left/right clicks and continuous holds.");
        this.leftClick = BooleanValue.create(this, "Left Click", true, "Plays click sound on left mouse click.");
        this.rightClick = BooleanValue.create(this, "Right Click", true, "Plays click sound on right mouse click.");
        this.continuousHold = BooleanValue.create(this, "Continuous Hold", true, "Continuously plays click sounds while holding mouse down.");
        this.holdCps = NumberValue.create(this, "Hold CPS", "#", " cps", 6.0, 12.0, 20.0, 1.0, "Sound repeat rate while holding mouse button.");
        this.soundProfile = ModeValue.create(this, "Sound Type", this.modeOmron, this.modeOmron, this.modeRazer, this.modeVanilla);
        this.volume = NumberValue.create(this, "Volume", "#", "%", 10.0, 80.0, 100.0, 5.0, "Playback audio volume.");

        this.addValue(this.leftClick, this.rightClick, this.continuousHold, this.holdCps, this.soundProfile, this.volume);
    }

    @EventHandler
    public void onTick(EventPreTick event) {
        if (!this.isEnabled()) return;
        if (Minecraft.currentScreen().isNotNull()) {
            this.prevLeft = false;
            this.prevRight = false;
            return;
        }

        KeyBinding attackKey = Minecraft.gameSettings().O();
        KeyBinding useKey = Minecraft.gameSettings().b$src$Lgg_vape_wrapper_impl_KeyBinding_$1yi3362();

        boolean isLeftDown = ClientSettings.isPhysicalKeyDown(attackKey);
        boolean isRightDown = ClientSettings.isPhysicalKeyDown(useKey);
        long now = System.currentTimeMillis();
        long holdInterval = (long) (1000.0 / Math.max(1.0, ((Double) this.holdCps.getValue())));

        // 1. Left Click processing
        if (this.leftClick.getEffectiveValue()) {
            if (isLeftDown && !this.prevLeft) {
                // New physical click down
                this.playClick();
                this.lastLeftHoldTime = now;
            } else if (isLeftDown && this.continuousHold.getEffectiveValue()) {
                // Holding down continuously
                if (now - this.lastLeftHoldTime >= holdInterval) {
                    this.playClick();
                    this.lastLeftHoldTime = now;
                }
            }
        }

        // 2. Right Click processing
        if (this.rightClick.getEffectiveValue()) {
            if (isRightDown && !this.prevRight) {
                // New physical click down
                this.playClick();
                this.lastRightHoldTime = now;
            } else if (isRightDown && this.continuousHold.getEffectiveValue()) {
                // Holding down continuously
                if (now - this.lastRightHoldTime >= holdInterval) {
                    this.playClick();
                    this.lastRightHoldTime = now;
                }
            }
        }

        this.prevLeft = isLeftDown;
        this.prevRight = isRightDown;
    }

    public void playClick() {
        String profile = this.soundProfile.getValue().getName();
        float vol = ((Double) this.volume.getValue()).floatValue() / 100.0f;

        if ("Vanilla Click".equals(profile)) {
            playVanillaSound(vol);
        } else if ("Razer Optical".equals(profile)) {
            playSynthesizedSound(ensureRazerPcm(), vol);
        } else {
            playSynthesizedSound(ensureOmronPcm(), vol);
        }
    }

    private static void playVanillaSound(float vol) {
        audioPool.execute(() -> {
            try {
                EntityPlayerSP player = Minecraft.thePlayer();
                if (player != null && player.isNotNull()) {
                    MEntityPlayerSP m = Vape.INSTANCE.getMappings().CC;
                    if (m != null && m.X != null) {
                        float pitch = 0.95f + (random.nextFloat() * 0.25f);
                        m.X.invokeVoid(player.getObject(), "random.click", vol, pitch);
                    }
                }
            } catch (Throwable ignored) {}
        });
    }

    private static void playSynthesizedSound(byte[] pcmData, float volumePercent) {
        if (pcmData == null) return;
        audioPool.execute(() -> {
            try {
                AudioFormat format = new AudioFormat(44100.0f, 16, 1, true, false);
                Clip clip = AudioSystem.getClip();
                clip.open(format, pcmData, 0, pcmData.length);
                if (clip.isControlSupported(javax.sound.sampled.FloatControl.Type.MASTER_GAIN)) {
                    javax.sound.sampled.FloatControl gain = (javax.sound.sampled.FloatControl) clip.getControl(javax.sound.sampled.FloatControl.Type.MASTER_GAIN);
                    float dB = (float) (Math.log10(Math.max(0.01f, volumePercent)) * 20.0);
                    gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), dB)));
                }
                clip.start();
            } catch (Throwable ignored) {}
        });
    }

    private static synchronized byte[] ensureOmronPcm() {
        if (omronPcm != null) return omronPcm;
        // High fidelity Omron D2FC-F-7N mechanical switch waveform
        // 44.1 kHz, 16-bit mono PCM, 15ms duration
        int sampleRate = 44100;
        int durationMs = 15;
        int numSamples = sampleRate * durationMs / 1000;
        byte[] buffer = new byte[numSamples * 2];

        for (int i = 0; i < numSamples; i++) {
            double t = (double) i / sampleRate;
            // 1. Initial crisp transient snap (3100 Hz, fast decay)
            double snap = Math.sin(2.0 * Math.PI * 3100.0 * t) * Math.exp(-t * 900.0);
            // 2. Metallic leaf spring resonance (1650 Hz)
            double spring = Math.sin(2.0 * Math.PI * 1650.0 * t) * Math.exp(-t * 450.0) * 0.55;
            // 3. Switch housing bottom-out acoustic thud (320 Hz)
            double thud = Math.sin(2.0 * Math.PI * 320.0 * t) * Math.exp(-t * 300.0) * 0.35;

            double sample = (snap * 0.65 + spring + thud) * 0.85;
            short val = (short) (Math.max(-1.0, Math.min(1.0, sample)) * 28000.0);
            buffer[i * 2] = (byte) (val & 0xFF);
            buffer[i * 2 + 1] = (byte) ((val >> 8) & 0xFF);
        }
        omronPcm = buffer;
        return omronPcm;
    }

    private static synchronized byte[] ensureRazerPcm() {
        if (razerPcm != null) return razerPcm;
        // Razer optical switch waveform: higher pitched, snappy click
        int sampleRate = 44100;
        int durationMs = 12;
        int numSamples = sampleRate * durationMs / 1000;
        byte[] buffer = new byte[numSamples * 2];

        for (int i = 0; i < numSamples; i++) {
            double t = (double) i / sampleRate;
            double snap = Math.sin(2.0 * Math.PI * 3800.0 * t) * Math.exp(-t * 1100.0);
            double resonance = Math.sin(2.0 * Math.PI * 2200.0 * t) * Math.exp(-t * 600.0) * 0.45;
            double sample = (snap * 0.75 + resonance) * 0.90;
            short val = (short) (Math.max(-1.0, Math.min(1.0, sample)) * 29000.0);
            buffer[i * 2] = (byte) (val & 0xFF);
            buffer[i * 2 + 1] = (byte) ((val >> 8) & 0xFF);
        }
        razerPcm = buffer;
        return razerPcm;
    }
}

