package dev.n3m0.tfcsablerivers;

import dev.ryanhcode.sable.platform.SableEventPlatform;
import net.neoforged.fml.common.Mod;

@Mod(TfcSableRivers.MOD_ID)
public final class TfcSableRivers {
    public static final String MOD_ID = "tfc_sable_rivers";

    public TfcSableRivers() {
        SableEventPlatform.INSTANCE.onPhysicsTick(RiverCurrentHandler::onPhysicsTick);
    }
}
