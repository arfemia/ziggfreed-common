package com.ziggfreed.common.achievement;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.ContentText;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.asset.ContentListingAsset.ChainMembership;
import com.ziggfreed.common.progress.gate.GateSpec;

/**
 * A RESOLVED achievement definition: the shape the engine runs, after any authoring layer has
 * finished inheriting and decoding. Immutable, built through {@link #builder}.
 *
 * <p><b>The criteria are an ordered list for READING, and each criterion's ID is its progress
 * key.</b> Progress is stored under {@code "<achievementId>#<criterionId>"}, so renaming a
 * criterion's id starts that criterion over for every subject, while inserting, removing, or
 * reordering entries never moves anyone's progress. The authored order is what a surface renders.
 *
 * <p><b>Two reward lists, because there are two moments.</b> {@link #autoRewards()} are paid the
 * instant the achievement is earned; {@link #claimRewards()} wait for the subject to collect them.
 * An achievement with no claim rewards therefore settles in one step - there is nothing to come back
 * for - which is what makes {@link AchievementStatus#CLAIMED} reachable without a second interaction.
 *
 * <p>A META achievement has no criteria of its own: it earns itself when every achievement in
 * {@link #metaChildren()} is earned, or, for a GROUPED capstone, when {@link #metaNeeds()} of its
 * counted {@link #metaGroups()} each hold one earned child (every counted group when unauthored),
 * never fewer than {@link #metaAtLeast()}.
 *
 * <p>The knobs are independent rather than bundled into achievement "types": hidden-until-earned,
 * whether the points count toward a total, and whether it is in circulation at all are three
 * separate switches, so a retired one-off (hidden, points that no longer count, still earnable by
 * whoever already qualified) needs no new type constant.
 */
public final class Achievement {

    private final String id;
    private final List<ObjectiveDef> criteria;
    private final List<String> metaChildren;
    private final List<MetaGroup> metaGroups;
    @Nullable private final Integer metaNeeds;
    @Nullable private final Integer metaAtLeast;
    private final List<RewardSpec> autoRewards;
    private final List<RewardSpec> claimRewards;
    private final List<String> tags;
    private final int points;
    private final BooleanSupplier available;
    private final boolean hidden;
    private final boolean requirePrerequisites;
    private final boolean countsTowardTotal;
    private final boolean serverFirst;
    @Nullable private final GateSpec requires;
    private final ContentText text;
    @Nullable private final String icon;
    @Nullable private final String category;
    @Nullable private final String subcategory;
    private final int sortOrder;
    private final List<ChainMembership> chains;
    private final BooleanSupplier featOfStrength;
    @Nullable private final String legacySince;
    @Nullable private final GateSpec grantedBy;
    @Nullable private final Occurrence occurrence;
    private final Map<String, Object> momentArgs;
    @Nullable private final LocalDate claimAddedOn;

    private Achievement(@Nonnull Builder b) {
        this.id = b.id;
        this.criteria = List.copyOf(b.criteria);
        this.metaGroups = List.copyOf(b.metaGroups);
        // A grouped capstone stands on the union of its groups, so the cascade index and every reader
        // of the plain list see each child once; a plain capstone keeps its list as given.
        this.metaChildren = b.metaGroups.isEmpty() ? List.copyOf(b.metaChildren) : unionOf(b.metaGroups);
        this.metaNeeds = b.metaGroups.isEmpty() ? null : b.metaNeeds;
        this.metaAtLeast = b.metaGroups.isEmpty() ? null : b.metaAtLeast;
        this.autoRewards = List.copyOf(b.autoRewards);
        this.claimRewards = List.copyOf(b.claimRewards);
        this.tags = List.copyOf(b.tags);
        this.points = b.points;
        this.available = b.available;
        this.hidden = b.hidden;
        this.requirePrerequisites = b.requirePrerequisites;
        this.countsTowardTotal = b.countsTowardTotal;
        this.serverFirst = b.serverFirst;
        this.requires = b.requires;
        this.text = b.text;
        this.icon = b.icon;
        this.category = b.category;
        this.subcategory = b.subcategory;
        this.sortOrder = b.sortOrder;
        this.chains = List.copyOf(b.chains);
        this.featOfStrength = b.featOfStrength;
        this.legacySince = b.legacySince;
        this.grantedBy = b.grantedBy;
        this.occurrence = b.occurrence;
        this.momentArgs = Map.copyOf(b.momentArgs);
        this.claimAddedOn = b.claimAddedOn;
    }

