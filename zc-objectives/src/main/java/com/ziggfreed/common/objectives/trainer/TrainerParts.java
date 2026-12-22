package com.ziggfreed.common.objectives.trainer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAsset;
import com.ziggfreed.common.ui.kit.DetailBindings;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailCardPainter;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.DetailPainter;
import com.ziggfreed.common.ui.kit.DetailToggle;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.page.PagePart;
import com.ziggfreed.common.ui.page.PageParts;
import com.ziggfreed.common.ui.page.PageSection;
import com.ziggfreed.common.ui.page.PartCanvas;

/**
 * The trainer page's parts on the page kit ({@code PageParts.of("Trainer")}): each kind of offer is one part, the
 * group a trainer block's {@code Sections} writes for it, and the {@link TrainerSource} that says what it lists. The
 * library registers {@link #FEATS}, {@link #LEARN}, {@link #QUESTS} and {@link #SERVICES} ({@link #registerBuiltIns});
 * a mod adds a kind of its own with {@link #register}, a part made by {@link #part} and its source, from its setup before any
 * placement decodes. There is never a list of kinds to edit.
 *
 * <p>The page groups every part's entries by the track each names into one tile per skill, and paints the picked
 * skill's entries part by part into its cards list: a part made by {@link #part} draws the library's way, its heading
 * (when the skill holds more than one part) and one kit card per entry ({@code DetailCardPainter}), in
 * {@code Pages/ZigTrainerSection.ui}, each card's button pressing its own entry.
 */
public final class TrainerParts {

    /** The trainer page's name on the part registry (the trainer block's {@code Sections} read against it). */
    public static final String PAGE = NpcPlacementAsset.Trainer.PAGE;

    /** The template a part made by {@link #part} appends into the page's cards list. */
    public static final String TEMPLATE = "Pages/ZigTrainerSection.ui";

    /** The achievements about each track it teaches ({@link FeatOffers}). */
    public static final String FEATS = "Feats";

    /** The picks this trainer teaches. */
    public static final String LEARN = "Learn";

    /** The quests this character gives. */
    public static final String QUESTS = "Quests";

    /** A respec of each track it teaches, then its trainer services ({@link TrainerServices}). */
    public static final String SERVICES = "Services";

    /** The event a card's button carries, with its part's name and its entry's id. */
    static final String PRESS = "press";

    /** A card's blocks show no selectable line and no toggle. */
    static final DetailBindings NO_BINDINGS = new DetailBindings() {
        @Override
        public EventData line(DetailBlock b, DetailLine l) {
            return null;
        }

        @Override
        public EventData toggle(DetailToggle t) {
            return null;
        }
    };

    private static final Map<String, TrainerSource> SOURCES = new ConcurrentHashMap<>();

    private TrainerParts() {
    }

    /** A part named {@code name} with no knobs of its own, drawn the library's way. */
    @Nonnull
    public static PagePart<TrainerPartAsset, TrainerSection> part(@Nonnull String name,
            @Nonnull String documentation) {
        return part(name, TrainerPartAsset.CODEC, documentation);
    }

    /**
     * A part named {@code name} whose group {@code codec} reads (its source finds it on the {@code Sections} entry it
     * is handed), drawn the library's way. The name is a codec key, so it starts upper-case.
     */
    @Nonnull
    public static <A> PagePart<A, TrainerSection> part(@Nonnull String name, @Nonnull Codec<A> codec,
            @Nonnull String documentation) {
        return PagePart.named(name, codec).documentation(documentation)
                .paints(TrainerSection.class, TEMPLATE, TrainerParts::paint);
    }

    /**
     * Add {@code part} to the trainer page, listing what {@code source} offers. Registering a name again replaces it
     * in place. Call at setup, before any placement decodes.
     */
    public static void register(@Nonnull PagePart<?, TrainerSection> part, @Nonnull TrainerSource source) {
        PageParts.of(PAGE).register(part);
        SOURCES.put(part.name(), source);
    }

    /** The library's four parts, in their order: Feats, Learn, Quests, Services. */
    public static void registerBuiltIns() {
        register(part(FEATS, "The achievements about each track this trainer teaches: every one whose Listing.Tags "
                + "holds track:<track id>, with Collect once it is earned."), FeatOffers::offers);
        register(part(LEARN, "What this trainer teaches: every pick whose Where names this placement, with the "
                + "level it opens at and what it costs."), LearnOffers::offers);
        register(part(QUESTS, "The quests this character gives, each opening its quest list on that quest."),
                QuestOffers::offers);
        register(part(SERVICES, "A respec of each track this trainer teaches, then its next prestige, the picks a "
                + "prestige put aside and its suggested build where each can do something, and the services other "
                + "mods add."), ServiceOffers::offers);
    }

    /** The source registered with the part {@code name}, or null. */
    @Nullable
    static TrainerSource source(@Nonnull String name) {
        return SOURCES.get(name);
    }

    /** The part registered as {@code name}, or null. */
    @Nullable
    static PagePart<?, ?> named(@Nonnull String name) {
        return PageParts.of(PAGE).part(name);
    }

    /** One part a trainer's page draws, and the {@code Sections} entry that placed it (null when none did). */
    record Placed(@Nonnull PagePart<?, ?> part, @Nullable PageSection entry) {
    }

    /**
     * The parts {@code trainer}'s page draws, in order: each part its {@code Sections} writes, once (the first place
     * it is written), an entry naming no registered part passed over; with no {@code Sections}, every registered
     * part in registration order.
     */
    @Nonnull
    static List<Placed> placed(@Nonnull NpcPlacementAsset.Trainer trainer) {
        PageParts parts = PageParts.of(PAGE);
        List<Placed> out = new ArrayList<>();
        List<PageSection> written = trainer.sections();
        if (written == null) {
            for (PagePart<?, ?> part : parts.parts()) {
                out.add(new Placed(part, null));
            }
            return out;
        }
        Set<String> seen = new HashSet<>();
        for (PageSection entry : written) {
            String name = entry.part();
            PagePart<?, ?> part = name == null ? null : parts.part(name);
            if (part != null && seen.add(name)) {
                out.add(new Placed(part, entry));
            }
        }
        return out;
    }

    /**
     * Paint {@code section} into its template: its heading when the skill holds more than one part (a kit block with no
     * lines: the kit's section header), then one kit card per entry, each card's button pressing that entry.
     */
    static void paint(@Nonnull PartCanvas canvas, @Nonnull TrainerSection section) {
        if (section.headed()) {
            DetailPainter.blocks(canvas.cmd(), canvas.events(), canvas.at("#Head"),
                    List.of(new DetailBlock(section.part().name(), section.label(), null, List.of())), NO_BINDINGS);
        }
        List<DetailView> cards = new ArrayList<>(section.entries().size());
        for (TrainerEntry entry : section.entries()) {
            cards.add(section.view(entry));
        }
        String part = section.part().name();
        DetailCardPainter.paint(canvas.cmd(), canvas.events(), canvas.at("#List"), cards,
                i -> EventData.of("Action", PRESS).append("Part", part).append("Row", section.entries().get(i).id()),
                NO_BINDINGS, canvas.viewer());
    }
}
