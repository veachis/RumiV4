package gg.vape.config;

import gg.vape.Vape;
import gg.vape.config.Profile;
import gg.vape.config.PublicProfileSettings;
import gg.vape.utils.StringUtils;
import gg.vape.value.StringValue;
import java.util.UUID;

public class PublicProfileSelectedProfileStringValue
extends StringValue {
    final PublicProfileSettings settings;
    private static final String MISSING_ONLINE_UUID_SUFFIX = " has no online uuid";


    @Override
    public String getValue() {
        return this.getActiveProfileId();
    }

    @Override
    public void setValue(String value) {
        this.setSelectedProfile(value);
    }

    public String getActiveProfileId() {
        if (Vape.INSTANCE.getProfilesManager() == null) {
            return "";
        }
        Profile activeProfile = Vape.INSTANCE.getProfilesManager().getActiveProfileOrNull();
        if (activeProfile == null) {
            return "";
        }
        UUID onlineId = activeProfile.getOnlineId();
        if (onlineId != null) {
            return onlineId.toString();
        }
        if (activeProfile.getLocalId() != null) {
            return activeProfile.getLocalId().toString();
        }
        return activeProfile.getName() != null ? activeProfile.getName() : "";
    }

    public PublicProfileSelectedProfileStringValue(PublicProfileSettings settings, Object owner, String name, String defaultValue) {
        super(owner, name, defaultValue);
        this.settings = settings;
    }

    public void setSelectedProfile(String profileIdentifier) {
        super.setValue(profileIdentifier);
        if (profileIdentifier == null || profileIdentifier.isEmpty() || Vape.INSTANCE.getProfilesManager() == null) {
            return;
        }
        boolean isUuid = StringUtils.n(profileIdentifier);
        if (isUuid) {
            UUID uuid = UUID.fromString(profileIdentifier);
            Profile profile = Vape.INSTANCE.getProfilesManager().getProfileByOnlineId(uuid);
            if (profile == null) {
                profile = Vape.INSTANCE.getProfilesManager().getProfileByLocalId(uuid);
            }
            if (profile != null) {
                PublicProfileSettings.setSelectedProfile(this.settings, profile);
            }
        } else {
            Profile profile = Vape.INSTANCE.getProfilesManager().getProfileByName(profileIdentifier);
            if (profile != null) {
                PublicProfileSettings.setSelectedProfile(this.settings, profile);
            }
        }
    }
}