    /**
     * This achievement with the AUTHORING facts the engine does not run but a shared surface needs:
     * the requirement block one gate answers, the words one text source reads, whether only one
     * subject on the server may ever own it, and the item that illustrates it. Everything else
     * carries over untouched.
     *
     * <p>A copy rather than a setter, and it lives here beside the fields so a leaf added later
     * cannot be silently dropped by a copy written somewhere else.
     */
    @Nonnull
    public Achievement withAuthoring(@Nullable GateSpec requires, @Nullable ContentText text,
            boolean serverFirst, @Nullable String icon) {
        return toBuilder().serverFirst(serverFirst).requires(requires).text(text).icon(icon).build();
    }

    /**
     * This achievement with the LISTING facts a browsing surface reads and the engine deliberately
     * does not run: where it is grouped, how it sorts inside that group, and which tiered ladders it
     * is a rung of. Everything else carries over untouched. A copy beside {@link #withAuthoring} for
     * the same reason that one lives here: a leaf added later cannot be silently dropped by a copy
     * written somewhere else.
     */
    @Nonnull
    public Achievement withListing(@Nullable String category, @Nullable String subcategory,
            int sortOrder, @Nonnull List<ChainMembership> chains) {
        Builder copy = toBuilder().category(category).subcategory(subcategory).sortOrder(sortOrder);
        copy.chains.clear();
        copy.chains.addAll(chains);
        return copy.build();
    }

    /**
     * This achievement standing on {@code children} instead of its own meta children, everything
     * else carried over: a plain capstone needing every child, so any groups it had go. For a fold
     * that works out a capstone's children only once the whole catalogue is folded (a selector over
     * it). A copy beside {@link #withAuthoring}, for the same reason that one lives here.
     */
    @Nonnull
    public Achievement withMetaChildren(@Nonnull List<String> children) {
        Builder copy = toBuilder();
        copy.metaChildren.clear();
        copy.metaChildren.addAll(children);
        copy.metaGroups.clear();
        copy.metaNeeds = null;
        copy.metaAtLeast = null;
        return copy.build();
    }

    /**
     * This achievement counting {@code groups} instead (see {@link MetaGroup}), {@code needs} of them
     * earned (null: every counted group), everything else carried over; its meta children become the
     * groups' union. A copy beside {@link #withAuthoring}, for the same reason that one lives here.
     */
    @Nonnull
    public Achievement withMetaGroups(@Nonnull List<MetaGroup> groups, @Nullable Integer needs) {
        return withMetaGroups(groups, needs, null);
    }

    /**
     * {@link #withMetaGroups(List, Integer)} with a floor: however many groups {@code needs} or the
     * count comes to, never fewer than {@code atLeast} (null: no floor). See {@link #metaAtLeast()}.
     */
    @Nonnull
    public Achievement withMetaGroups(@Nonnull List<MetaGroup> groups, @Nullable Integer needs,
            @Nullable Integer atLeast) {
        Builder copy = toBuilder();
        copy.metaChildren.clear();
        copy.metaGroups.clear();
        copy.metaGroups.addAll(groups);
        copy.metaNeeds = needs;
        copy.metaAtLeast = atLeast;
        return copy.build();
    }

    /**
     * This achievement paying {@code claimRewards} on collect instead, everything else carried over: what the
     * engine asks a collect gate about when a collect pays only the rows added since it was settled, so the gate
     * weighs the room that collect needs rather than rows already paid.
     */
    @Nonnull
    Achievement withClaimRewards(@Nonnull List<RewardSpec> claimRewards) {
        Builder copy = toBuilder();
        copy.claimRewards.clear();
        copy.claimRewards.addAll(claimRewards);
        return copy.build();
    }

