package com.ziggfreed.common.objectives.title.page;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;

/**
 * What a consumer may say about the title picker without owning it: how the frame is painted. The page itself is
 * every player's, and its Back is zc's own ({@code ZigPage}), so no consumer routes it. Immutable; build one at setup.
 */
public final class TitlePickerDeps {

    /** How the page's template reaches the screen; the signature every page-theme seam in the family shares. */
    @FunctionalInterface
    public interface PageTheme {

        void appendThemed(@Nonnull UICommandBuilder cmd, @Nonnull String template,
                @Nonnull String... frameSelectors);
    }

    /** Append the template and paint nothing: the look a bare server gets. */
    public static final PageTheme PLAIN_THEME = (cmd, template, frameSelectors) -> cmd.append(template);

    /** Every seam at its default: a plain picker. */
    public static final TitlePickerDeps DEFAULTS = builder().build();

    @Nonnull private final PageTheme theme;

    private TitlePickerDeps(@Nonnull Builder builder) {
        this.theme = builder.theme;
    }

    @Nonnull
    public static Builder builder() {
        return new Builder();
    }

    @Nonnull
    public PageTheme theme() {
        return theme;
    }

    /** Every knob defaults to the library's own answer; null restores it. */
    public static final class Builder {

        @Nonnull private PageTheme theme = PLAIN_THEME;

        private Builder() {
        }

        @Nonnull
        public Builder theme(@Nullable PageTheme value) {
            this.theme = value != null ? value : PLAIN_THEME;
            return this;
        }

        @Nonnull
        public TitlePickerDeps build() {
            return new TitlePickerDeps(this);
        }
    }
}
