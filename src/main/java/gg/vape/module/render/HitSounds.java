package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPlaySoundAtEntity;
import gg.vape.event.impl.EventPostAttack;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.unmap.ModeSelection;
import gg.vape.value.BooleanValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.Minecraft;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.LineListener;

/**
 * Ported 1:1 from LarpClient HitSoundsModule:
 * Plays the exact 18 LarpClient hit audio files (/assets/larp/sounds/hit/*.wav decoded from LarpClient's .ogg assets)
 * plus the 10 vanilla combat/event sounds with real-time pitch resampling, volume boost (0-200%), Second Sound layering,
 * and vanilla hit sound muting.
 */
public class HitSounds extends Mod {
    private static final String[] RANDOM_POOL = new String[]{
            "Attack Crit", "Attack Strong", "Attack Weak", "Attack Sweep", "Attack Knockback",
            "Orb Pickup", "Level Up", "Totem Use", "Anvil Land", "Bell",
            "Anime", "Blade Ball", "Chink", "Click", "Copper Bell",
            "Crystal", "Glass 1", "Glass 2", "Metal Bat", "Neverlose",
            "Punch", "Slice", "Tap", "Water", "Rust Headshot"
    };

    private final ModeSelection secondNoneOpt = new ModeSelection("None");
    private final ModeSelection critOpt = new ModeSelection("Attack Crit");
    private final ModeSelection strongOpt = new ModeSelection("Attack Strong");
    private final ModeSelection weakOpt = new ModeSelection("Attack Weak");
    private final ModeSelection sweepOpt = new ModeSelection("Attack Sweep");
    private final ModeSelection knockbackOpt = new ModeSelection("Attack Knockback");
    private final ModeSelection orbOpt = new ModeSelection("Orb Pickup");
    private final ModeSelection levelUpOpt = new ModeSelection("Level Up");
    private final ModeSelection totemOpt = new ModeSelection("Totem Use");
    private final ModeSelection anvilOpt = new ModeSelection("Anvil Land");
    private final ModeSelection bellOpt = new ModeSelection("Bell");
    private final ModeSelection animeOpt = new ModeSelection("Anime");
    private final ModeSelection bladeBallOpt = new ModeSelection("Blade Ball");
    private final ModeSelection chinkOpt = new ModeSelection("Chink");
    private final ModeSelection clickOpt = new ModeSelection("Click");
    private final ModeSelection copperBellOpt = new ModeSelection("Copper Bell");
    private final ModeSelection crystalOpt = new ModeSelection("Crystal");
    private final ModeSelection glass1Opt = new ModeSelection("Glass 1");
    private final ModeSelection glass2Opt = new ModeSelection("Glass 2");
    private final ModeSelection metalBatOpt = new ModeSelection("Metal Bat");
    private final ModeSelection neverloseOpt = new ModeSelection("Neverlose");
    private final ModeSelection punchOpt = new ModeSelection("Punch");
    private final ModeSelection sliceOpt = new ModeSelection("Slice");
    private final ModeSelection tapOpt = new ModeSelection("Tap");
    private final ModeSelection waterOpt = new ModeSelection("Water");
    private final ModeSelection rustHeadshotOpt = new ModeSelection("Rust Headshot");
    private final ModeSelection glassOpt = new ModeSelection("Glass");
    private final ModeSelection roundHitOpt = new ModeSelection("Round Hit");
    private final ModeSelection crispTickOpt = new ModeSelection("Crisp Tick");

    private final ModeValue sound;
    private final NumberValue volume;
    private final NumberValue pitch;
    private final BooleanValue mobSounds;
    private final BooleanValue muteNormal;
    private final NumberValue pitchRandom;
    private final BooleanValue onlyPlayers;
    private final BooleanValue onlyCrit;
    private final BooleanValue randomSound;
    private final ModeValue secondSound;

    private final Random random = new Random();
    private long muteUntilNano = 0L;
    private long lastAttackMs = 0L;