    /**
     * A builder already holding every leaf of this one, live readings as the suppliers they are.
     * Every copy above starts here, so a leaf added later is named in ONE place and no copy can keep
     * it while another drops it, or freeze a live reading into a snapshot.
     */
    @Nonnull
    private Builder toBuilder() {
        return builder(id)
                .criteria(criteria)
                .metaChildren(metaChildren)
                .metaGroups(metaGroups)
                .metaNeeds(metaNeeds)
                .metaAtLeast(metaAtLeast)
                .autoRewards(autoRewards)
                .claimRewards(claimRewards)
                .tags(tags)
                .points(points)
                .available(available)
                .hidden(hidden)
                .requirePrerequisites(requirePrerequisites)
                .countsTowardTotal(countsTowardTotal)
                .serverFirst(serverFirst)
                .requires(requires)
                .text(text)
                .icon(icon)
                .category(category)
                .subcategory(subcategory)
                .sortOrder(sortOrder)
                .chains(chains)
                .featOfStrength(featOfStrength)
                .legacySince(legacySince)
                .grantedBy(grantedBy)
                .occurrence(occurrence)
                .momentArgs(momentArgs)
                .claimAddedOn(claimAddedOn);
    }

    @Nonnull
    public String id() {
        return id;
    }

    /** The criteria in authored order. Each criterion's ID is its progress key - see the class javadoc. */
    @Nonnull
    public List<ObjectiveDef> criteria() {
        return criteria;
    }

    /** The criterion at this position, or null when there is none. */
    @Nullable
    public ObjectiveDef criterion(int index) {
        return index < 0 || index >= criteria.size() ? null : criteria.get(index);
    }

    /**
     * The POSITION of the criterion with this id, or {@code -1}. The id is what progress is keyed
     * by; the position is how a rendering surface walks the list, and the first match wins if
     * content repeats one.
     */
    public int indexOf(@Nullable String criterionId) {
        if (criterionId == null) {
            return -1;
        }
        for (int i = 0; i < criteria.size(); i++) {
            if (criteria.get(i).id().equals(criterionId)) {
                return i;
            }
        }
        return -1;
    }

    /** Achievement ids that must all be earned for this one to earn itself. Empty for an ordinary one. */
    @Nonnull
    public List<String> metaChildren() {
        return metaChildren;
    }

    /** Does this achievement earn itself off other achievements rather than off criteria? */
    public boolean isMeta() {
        return !metaChildren.isEmpty();
    }

    /**
     * The groups a GROUPED capstone counts, in order; empty for a capstone that needs every child,
     * and for an ordinary achievement. See {@link MetaGroup}.
     */
    @Nonnull
    public List<MetaGroup> metaGroups() {
        return metaGroups;
    }

    /**
     * How many of {@link #metaGroups()} must each hold an earned child, or null for every group in
     * the count. Null for a plain capstone, which needs every child.
     */
    @Nullable
    public Integer metaNeeds() {
        return metaNeeds;
    }

    /**
     * The floor under what a GROUPED capstone needs: whatever {@link #metaNeeds()} or the count of
     * groups comes to, never fewer than this, or null for no floor. A count that shrinks (fewer
     * groups in it on this server) can then never earn a capstone written to need more. Null for a
     * plain capstone.
     */
    @Nullable
    public Integer metaAtLeast() {
        return metaAtLeast;
    }

    /** Paid the instant it is earned. */
    @Nonnull
    public List<RewardSpec> autoRewards() {
        return autoRewards;
    }

    /** Paid when the subject collects; an empty list means there is nothing to come back for. */
    @Nonnull
    public List<RewardSpec> claimRewards() {
        return claimRewards;
    }

    /** True when something is left to collect after it is earned. */
    public boolean requiresClaim() {
        return !claimRewards.isEmpty();
    }

    /**
     * The day (UTC) its {@link #claimRewards()} first shipped, for an achievement that had none before, or
     * null when unauthored. It is how the engine knows a record from before it noted what each collect paid
     * held nothing to collect: one earned before this day settled on the spot with nothing collected, so
     * {@link AchievementEngine#offerAddedClaimRewards} offers it every row now. Never read for a record whose
     * collect the engine noted.
     */
    @Nullable
    public LocalDate claimAddedOn() {
        return claimAddedOn;
    }

    /** How much this is worth toward a points total. */
    public int points() {
        return points;
    }

    /**
     * A switch an owner can flip to take it out of circulation without deleting it, READ LIVE every
     * time the engine asks - a feature toggle moves it while the server is up, and the catalogue is
     * only rebuilt when content reloads.
     */
    public boolean available() {
        return available.getAsBoolean();
    }

