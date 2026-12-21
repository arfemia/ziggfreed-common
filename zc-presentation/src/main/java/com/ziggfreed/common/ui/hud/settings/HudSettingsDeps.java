package com.ziggfreed.common.ui.hud.settings;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.owner.OwnerAudience;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a consumer may say about {@link HudSettingsPage} without owning it. The page is the server's
 * HUD layout. What a consumer decides is who may see it, which writes the owner file for everyone, and
 * how the frame is painted. Where Back goes is no seam: the page base ({@code ui/ZigPage}) returns to
 * the page that opened it (the Settings tab, the owner menu).
 *
 * <ul>
 *   <li>{@link PageTheme} - how the frame is painted. Declared here rather than borrowed, because
 *       this module sits BELOW the ones that carry the other page-theme seams and may never import
 *       them; the signature is deliberately identical, so a consumer hands the same lambda to
 *       every one of them.</li>
 *   <li>{@link AdminAudience} - who may see the page. The library's owner audience by default
 *       ({@link #OWNERS}, zc-core's {@code OwnerAudience}: a consumer's own admin rule where one filled
 *       it, else a holder of {@code /zigadmin}'s node), never everyone, and a throwing audience denies:
 *       the failure cost of being wrong is an owner file rewritten by a player.</li>
 * </ul>
 *
 * <p>Immutable; build one at setup and hand the same instance back on every open.
 */
public final class HudSettingsDeps {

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

    /** Who may see the page. Asked per open, about the opening player. */
    @FunctionalInterface
    public interface AdminAudience {

        boolean mayAdminister(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                @Nonnull Player player);
    }

    /** Nobody sees the page. */
    public static final AdminAudience DENY_ALL = (store, ref, player) -> false;

    /** The library's owner audience (zc-core's {@code OwnerAudience}): the default. */
    public static final AdminAudience OWNERS = OwnerAudience::mayAdminister;

    /** Every seam at its default: a plain page the owner audience sees. */
    public static final HudSettingsDeps DEFAULTS = builder().build();

    @Nonnull private final PageTheme theme;
    @Nonnull private final AdminAudience audience;

    private HudSettingsDeps(@Nonnull Builder builder) {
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

    /** May {@code player} see the page? Guarded FAIL-CLOSED: an audience that throws denies. */
    public boolean mayAdministerGuarded(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull Player player) {
        try {
            return audience.mayAdminister(store, ref, player);
        } catch (Throwable t) {
            SafeLog.warn("[hud-settings] the audience seam failed, so the server's HUD layout is withheld: "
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
        public HudSettingsDeps build() {
            return new HudSettingsDeps(this);
        }
    }
}
