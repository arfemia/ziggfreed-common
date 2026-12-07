package com.ziggfreed.common.world.gather;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonValue;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.BreakBlockInteraction;
import com.ziggfreed.common.interaction.ChainWalk;
import com.ziggfreed.common.interaction.ChainWalker;

/**
 * The tool ids a held item's own block hits name: the {@code Tool} of each {@code BreakBlock} interaction its chains
 * reach (a pickaxe's {@code Pickaxe}, shears' {@code Shears}). That id, never what is held, is the key the engine picks
 * a block's tool drop by ({@code BlockHarvestUtils.damageSingleBlock} reads {@code Gathering.Tools} at the hit's tool
 * id), and a hit naming none ({@code Block_Break}, {@code Block_Break_Adventure}) gets no tool drop. Read once per item
 * through {@link ChainWalker} (the item's interactions, which the engine has already merged with the unarmed defaults,
 * and every root its {@code InteractionVars} name, since a walk with no entity takes a {@code Replace}'s default) and kept
 * while that item asset stands (a reload makes a new one). Null when a chain cannot be read whole (an unknown root, an
 * aborted, cyclic or capped walk): then a caller holds as if any tool could be named.
 */
final class BreakTools {

    /** Per item id: the item asset read and what it names (null: cannot tell). */
    private record Read(@Nonnull Item item, @Nullable Set<String> tools) {
    }

    private static final Map<String, Read> BY_ITEM = new ConcurrentHashMap<>();

    /** A weapon's whole combo is walked once per item, so the node cap sits above the walker's default. */
    private static final int MAX_NODES = 4096;

    private BreakTools() {
    }

    /** The tool ids {@code item}'s block hits name, or null when that cannot be read. World thread. */
    @Nullable
    static Set<String> named(@Nonnull Item item) {
        String id = item.getId();
        if (id == null) {
            return null;
        }
        Read known = BY_ITEM.get(id);
        if (known == null || known.item() != item) {
            known = new Read(item, read(item));
            BY_ITEM.put(id, known);
        }
        return known.tools();
    }

    @Nullable
    private static Set<String> read(@Nonnull Item item) {
        try {
            Map<String, InteractionType> roots = new LinkedHashMap<>();
            Map<InteractionType, String> interactions = item.getInteractions();
            if (interactions != null) {
                interactions.forEach((type, root) -> {
                    if (type != null && root != null) {
                        roots.putIfAbsent(root, type);
                    }
                });
            }
            Map<String, String> vars = item.getInteractionVars();
            if (vars != null) {
                for (String root : vars.values()) {
                    if (root != null) {
                        roots.putIfAbsent(root, InteractionType.Primary);
                    }
                }
            }
            Set<String> tools = new HashSet<>();
            for (Map.Entry<String, InteractionType> root : roots.entrySet()) {
                ChainWalk walk = ChainWalker.walk(root.getKey(), root.getValue(), ChainWalker.DEFAULT_MAX_DEPTH,
                        MAX_NODES);
                if (!walk.rootResolved() || walk.aborted() || walk.cycleDetected() || walk.depthExceeded()
                        || walk.nodeLimitExceeded()) {
                    return null;
                }
                for (BreakBlockInteraction hit : walk.nodesOfType(BreakBlockInteraction.class)) {
                    String tool = toolOf(hit);
                    if (tool != null) {
                        tools.add(tool);
                    }
                }
            }
            return Set.copyOf(tools);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The hit's {@code Tool} as its own codec writes it (the field has no reader of its own), or null. */
    @Nullable
    private static String toolOf(@Nonnull BreakBlockInteraction hit) {
        BsonValue written = BreakBlockInteraction.CODEC.encode(hit, new ExtraInfo());
        if (written == null || !written.isDocument()) {
            return null;
        }
        BsonValue tool = written.asDocument().get("Tool");
        return tool != null && tool.isString() ? tool.asString().getValue() : null;
    }
}