    /**
     * Only ONE subject on the server may ever own this. The engine arbitrates it at the moment of
     * earning, and a subject that loses keeps its criteria met, so the decision can be revisited
     * without anything being lost.
     */
    public boolean serverFirst() {
        return serverFirst;
    }

    /**
     * What must be true of a subject before progress counts, or null when nothing is asked. Every
     * fold puts the authored {@code Requires} block here, so ONE gate answers for content authored
     * in any format.
     */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** What this is CALLED, for a surface with no catalogue of its own. Never null. */
    @Nonnull
    public ContentText text() {
        return text;
    }

    /**
     * The item id that illustrates this, or null when it carries none.
     *
     * <p>Written by whoever FOLDED the catalogue, which is the layer that knows the whole authoring
     * ladder a picture comes out of - an authored leaf, a picture shared by a whole ladder of
     * related entries, one derived from what the entry is about. The engine never resolves one, so
     * a surface that paints it is painting a decision already taken rather than re-taking it per
     * moment.
     */
    @Nullable
    public String icon() {
        return icon;
    }

    /**
     * The listing category this filed itself under, lower-case, or null for none. Written by
     * whoever folded the catalogue (the shared schema's {@code Listing.Category}); the engine never
     * reads it - it is what lets a shared browsing surface group a merged catalogue without a
     * per-consumer lookup.
     */
    @Nullable
    public String category() {
        return category;
    }

    /** A second grouping level inside {@link #category()}, lower-case, or null for none. */
    @Nullable
    public String subcategory() {
        return subcategory;
    }

    /** Where this reads inside its category; lower sorts first, 0 when unauthored. */
    public int sortOrder() {
        return sortOrder;
    }

    /** The tiered ladders this is a rung of, in authored order; the FIRST is the primary one. */
    @Nonnull
    public List<ChainMembership> chains() {
        return chains;
    }

    /** The primary ladder membership, or null when this is a rung of none. */
    @Nullable
    public ChainMembership primaryChain() {
        return chains.isEmpty() ? null : chains.get(0);
    }

    /**
     * A feat of strength: a trophy listed in its own earned-only section rather than browsed, worth
     * bragging rather than points. A LISTING fact like {@link #category()} - the engine never reads
     * it, and authors pair it with {@code hidden} / {@code countsTowardTotal} as they see fit (the
     * knobs stay independent rather than bundled into a type). Read on every call: a fold may supply
     * a live reading (a yearly copy becomes a feat once its year is over).
     */
    public boolean featOfStrength() {
        return featOfStrength.getAsBoolean();
    }

    /**
     * The version this was retired to a feat of strength, or null when it was never retired. A
     * LISTING fact like {@link #category()} - the engine never reads it, and a browsing surface pairs
     * it with {@link #featOfStrength()} to show "Feat of Strength since {0}" on a retired one-off. An
     * authored file that writes it is also folded out of circulation, a feat whose points no longer
     * count ({@code AchievementAsset.toDefinition}); one built in Java sets those knobs itself.
     */
    @Nullable
    public String legacySince() {
        return legacySince;
    }

    /**
     * What a player's saved records must show for this RETIRED achievement to be given to them, or
     * null when it is only ever kept by whoever earned it in its day. Asked by
     * {@link AchievementEngine#selfHeal} of an achievement out of circulation, through
     * {@link AchievementGates#grantsRetired}; an achievement in circulation is earned, so the engine
     * never asks it there. A block that asks for nothing grants nobody.
     */
    @Nullable
    public GateSpec grantedBy() {
        return grantedBy;
    }

    /**
     * The yearly occurrence this achievement was minted for, or null for an ordinary one. Written by
     * the fold that minted it; the engine never reads it, because availability and the feat flag
     * already carry what the occurrence means for earning and listing.
     */
    @Nullable
    public Occurrence occurrence() {
        return occurrence;
    }

    /**
     * Which yearly occurrence of a calendar event an achievement was minted for, and the id of the
     * file it was minted from. Both ids are lower-cased.
     */
    public record Occurrence(@Nonnull String eventId, int year, @Nonnull String baseId) {

