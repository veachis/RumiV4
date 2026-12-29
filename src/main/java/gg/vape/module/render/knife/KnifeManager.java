package gg.vape.module.render.knife;

import java.util.HashMap;
import java.util.Map;

public class KnifeManager {
    public static final KnifeManager INSTANCE = new KnifeManager();

    private final Map<String, BedrockKnifeModel> models = new HashMap<>();

    private KnifeManager() {
        // Karambits
        this.register("Karambit", "/assets/vape/knives/geo_models/karambit_geo.json", "/assets/vape/knives/textures/karambit_uv.png");
        this.register("Karambit Obsidian", "/assets/vape/knives/geo_models/karambit_geo.json", "/assets/vape/knives/textures/karobsidian_uv.png");

        // Butterfly knives
        this.register("Butterfly", "/assets/vape/knives/geo_models/butterfly_geo.json", "/assets/vape/knives/textures/butterfly_uv.png");
        this.register("Butterfly Emerald", "/assets/vape/knives/geo_models/butterfly_geo.json", "/assets/vape/knives/textures/buemerald_uv.png");
        this.register("Butterfly Snowfall", "/assets/vape/knives/geo_models/butterfly_geo.json", "/assets/vape/knives/textures/busnowfall_uv.png");

        // M9 Bayonets
        this.register("M9 Bayonet", "/assets/vape/knives/geo_models/m9_geo.json", "/assets/vape/knives/textures/m9_uv.png");
        this.register("M9 Sapphire", "/assets/vape/knives/geo_models/m9_geo.json", "/assets/vape/knives/textures/m9sapphire_uv.png");
        this.register("M9 Autotronic", "/assets/vape/knives/geo_models/m9_geo.json", "/assets/vape/knives/textures/m9auto_uv.png");
        this.register("M9 Emerald", "/assets/vape/knives/geo_models/m9_geo.json", "/assets/vape/knives/textures/m9emerald_uv.png");

        // Classic Bayonets
        this.register("Bayonet", "/assets/vape/knives/geo_models/bayonet_geo.json", "/assets/vape/knives/textures/bayonet_uv.png");
        this.register("Bayonet Autotronic", "/assets/vape/knives/geo_models/bayonet_geo.json", "/assets/vape/knives/textures/bayoauto_uv.png");

        // Stiletto
        this.register("Stiletto", "/assets/vape/knives/geo_models/stiletto_geo.json", "/assets/vape/knives/textures/stiletto_uv.png");
        this.register("Stiletto Tiger Tooth", "/assets/vape/knives/geo_models/stiletto_geo.json", "/assets/vape/knives/textures/stilettott_uv.png");
        this.register("Stiletto Sapphire", "/assets/vape/knives/geo_models/stiletto_geo.json", "/assets/vape/knives/textures/stilettosapphire_uv.png");

        // Talon & Skeleton
        this.register("Talon", "/assets/vape/knives/geo_models/talon_geo.json", "/assets/vape/knives/textures/talon_uv.png");
        this.register("Skeleton", "/assets/vape/knives/geo_models/skeleton_geo.json", "/assets/vape/knives/textures/skeleton_uv.png");
    }

    private void register(String name, String modelPath, String texPath) {
        this.models.put(name, new BedrockKnifeModel(modelPath, texPath));
    }

    public BedrockKnifeModel getModel(String name) {
        return this.models.get(name);
    }

    public boolean hasModel(String name) {
        return this.models.containsKey(name);
    }
}