    private static final ExecutorService AUDIO_EXEC = Executors.newCachedThreadPool();
    private static final Map<String, byte[]> PCM_CACHE = new HashMap<String, byte[]>();

    public HitSounds() {
        super("Hit Sounds", -16711936, Category.RENDER, "Play custom LarpClient sounds when you hit targets");

        this.sound = ModeValue.create((Object) this, "Sound", this.neverloseOpt,
                this.critOpt, this.strongOpt, this.weakOpt, this.sweepOpt, this.knockbackOpt,
                this.orbOpt, this.levelUpOpt, this.totemOpt, this.anvilOpt, this.bellOpt,
                this.animeOpt, this.bladeBallOpt, this.chinkOpt, this.clickOpt, this.copperBellOpt,
                this.crystalOpt, this.glass1Opt, this.glass2Opt, this.metalBatOpt, this.neverloseOpt,
                this.punchOpt, this.sliceOpt, this.tapOpt, this.waterOpt, this.rustHeadshotOpt,
                this.glassOpt, this.roundHitOpt, this.crispTickOpt
        );

        this.volume = NumberValue.create(this, "Volume", "#.##", "", 0.0, 1.0, 2.0, 0.05, "Custom hit sound loudness (0.0 to 2.0)");
        this.pitch = NumberValue.create(this, "Pitch", "#.##", "", 0.5, 1.0, 2.0, 0.05, "1 is the original sound; lower is deeper and higher is brighter");
        this.mobSounds = BooleanValue.create(this, "Mob Sounds", true, "Also play hit sounds for mobs and other non-player entities");
        this.muteNormal = BooleanValue.create(this, "Mute normal hit sounds", true, "Mute vanilla attack impacts, critical hits and sweeps locally");
        this.pitchRandom = NumberValue.create(this, "Pitch Random", "#.##", "", 0.0, 0.0, 1.0, 0.05, "Random pitch variation around the chosen pitch");
        this.onlyPlayers = BooleanValue.create(this, "Only Players", false, "Play feedback only for player targets");
        this.onlyCrit = BooleanValue.create(this, "Only Crit", false, "Play feedback only for critical attacks");
        this.randomSound = BooleanValue.create(this, "Random Sound", false, "Choose a random sound on each hit");

        this.secondSound = ModeValue.create((Object) this, "Second Sound", this.secondNoneOpt,
                this.secondNoneOpt,
                this.critOpt, this.strongOpt, this.weakOpt, this.sweepOpt, this.knockbackOpt,
                this.orbOpt, this.levelUpOpt, this.totemOpt, this.anvilOpt, this.bellOpt,
                this.animeOpt, this.bladeBallOpt, this.chinkOpt, this.clickOpt, this.copperBellOpt,
                this.crystalOpt, this.glass1Opt, this.glass2Opt, this.metalBatOpt, this.neverloseOpt,
                this.punchOpt, this.sliceOpt, this.tapOpt, this.waterOpt, this.rustHeadshotOpt,
                this.glassOpt, this.roundHitOpt, this.crispTickOpt
        );

        this.addValue(
                this.sound,
                this.volume,
                this.pitch,
                this.mobSounds,
                this.muteNormal,
                this.pitchRandom,
                this.onlyPlayers,
                this.onlyCrit,
                this.randomSound,
                this.secondSound
        );
    }

    /** Maps LarpClient sound option name to its embedded WAV filename (or null if vanilla). */
    private static String resolveLarpWavFile(String option) {
        switch (option) {
            case "Anime": return "clarity_anime.wav";
            case "Blade Ball": return "clarity_bladeball.wav";
            case "Chink": return "clarity_chink.wav";
            case "Click": return "clarity_click.wav";
            case "Copper Bell": return "clarity_copperbell.wav";
            case "Crystal": return "clarity_crystal.wav";
            case "Glass 1": return "clarity_glass1.wav";
            case "Glass 2": return "clarity_glass2.wav";
            case "Metal Bat": return "clarity_metalbat.wav";
            case "Neverlose": return "clarity_neverlose.wav";
            case "Punch": return "clarity_punch.wav";
            case "Slice": return "clarity_slice.wav";
            case "Tap": return "clarity_tap.wav";
            case "Water": return "clarity_water.wav";
            case "Rust Headshot": return "impact.wav";
            case "Glass": return "glass.wav";
            case "Round Hit": return "round_hit.wav";
            case "Crisp Tick": return "crisp_tick.wav";
            default: return null;
        }
    }

