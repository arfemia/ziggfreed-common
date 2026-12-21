package com.ziggfreed.common.npc.placement.admin;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.ziggfreed.common.owner.OwnerAudience;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a consumer may say about {@link NpcPlacementAdminPage} without owning it. Its
 * {@link AdminAudience} defaults to the library's owner audience (zc-core's {@code OwnerAudience}:
 * a consumer's own admin rule where one filled it, else a holder of {@code /zigadmin}'s node), never
 * to everyone: this is an administrative surface that WRITES (it switches placements off and stands
 * new ones up), and the owner menu ({@code /zigadmin}) opens it on a server with no consumer.
 *
 * <ul>
 *   <li>{@link PageTheme} - how the frame is painted. Declared here rather than borrowed, because
 *       this module sits BELOW the ones that carry the other page-theme seams and may never import
 *       them; the signature is deliberately identical, so a consumer hands the same lambda to all
 *       three.</li>
 *   <li>{@link AdminAudience} - who may OPEN the page. Consulted by
 *       {@link NpcPlacementAdminPages#open}; the owner audience by default ({@link #OWNERS}), and a
 *       throwing audience denies (fail-closed, because the failure cost of being wrong is an admin
 *       surface, and a writing one, shown to a player it was never meant for).</li>
 * </ul>
 *
 * <p>Where Back goes is no seam of this page: zc-presentation's {@code ZigPage} gives the page Back to whichever page
 * opened it (the owner menu, a consumer's admin hub), and none when it was opened from the world.
 *
 * <p>Immutable; build one at setup and hand the same instance back on every open.
 */
public final class NpcPlacementAdminDeps {

    /**
     * How the page's root template reaches the screen. A consumer with a theme appends it and
     * retints the frame in one call; the default simply appends it.
     */
    @FunctionalInterface
    public interface PageTheme {

        void appendThemed(@Nonnull UICommandBuilder cmd, @Nonnull String template,
                @Nonnull String... frameSelectors);
    }

    /** Append the template and paint nothing: the look a bare server gets. */
    public static final PageTheme PLAIN_THEME = (cmd, template, frameSelectors) -> cmd.append(template);

    /** Who may open the admin page. Asked per open attempt, about the opening player. */
    @FunctionalInterface
    public interface AdminAudience {

        boolean mayOpen(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                @Nonnull Player player);
    }

    /** Nobody may open the page. */
    public static final AdminAudience DENY_ALL = (store, ref, player) -> false;

    /** The library's owner audience (zc-core's {@code OwnerAudience}): the default. */
    public static final AdminAudience OWNERS = OwnerAudience::mayAdminister;

    /** Every seam at its default: a plain page the owner audience opens. */
    public static final NpcPlacementAdminDeps DEFAULTS = builder().build();

    @Nonnull private final PageTheme theme;
    @Nonnull private final AdminAudience audience;

    private NpcPlacementAdminDeps(@Nonnull Builder builder) {
        this.theme = builder.theme;
        this.audience = builder.audience;
    }

    @Nonnull
    public static Builder builder() {
        return new Builder();
    }

    @Nonnull
    public PageTheme theme() {
        return theme;
    }

    @Nonnull
    public AdminAudience audience() {
        return audience;
    }

    /** May {@code player} open the page? Guarded FAIL-CLOSED: an audience that throws denies. */
    public boolean mayOpenGuarded(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull Player player) {
        try {
            return audience.mayOpen(store, ref, player);
        } catch (Throwable t) {
            SafeLog.warn("[placement-admin] the audience seam failed, so the open is refused: "
                    + t.getMessage());
            return false;
        }
    }

    /** Immutable-by-copy assembly; every knob defaults to the library's own answer. */
    public static final class Builder {

        @Nonnull private PageTheme theme = PLAIN_THEME;
        @Nonnull private AdminAudience audience = OWNERS;

        private Builder() {
        }

        @Nonnull
        public Builder theme(@Nullable PageTheme value) {
            this.theme = value != null ? value : PLAIN_THEME;
            return this;
        }

        @Nonnull
        public Builder audience(@Nullable AdminAudience value) {
            this.audience = value != null ? value : OWNERS;
            return this;
        }

        @Nonnull
        public NpcPlacementAdminDeps build() {
            return new NpcPlacementAdminDeps(this);
        }
    }
}