        public Occurrence {
            eventId = eventId.trim().toLowerCase(Locale.ROOT);
            baseId = baseId.trim().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * One group a grouped capstone counts: the children that stand for it (any one of them earned
     * earns the group) and whether the group is in the count at all, read LIVE on every look. A
     * capstone over seasons keys a group by its calendar event ({@link #seasonKey}), so two years of
     * one season are one group, and a season the owner switched off is out of the count until it is
     * switched back on. Any other group is one pick or child, keyed by its own id.
     *
     * <p>A reading that throws keeps the group in the count: a broken read must never shrink "every
     * group" and earn a capstone that is never taken back.
     */
    public record MetaGroup(@Nonnull String key, @Nonnull List<String> children,
                            @Nonnull BooleanSupplier counted) {

        /**
         * What a season's key starts with. No achievement id may hold a colon (the progress format
         * reserves it), so a season's key never meets the key of a group of one pick.
         */
        private static final String SEASON_PREFIX = "event:";

        public MetaGroup {
            key = key.trim().toLowerCase(Locale.ROOT);
            children = List.copyOf(children);
        }

        /**
         * The key of {@code eventId}'s season group, in a key space of its own: a pick whose id is
         * that event's id is a group of its own, never merged into the season. A reader asking whether
         * a group is a season compares its key with this, never with the bare event id.
         */
        @Nonnull
        public static String seasonKey(@Nonnull String eventId) {
            return SEASON_PREFIX + eventId.trim().toLowerCase(Locale.ROOT);
        }

        /** Is this group in the count right now? */
        public boolean isCounted() {
            try {
                return counted.getAsBoolean();
            } catch (Throwable unreadable) {
                return true;
            }
        }
    }

    /** Every child of {@code groups}, in group order, each once. */
    @Nonnull
    private static List<String> unionOf(@Nonnull List<MetaGroup> groups) {
        Set<String> out = new LinkedHashSet<>();
        for (MetaGroup group : groups) {
            out.addAll(group.children());
        }
        return List.copyOf(out);
    }

    /**
     * Named values this achievement carries into every feedback moment about it, beside the ones
     * the engine composes itself (which win on a clash). Empty when it carries none.
     *
     * <p>Written by whoever FOLDED the catalogue, for whatever its own files authored that a moment
     * might want to say: an announcement's own key, the subject a ladder rung is about, a number
     * already formatted. The engine never reads them; it only carries them, so an authored moment
     * file can reach a per-achievement value by name without the engine learning what it means.
     * A localized value goes in as a {@code Message} and stays one; anything else is plain data.
     */
    @Nonnull
    public Map<String, Object> momentArgs() {
        return momentArgs;
    }

    /** Keep it off open listings until it is earned, for a surprise or a retired one-off. */
    public boolean hidden() {
        return hidden;
    }

    /**
     * Keep it off open listings until its {@code Requires} block passes, instead of showing it
     * locked. Independent of {@link #hidden()}: hidden is unconditional until earned, this one
     * reveals itself the moment the player qualifies.
     */
    public boolean requirePrerequisites() {
        return requirePrerequisites;
    }

    /**
     * Whether {@link #points()} counts toward a subject's total. Independent of {@link #hidden()} on
     * purpose: a retired one-off can stay visible to whoever earned it while no longer counting, and
     * a surprise can be hidden while still counting.
     */
    public boolean countsTowardTotal() {
        return countsTowardTotal;
    }

    /** Free classification carried onto the outbound events; the engine never reads their meaning. */
    @Nonnull
    public List<String> tags() {
        return tags;
    }

    /** Does this carry {@code tag} (case-insensitive)? A convenience for a consumer's policy. */
    public boolean hasTag(@Nullable String tag) {
        if (tag == null || tag.isBlank()) {
            return false;
        }
        for (String t : tags) {
            if (t.equalsIgnoreCase(tag)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return "Achievement[" + id + " x" + criteria.size() + "]";
    }

    /** Switched on, for the ordinary achievement whose availability never moves. */
    private static final BooleanSupplier ALWAYS = () -> true;

    /** Switched off outright. */
    private static final BooleanSupplier NEVER = () -> false;

    @Nonnull
    public static Builder builder(@Nonnull String id) {
        return new Builder(id);
    }

    /** Assembles an {@link Achievement}; only the id is required, everything else has a sane default. */
    public static final class Builder {

        private final String id;
        private final List<ObjectiveDef> criteria = new ArrayList<>();
        private final List<String> metaChildren = new ArrayList<>();
        private final List<MetaGroup> metaGroups = new ArrayList<>();
        @Nullable private Integer metaNeeds;
        @Nullable private Integer metaAtLeast;
        private final List<RewardSpec> autoRewards = new ArrayList<>();
        private final List<RewardSpec> claimRewards = new ArrayList<>();
        private final List<String> tags = new ArrayList<>();
        private int points = 10;
        private BooleanSupplier available = ALWAYS;
        private boolean hidden;
        private boolean requirePrerequisites;
        private boolean countsTowardTotal = true;
        private boolean serverFirst;
        @Nullable private GateSpec requires;
        private ContentText text = ContentText.EMPTY;
        @Nullable private String icon;
        @Nullable private String category;
        @Nullable private String subcategory;
        private int sortOrder;
        private final List<ChainMembership> chains = new ArrayList<>();
        private BooleanSupplier featOfStrength = NEVER;
        @Nullable private String legacySince;
        @Nullable private GateSpec grantedBy;
        @Nullable private Occurrence occurrence;
        private final Map<String, Object> momentArgs = new LinkedHashMap<>();
        @Nullable private LocalDate claimAddedOn;

        private Builder(@Nonnull String id) {
            this.id = id;
        }

        /** Append a criterion. Its {@link ObjectiveDef#id()} is its progress key. */
        @Nonnull
        public Builder criterion(@Nonnull ObjectiveDef criterion) {
            criteria.add(criterion);
            return this;
        }

        @Nonnull
        public Builder criteria(@Nonnull List<ObjectiveDef> criteria) {
            this.criteria.addAll(criteria);
            return this;
        }

        @Nonnull
        public Builder metaChildren(@Nonnull List<String> metaChildren) {
            this.metaChildren.addAll(metaChildren);
            return this;
        }

        /** Count the children in these groups ({@link Achievement#metaGroups()}); the meta children become their union. */
        @Nonnull
        public Builder metaGroups(@Nonnull List<MetaGroup> groups) {
            this.metaGroups.addAll(groups);
            return this;
        }

        /** How many groups must be earned ({@link Achievement#metaNeeds()}); null means every counted one. */
        @Nonnull
        public Builder metaNeeds(@Nullable Integer needs) {
            this.metaNeeds = needs;
            return this;
        }

        /** The floor under what the groups need ({@link Achievement#metaAtLeast()}); null means none. */
        @Nonnull
        public Builder metaAtLeast(@Nullable Integer atLeast) {
            this.metaAtLeast = atLeast;
            return this;
        }

        @Nonnull
        public Builder autoReward(@Nonnull RewardSpec reward) {
            autoRewards.add(reward);
            return this;
        }

        @Nonnull
        public Builder autoRewards(@Nonnull List<RewardSpec> rewards) {
            autoRewards.addAll(rewards);
            return this;
        }

        @Nonnull
        public Builder claimReward(@Nonnull RewardSpec reward) {
            claimRewards.add(reward);
            return this;
        }

        @Nonnull
        public Builder claimRewards(@Nonnull List<RewardSpec> rewards) {
            claimRewards.addAll(rewards);
            return this;
        }

        @Nonnull
        public Builder tags(@Nonnull List<String> tags) {
            this.tags.addAll(tags);
            return this;
        }

        @Nonnull
        public Builder points(int points) {
            this.points = Math.max(0, points);
            return this;
        }

        @Nonnull
        public Builder available(boolean available) {
            this.available = available ? ALWAYS : NEVER;
            return this;
        }

        /**
         * Availability as a LIVE predicate, re-asked every time the engine looks. The consumer
         * supplies the reading; the refusal built on it stays the engine's own.
         */
        @Nonnull
        public Builder available(@Nullable BooleanSupplier available) {
            this.available = available == null ? ALWAYS : available;
            return this;
        }

        /** Only one subject on the server may ever own this. */
        @Nonnull
        public Builder serverFirst(boolean serverFirst) {
            this.serverFirst = serverFirst;
            return this;
        }

        /** The authored requirement block; null (the default) leaves it open to everyone. */
        @Nonnull
        public Builder requires(@Nullable GateSpec requires) {
            this.requires = requires;
            return this;
        }

        /** The item that illustrates it; null (the default) means it carries no picture. */
        @Nonnull
        public Builder icon(@Nullable String icon) {
            this.icon = icon == null || icon.isBlank() ? null : icon.trim();
            return this;
        }

        /** The listing category ({@link Achievement#category()}); null (the default) means none. */
        @Nonnull
        public Builder category(@Nullable String category) {
            this.category = category == null || category.isBlank()
                    ? null : category.trim().toLowerCase(Locale.ROOT);
            return this;
        }

        /** The second grouping level ({@link Achievement#subcategory()}); null means none. */
        @Nonnull
        public Builder subcategory(@Nullable String subcategory) {
            this.subcategory = subcategory == null || subcategory.isBlank()
                    ? null : subcategory.trim().toLowerCase(Locale.ROOT);
            return this;
        }

        /** Where it reads inside its category; lower sorts first. */
        @Nonnull
        public Builder sortOrder(int sortOrder) {
            this.sortOrder = sortOrder;
            return this;
        }

        /** Append the ladders this is a rung of, in the order authored; the first is primary. */
        @Nonnull
        public Builder chains(@Nonnull List<ChainMembership> chains) {
            this.chains.addAll(chains);
            return this;
        }

        /** Mark it a feat of strength ({@link Achievement#featOfStrength()}). */
        @Nonnull
        public Builder featOfStrength(boolean featOfStrength) {
            this.featOfStrength = featOfStrength ? ALWAYS : NEVER;
            return this;
        }

        /** The feat flag as a LIVE reading, re-asked on every look; null means never a feat. */
        @Nonnull
        public Builder featOfStrength(@Nullable BooleanSupplier featOfStrength) {
            this.featOfStrength = featOfStrength == null ? NEVER : featOfStrength;
            return this;
        }

        /** The yearly occurrence it was minted for ({@link Achievement#occurrence()}); null means none. */
        @Nonnull
        public Builder occurrence(@Nullable Occurrence occurrence) {
            this.occurrence = occurrence;
            return this;
        }

        /** The day its claim rewards first shipped ({@link Achievement#claimAddedOn()}); null means unauthored. */
        @Nonnull
        public Builder claimAddedOn(@Nullable LocalDate claimAddedOn) {
            this.claimAddedOn = claimAddedOn;
            return this;
        }

        /** The version this was retired to a feat; null (the default) means it never was. */
        @Nonnull
        public Builder legacySince(@Nullable String legacySince) {
            this.legacySince = legacySince == null || legacySince.isBlank()
                    ? null : legacySince.trim();
            return this;
        }

        /** The saved facts that give a retired achievement out ({@link Achievement#grantedBy()}); null means none. */
        @Nonnull
        public Builder grantedBy(@Nullable GateSpec grantedBy) {
            this.grantedBy = grantedBy;
            return this;
        }

        /**
         * One named value every feedback moment about this achievement carries; see
         * {@link Achievement#momentArgs()}. A null value carries nothing under that name.
         */
        @Nonnull
        public Builder momentArg(@Nonnull String name, @Nullable Object value) {
            if (value == null) {
                momentArgs.remove(name);
            } else {
                momentArgs.put(name, value);
            }
            return this;
        }

        /** Every entry of {@code values} through {@link #momentArg}, keeping what was already set. */
        @Nonnull
        public Builder momentArgs(@Nonnull Map<String, ?> values) {
            for (Map.Entry<String, ?> entry : values.entrySet()) {
                momentArg(entry.getKey(), entry.getValue());
            }
            return this;
        }

        /** What this is called; null resets to carrying no words at all. */
        @Nonnull
        public Builder text(@Nullable ContentText text) {
            this.text = text == null ? ContentText.EMPTY : text;
            return this;
        }

        @Nonnull
        public Builder hidden(boolean hidden) {
            this.hidden = hidden;
            return this;
        }

        /** Hide it until its Requires block passes ({@link Achievement#requirePrerequisites()}). */
        @Nonnull
        public Builder requirePrerequisites(boolean requirePrerequisites) {
            this.requirePrerequisites = requirePrerequisites;
            return this;
        }

        @Nonnull
        public Builder countsTowardTotal(boolean countsTowardTotal) {
            this.countsTowardTotal = countsTowardTotal;
            return this;
        }

        @Nonnull
        public Achievement build() {
            return new Achievement(this);
        }
    }
}