    /** Maps vanilla sound option name to 1.8.9 sound event name. */
    private static String resolveVanillaSound(String option) {
        switch (option) {
            case "Attack Crit": return "random.successful_hit";
            case "Attack Strong": return "game.player.hurt";
            case "Attack Weak": return "random.bowhit";
            case "Attack Sweep": return "mob.irongolem.throw";
            case "Attack Knockback": return "mob.zombie.metal";
            case "Orb Pickup": return "random.orb";
            case "Level Up": return "random.levelup";
            case "Totem Use": return "random.explode";
            case "Anvil Land": return "random.anvil_land";
            case "Bell": return "note.pling";
            default: return "random.orb";
        }
    }

    /** Load raw 44.1kHz 16-bit mono little-endian PCM payload (stripping 44-byte WAV header). */
    private static synchronized byte[] loadWavPcm(String wavFile) {
        if (PCM_CACHE.containsKey(wavFile)) {
            return PCM_CACHE.get(wavFile);
        }
        String relPath = "assets/larp/sounds/hit/" + wavFile;
        byte[] raw = null;
        try {
            InputStream in = HitSounds.class.getResourceAsStream("/" + relPath);
            if (in != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int r;
                while ((r = in.read(buf)) != -1) bos.write(buf, 0, r);
                in.close();
                raw = bos.toByteArray();
            }
        } catch (Throwable ignored) {}
        if (raw == null || raw.length <= 44) {
            try {
                raw = Vape.readResource(relPath);
            } catch (Throwable ignored) {}
        }
        if (raw == null || raw.length <= 44) {
            PCM_CACHE.put(wavFile, null);
            return null;
        }
        // Locate 'data' chunk or strip 44-byte standard RIFF header
        int dataOffset = 44;
        for (int i = 12; i + 8 < Math.min(raw.length, 256); i++) {
            if (raw[i] == 'd' && raw[i + 1] == 'a' && raw[i + 2] == 't' && raw[i + 3] == 'a') {
                dataOffset = i + 8;
                break;
            }
        }
        byte[] pcm = Arrays.copyOfRange(raw, dataOffset, raw.length);
        PCM_CACHE.put(wavFile, pcm);
        return pcm;
    }

    /** Resample 16-bit mono PCM for pitch shift and volume boost (0.0 .. 2.0). */
    private static byte[] transformPcm(byte[] srcPcm, float pitch, float volume) {
        int srcSamples = srcPcm.length / 2;
        if (srcSamples <= 0) return srcPcm;
        float clampedPitch = Math.max(0.5f, Math.min(2.0f, pitch));
        int dstSamples = Math.max(1, Math.round(srcSamples / clampedPitch));
        byte[] out = new byte[dstSamples * 2];
        float gain = Math.max(0.0f, Math.min(2.5f, volume));

        for (int i = 0; i < dstSamples; i++) {
            double srcPos = i * clampedPitch;
            int i0 = Math.min(srcSamples - 1, (int) srcPos);
            int i1 = Math.min(srcSamples - 1, i0 + 1);
            double frac = srcPos - i0;
            short s0 = (short) (((srcPcm[i0 * 2 + 1] & 0xFF) << 8) | (srcPcm[i0 * 2] & 0xFF));
            short s1 = (short) (((srcPcm[i1 * 2 + 1] & 0xFF) << 8) | (srcPcm[i1 * 2] & 0xFF));
            double interp = (s0 * (1.0 - frac) + s1 * frac) * gain;
            int val = (int) Math.round(Math.max(-32768.0, Math.min(32767.0, interp)));
            out[i * 2] = (byte) (val & 0xFF);
            out[i * 2 + 1] = (byte) ((val >> 8) & 0xFF);
        }
        return out;
    }

