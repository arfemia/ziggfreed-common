package com.ziggfreed.common.world.near;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.util.Internal;

/**
 * Who besides an entity itself counts as the builder of its room ({@link ZigRoomCondition}'s {@code BuiltBy}): a rule
 * per kind, filled by the module that can answer it (zc-track fills {@code Pick}: the placer holds a talent), asked
 * with the placer's id and the rule's own parameter. A kind nobody filled counts nobody, so the room then asks for the
 * entity's own blocks alone, as it does with no {@code BuiltBy}.
 */
@Internal
public final class RoomBuilders {

    /** One kind's answer: does this placer count as a builder for the parameter? */
    @FunctionalInterface
    public interface Rule {
        boolean counts(@Nonnull UUID placer, @Nullable String param);
    }

    private static final Map<String, Rule> RULES = new ConcurrentHashMap<>();

    private RoomBuilders() {
    }

    /** Fill (or replace) the rule for {@code kind}, matched without regard to case. */
    public static void register(@Nonnull String kind, @Nonnull Rule rule) {
        RULES.put(kind.toLowerCase(Locale.ROOT), rule);
    }

    /** The rule for {@code kind}, or null when nothing filled it. */
    @Nullable
    public static Rule of(@Nullable String kind) {
        return kind == null ? null : RULES.get(kind.toLowerCase(Locale.ROOT));
    }
}
