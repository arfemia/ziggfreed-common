package com.ziggfreed.common.objectives.look;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.look.ZigLookComponent;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorContributions;

/**
 * The look reading, contributed to every vocabulary on the server: {@value #WORN}, whose {@code Param} names a look
 * (its id, any case), reads 1 while the subject player wears that look and it is on offer ({@link LookConfig#shown}),
 * else 0. It is what DRAWS a look: a held effect gated on it is on while the look is worn and off the beat after it is
 * taken off, switched off or revoked, and any other gate (a dialogue line, a shop offer) can ask it too.
 *
 * <p>It reads the player's own record ({@link ZigLookComponent}) live, off the subject's entity on its world thread, as
 * the factor context runs, so a record a consumer's database put back needs no hook. Null (fail closed) for a blank
 * {@code Param} or a question with no live subject, or a subject that carries no look record (no player). Every
 * authored condition carries a {@code Min}.
 */
public final class LookFactors {

    public static final String OWNER = "ziggfreedcommon";

    public static final String WORN = "ziggfreedcommon:look_worn";

    private LookFactors() {
    }

    /** Claim the id process-wide. Once, at library setup. */
    public static void contribute() {
        FactorContributions.register(WORN, OWNER, ctx -> worn(recordOf(ctx), ctx.param()));
    }

    @Nullable
    static Double worn(@Nullable ZigLookComponent looks, @Nullable String param) {
        String lookId = param == null || param.isBlank() ? null : param.trim().toLowerCase(Locale.ROOT);
        if (lookId == null || looks == null) {
            return null;
        }
        return lookId.equals(looks.wornLook()) && LookConfig.getInstance().shown(lookId) != null ? 1.0 : 0.0;
    }

    /** The subject's look record, or null when it has no live subject or carries none. The subject's world thread. */
    @Nullable
    private static ZigLookComponent recordOf(@Nonnull FactorContext ctx) {
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> subject = ctx.subject();
        if (!ctx.hasLiveSubject() || store == null || subject == null || ZigLookComponent.TYPE == null) {
            return null;
        }
        return store.getComponent(subject, ZigLookComponent.TYPE);
    }
}
