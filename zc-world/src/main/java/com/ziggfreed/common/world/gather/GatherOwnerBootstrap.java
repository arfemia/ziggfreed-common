package com.ziggfreed.common.world.gather;

import java.util.List;

import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The gather shapes' and gather rules' owner files as ones an in-game editor may write ({@code gather-shapes.json},
 * {@code gather-rules.json}). Called once from the wiring root's {@code setup()}. Registration only.
 */
@Internal
public final class GatherOwnerBootstrap {

    private GatherOwnerBootstrap() {
    }

    public static void registerOwnerFiles() {
        try {
            // A shape's numbers are factor formulas: each Base is a number field, the weights of its terms (what a
            // talent rank adds) one word list each.
            OwnerFileBindings.register(OwnerLifts.keyedStore(GatherShapeOwnerLayers.BINDING,
                    GatherShapeOwnerLayers::file, GatherShapeConfig.getInstance(), GatherShapeAsset.CODEC,
                    GatherShapeOwnerLayers::reload,
                    List.<OwnerLift>of(OwnerLifts.formulaWeights("CountWeights", "Count"),
                            OwnerLifts.formulaWeights("RadiusWeights", "Shape.Radius"),
                            OwnerLifts.formulaWeights("WearWeights", "Wear"),
                            OwnerLifts.formulaWeights("WaitWeights", "Wait")),
                    List.of("Shape.Radius", "Shape.Keep", "Shape.Regrow", "Shape", "Count", "Wear", "Wait")));
            OwnerFileBindings.register(OwnerLifts.keyedStore(GatherRulesConfig.BINDING, GatherRulesConfig::file,
                    GatherRulesConfig.getInstance(), GatherRulesAsset.CODEC, GatherRulesConfig::reloadOwner,
                    List.<OwnerLift>of(), List.of("TallTree", "Rhythm", "Shaped")));
        } catch (Throwable t) {
            SafeLog.warn("[gather] the gather owner files could not be bound, so their screens write nothing", t);
        }
    }
}