    private void playSoundOption(final String optionName) {
        final float vol = this.volume.getValue().floatValue();
        if (vol <= 0.001f) return;

        double basePitch = this.pitch.getValue();
        double randRange = this.pitchRandom.getValue();
        double offset = (this.random.nextDouble() * 2.0 - 1.0) * randRange;
        final float finalPitch = (float) Math.max(0.5, Math.min(2.0, basePitch + offset));

        final String wavFile = resolveLarpWavFile(optionName);
        if (wavFile != null) {
            AUDIO_EXEC.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        byte[] basePcm = loadWavPcm(wavFile);
                        if (basePcm == null) return;
                        byte[] finalPcm = transformPcm(basePcm, finalPitch, Math.min(2.0f, vol));
                        AudioFormat format = new AudioFormat(44100.0f, 16, 1, true, false);
                        final Clip clip = AudioSystem.getClip();
                        clip.addLineListener(new LineListener() {
                            @Override
                            public void update(LineEvent event) {
                                if (event.getType() == LineEvent.Type.STOP) {
                                    clip.close();
                                }
                            }
                        });
                        clip.open(format, finalPcm, 0, finalPcm.length);
                        if (vol < 1.0f && clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                            FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                            float dB = (float) (Math.log10(Math.max(0.01f, vol)) * 20.0);
                            gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), dB)));
                        }
                        clip.start();
                    } catch (Throwable ignored) {}
                }
            });
            return;
        }

        // Vanilla sound event playback
        final String mcSound = resolveVanillaSound(optionName);
        EntityPlayerSP localPlayer = Minecraft.thePlayer();
        if (!localPlayer.isNull()) {
            try {
                EntityPlayerSP.vapeInstance.getMappings().CC.X.invokeVoid(localPlayer.getObject(), mcSound, vol, finalPitch);
            } catch (Throwable ignored) {}
        }
    }

    @EventHandler
    public void onPostAttack(EventPostAttack event) {
        Entity target = event.getTarget();
        if (target == null || target.isNull()) return;

        EntityPlayerSP localPlayer = Minecraft.thePlayer();
        if (localPlayer.isNull() || target.equals(localPlayer)) return;

        boolean isPlayer = target.isPlayer();
        if (this.onlyPlayers.getValue() && !isPlayer) return;
        if (!isPlayer && !this.mobSounds.getValue()) return;

        if (this.onlyCrit.getValue()) {
            if (localPlayer.getMotionY() >= 0.0 || localPlayer.onGround()) return;
        }

        long nowMs = System.currentTimeMillis();
        if (nowMs - this.lastAttackMs < 35L) return;
        this.lastAttackMs = nowMs;

        this.muteUntilNano = System.nanoTime() + 800000000L;

        String chosen = this.randomSound.getValue()
                ? RANDOM_POOL[this.random.nextInt(RANDOM_POOL.length)]
                : this.sound.getValue().getName();
        this.playSoundOption(chosen);

        String second = this.secondSound.getValue().getName();
        if (!"None".equals(second)) {
            this.playSoundOption(second);
        }
    }

    @EventHandler
    public void onPlaySound(EventPlaySoundAtEntity event) {
        if (!this.muteNormal.getValue()) return;
        if (System.nanoTime() > this.muteUntilNano) return;
        String name = event.getName();
        if (name == null) return;
        String lower = name.toLowerCase();
        if (lower.contains("player.attack") || lower.contains("player.hurt") || lower.contains("game.player.hurt")
                || lower.contains("successful_hit") || lower.contains("crit")) {
            event.setCancelled(true);
        }
    }
}
