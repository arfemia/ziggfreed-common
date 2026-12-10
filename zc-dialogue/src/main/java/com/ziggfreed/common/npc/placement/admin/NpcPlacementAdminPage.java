package com.ziggfreed.common.npc.placement.admin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAsset;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAuthoring;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementConfig;
import com.ziggfreed.common.npc.placement.runtime.NpcPlacementLedger;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementOverrides;
import com.ziggfreed.common.npc.placement.runtime.NpcPlacementReconciler;
import com.ziggfreed.common.npc.placement.runtime.NpcPlacementService;
import com.ziggfreed.common.npc.placement.registry.PlacementGate;
import com.ziggfreed.common.npc.placement.registry.PlacementGates;
import com.ziggfreed.common.npc.placement.command.NpcAdminMessages;
import com.ziggfreed.common.ui.SettingsUiUtil;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.ZigSearchRow;
import com.ziggfreed.common.ui.icon.IconRenderer;
import com.ziggfreed.common.ui.kit.Hero;
import com.ziggfreed.common.ui.kit.HeroPainter;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.ui.owner.OwnerPageGuard;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastablePage;
import com.ziggfreed.common.util.SafeLog;

/**
 * The NPC placement admin page: what should be standing in this world, what actually is, and the
 * two things an admin does about it - switch one off, or stand a new one where they are.
 *
 * <p>Opened only through {@link NpcPlacementAdminPages#open}, whose audience seam defaults to the
 * library's owner audience; every event but Close asks that same audience again (zc-presentation's
 * {@code OwnerPageGuard}, which closes the page on a refusal), since a client can send any event.
 *
 * <p><b>The rows answer the question the command answers</b>, off the same reads: every placement
 * whose {@code Where} matches this world, its gate verdict, and how many of it the ledger says are
 * standing (for a placement drawing only props, which writes no row, how many of its props stand).
 * A row that is denied says so with the gate's own reason rather than painting as merely
 * off, because "an admin switched this off" and "its requirements are not met" are different facts
 * and only one of them is the admin's to change here.
 *
 * <p><b>The role picker mirrors the first-party entity tool.</b> That page filters
 * {@code getRoleTemplateNames(true)} by a search box, and so does this one, through
 * {@link NpcPlacementAuthoring#spawnableRoles()} - spawnable only, so the abstract templates other
 * roles are built on are never offered: naming one writes a placement that can never appear. The
 * box is the shared {@link ZigSearchRow}: type, press Search, and the list repaints; nothing
 * rebuilds per keystroke, so the field keeps focus while the admin types. Each offered role is
 * drawn with its own portrait ({@link NpcPlacementAuthoring#roleIcon}, the icon of the model the
 * role wears) through the one icon seam, and a role the engine cannot picture reads as its name
 * alone: the lookup never throws, because a page that throws mid-build never arrives.
 *
 * <p>Stateless but for the filter: every binding round-trips the whole state, and the field's
 * live text rides along on all of them ({@link ZigSearchRow#carry}) so a Place click after typing
 * still knows what was typed.
 */
public final class NpcPlacementAdminPage extends ToastablePage<NpcPlacementAdminEventData> {

    static final String PAGE_TEMPLATE = "Pages/ZigNpcPlacementAdminPage.ui";

    /** The shared settings-form toggle row (zc-presentation), appended once per placement. */
    static final String ROW_TEMPLATE = "Pages/ZigFormToggleRow.ui";

    /** The shared list row (zc-presentation), appended once per offered role. */
    static final String ROLE_ROW_TEMPLATE = "Pages/ZigListRow.ui";

    /** The role filter: the page's instance of the shared search row. */
    static final String ROLE_SEARCH = "#RoleSearch";

    /**
     * The key the filter's live text rides under on every binding. The {@code @} is what makes the
     * client resolve the value as an element path; the codec declares the same {@code @}-key.
     */
    static final String SEARCH_KEY = "@Search";

    /** How many matching roles are worth offering before the filter has to do more work. */
    private static final int MAX_ROLES = 12;

    // A denied row is not merely off, so it must not paint like an off switch somebody chose: the kit's danger tone
    // (ZigTokens, a tint over the game's patch, so opaque).
    private static final String DENIED_BG = ZigTokens.TONE_DANGER_FILL;
    private static final String DENIED_LABEL = ZigTokens.TONE_DANGER_TEXT;

    @Nonnull private NpcPlacementAdminDeps deps = NpcPlacementAdminDeps.DEFAULTS;

    /**
     * The role filter a build draws the search field and the role list from: the one the page opened on, then the
     * field's live text a toggle or a place last carried, so a reopen draws the field as the admin left it.
     */
    @Nonnull private String search;

    public NpcPlacementAdminPage(@Nonnull PlayerRef playerRef, @Nullable String search) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction,
                NpcPlacementAdminEventData.CODEC);
        this.search = search == null ? "" : search;
    }

    /** A line of this page, resolved from the admin lang family the command surface already ships. */
    @Nonnull
    private static Message msg(@Nonnull String key, @Nonnull Object... args) {
        return Msg.key(NpcAdminMessages.PREFIX + key, args);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        deps = NpcPlacementAdminPages.resolvedDeps();
        appendTemplate(cmd);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton",
                EventData.of("Action", "close"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#BackButton",
                EventData.of("Action", "back"));

        World world = store.getExternalData().getWorld();
        String worldName = world == null ? "" : NpcPlacementService.worldName(world);

        // The title and subtitle are the band frame's hero: the gold title, the line under the game's rule.
        HeroPainter.paint(cmd, new Hero(null, msg("page.title"), null, msg("page.subtitle", worldName)));
        ZigRichButton.text(cmd, "#BackButton", msg("page.back"));

        buildPlacements(cmd, events, store, world, worldName);
        buildRolePicker(cmd, events);
        renderToastInto(cmd);
    }

    // ==================== the placements half ====================

    /**
     * Every placement targeting this world, with the state the sweep would act on: appended into {@code #Rows}, which
     * holds no row yet (a fresh document, or one {@link #repaintInPlace} has just cleared). The empty note is set both
     * ways, so a repaint in place hides it once a row is there.
     */
    private void buildPlacements(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Store<EntityStore> store, @Nullable World world, @Nonnull String worldName) {

        cmd.set("#PlacementsHeading.TextSpans", msg("page.placements"));
        List<NpcPlacementAsset> here = placementsInWorld(world);
        cmd.set("#Empty.Visible", here.isEmpty());
        if (here.isEmpty()) {
            cmd.set("#Empty.TextSpans", msg("page.empty", worldName));
            return;
        }
        NpcPlacementLedger ledger = NpcPlacementLedger.getInstance();
        for (int i = 0; i < here.size(); i++) {
            appendPlacementRow(cmd, events, "#Rows[" + i + "]", here.get(i), store, world, ledger,
                    worldName);
        }
    }

    /**
     * Which placements this world's sweep would consider. Empty when there is no world to ask about,
     * which reads as "cannot tell" rather than "none are authored".
     */
    @Nonnull
    private static List<NpcPlacementAsset> placementsInWorld(@Nullable World world) {
        List<NpcPlacementAsset> out = new ArrayList<>();
        if (world == null) {
            return out;
        }
        for (NpcPlacementAsset placement : NpcPlacementConfig.getInstance().all().values()) {
            if (placement != null && placement.getId() != null
                    && NpcPlacementReconciler.matchesWorld(placement, world)) {
                out.add(placement);
            }
        }
        out.sort((a, b) -> a.getId().compareTo(b.getId()));
        return out;
    }

    /** One placement: what it is, whether it is standing, and the switch, where flipping it is ours. */
    private void appendPlacementRow(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String rowSel, @Nonnull NpcPlacementAsset placement,
            @Nonnull Store<EntityStore> store, @Nullable World world,
            @Nonnull NpcPlacementLedger ledger, @Nonnull String worldName) {

        String id = placement.getId();
        cmd.append("#Rows", ROW_TEMPLATE);
        cmd.set(rowSel + " #Title.TextSpans", msg("page.row.title", id, roleOf(placement)));

        PlacementGate.GateVerdict verdict = verdictFor(placement, world, store);
        // A placement drawing only props writes no ledger row, so its standing props are its count.
        boolean propOnly = placement.hasProps() && NpcPlacementService.roleFor(placement) == null;
        long standing = propOnly
                ? NpcPlacementService.standingProps(worldName, id)
                : ledger.rowsInWorld(worldName).stream()
                        .filter(row -> row.placementId().equalsIgnoreCase(id))
                        .count();

        cmd.set(rowSel + " #Hint.TextSpans", hintFor(verdict, standing));
        cmd.set(rowSel + " #Hint.Visible", true);

        // On means it may stand: its own Enabled (a placement shipped off reads off) and the owner's switch.
        boolean enabled = placement.isEnabled() && NpcPlacementOverrides.getInstance().isEnabled(id);
        if (verdict != null && verdict.isDenied() && enabled) {
            // Denied for a reason the switch cannot change: paint it as blocked, not as off.
            ZigRichButton.text(cmd, rowSel + " #Toggle", msg("page.blocked"));
            UiRetint.retintButtonStates(cmd, rowSel + " #Toggle", DENIED_BG, DENIED_BG, DENIED_BG);
            ZigRichButton.color(cmd, rowSel + " #Toggle", DENIED_LABEL);
        } else {
            SettingsUiUtil.setToggle(cmd, rowSel + " #Toggle", enabled, msg("page.on"),
                    msg("page.off"));
        }
        events.addEventBinding(CustomUIEventBindingType.Activating, rowSel + " #Toggle",
                withFilter(EventData.of("Action", "toggle").append("Id", id)), false);
    }

    /** {@code data} with the filter's live text carried along, so the rebuild keeps it. */
    @Nonnull
    private static EventData withFilter(@Nonnull EventData data) {
        return ZigSearchRow.carry(data, SEARCH_KEY, ROLE_SEARCH);
    }

    /** The gate's answer, or null when it could not be asked. */
    @Nullable
    private static PlacementGate.GateVerdict verdictFor(@Nonnull NpcPlacementAsset placement,
            @Nullable World world, @Nonnull Store<EntityStore> store) {
        if (world == null) {
            return null;
        }
        try {
            return PlacementGates.decide(new PlacementGate.GateContext(placement, world, store));
        } catch (Throwable t) {
            SafeLog.fine("[placement-admin] a gate could not be read: " + t.getMessage());
            return null;
        }
    }

    /** The row's sub-label: standing, pending, or denied with the gate's own reason. */
    @Nonnull
    private static Message hintFor(@Nullable PlacementGate.GateVerdict verdict, long standing) {
        if (verdict != null && verdict.isDenied()) {
            String reason = verdict.reasonKey();
            return msg("page.state.denied", reason == null ? "" : reason);
        }
        if (standing > 0) {
            return msg("page.state.standing", standing);
        }
        return msg("page.state.pending");
    }

    /** The role a placement stands, for the row label; blank when it names none. */
    @Nonnull
    private static String roleOf(@Nonnull NpcPlacementAsset placement) {
        NpcPlacementAsset.Identity identity = placement.getIdentity();
        String role = identity == null ? null : identity.getRole();
        return role == null ? "" : role;
    }

    // ==================== the place-one-here half ====================

    /**
     * The filter and whatever it matches. The list is the roles this server can actually stand up,
     * so an abstract template is never offered.
     */
    private void buildRolePicker(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        cmd.set("#PlaceHeading.TextSpans", msg("page.place.heading"));
        cmd.set("#PlaceHint.TextSpans", msg("page.place.hint"));
        ZigSearchRow.wire(cmd, events, ROLE_SEARCH, search, SEARCH_KEY,
                EventData.of("Action", "search"), EventData.of("Action", "clear"));

        List<String> roles = matchingRoles();
        if (roles.isEmpty()) {
            cmd.set("#NoRoles.TextSpans", msg("page.place.none"));
            cmd.set("#NoRoles.Visible", true);
            return;
        }
        for (int i = 0; i < roles.size(); i++) {
            String role = roles.get(i);
            String sel = "#RoleRows[" + i + "]";
            cmd.append("#RoleRows", ROLE_ROW_TEMPLATE);
            cmd.set(sel + " #Title.TextSpans", Msg.raw(role));
            // The role's own portrait, where the engine can name one; a row with none reads as
            // its name alone rather than a placeholder that looks like a different fault.
            cmd.set(sel + " #IconSlot.Visible",
                    IconRenderer.applyIcon(cmd, sel, null, NpcPlacementAuthoring.roleIcon(role)));
            ZigRichButton.text(cmd, sel + " #EditBtn", msg("page.place.button"));
            // #RemoveBtn already ships hidden; this row offers Place and nothing else.
            events.addEventBinding(CustomUIEventBindingType.Activating, sel + " #EditBtn",
                    withFilter(EventData.of("Action", "place").append("Role", role)), false);
        }
    }

    /**
     * The offered roles: every spawnable one whose id contains the filter, capped so a server with
     * hundreds does not paint hundreds of rows. An empty filter offers the first few, which is a
     * starting point rather than a browse.
     */
    @Nonnull
    private List<String> matchingRoles() {
        String needle = search.trim().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String role : NpcPlacementAuthoring.spawnableRoles()) {
            if (needle.isEmpty() || role.toLowerCase(Locale.ROOT).contains(needle)) {
                out.add(role);
                if (out.size() >= MAX_ROLES) {
                    break;
                }
            }
        }
        return out;
    }

    /**
     * Get the page's markup onto the screen, through the consumer's theme where there is one.
     * Guarded with the plain append as the fallback: a theme is decoration, and one that throws must
     * not cost the admin the screen.
     */
    private void appendTemplate(@Nonnull UICommandBuilder cmd) {
        try {
            deps.theme().appendThemed(cmd, PAGE_TEMPLATE, "#PlacementPanel", "#PlacePanel");
            return;
        } catch (Throwable t) {
            SafeLog.warn("[placement-admin] a page theme failed, so the admin page renders plain: "
                    + t.getMessage());
        }
        cmd.append(PAGE_TEMPLATE);
    }

    // ==================== events ====================

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull NpcPlacementAdminEventData data) {
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            this.sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
            return;
        }
        String action = data.action == null ? "" : data.action;
        if ("close".equals(action) || action.isEmpty()) {
            player.getPageManager().setPage(ref, store, Page.None);
            return;
        }
        // Who may act is asked again on every event (a refusal is said and closes the page, answering the client).
        if (!OwnerPageGuard.stillAllowed(store, ref, player, playerRef, deps::mayOpenGuarded)) {
            return;
        }
        String filter = data.search == null ? search : data.search;
        switch (action) {
            case "back" -> {
                if (!deps.backGuarded(store, ref, player)) {
                    player.getPageManager().setPage(ref, store, Page.None);
                }
            }
            case "toggle" -> handleToggle(ref, store, data.id, filter);
            case "place" -> handlePlace(ref, store, data.role, filter);
            case "search" -> reopen(player, ref, store, filter);
            case "clear" -> reopen(player, ref, store, "");
            default -> this.sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
        }
    }

    /**
     * Flip one placement on or off and sweep, so a stop DESPAWNS what is standing rather than
     * merely declining to place it next time. Off is the owner's switch; on is the switch and, for a
     * placement shipped off (a stand-in an owner turns on), its own {@code Enabled} too
     * ({@link NpcPlacementOverrides#switchOn}), so every placement the row shows can be switched on here.
     * The rows then repaint in place, the list keeping its scroll.
     */
    private void handleToggle(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nullable String id, @Nonnull String filter) {
        search = filter;
        if (id == null || id.isBlank()) {
            refresh(ref, store);
            return;
        }
        NpcPlacementOverrides overrides = NpcPlacementOverrides.getInstance();
        NpcPlacementAsset placement = NpcPlacementConfig.getInstance().resolve(id.trim());
        boolean target = !(overrides.isEnabled(id) && (placement == null || placement.isEnabled()));
        if (!(target ? overrides.switchOn(id) : overrides.setEnabled(id, false))) {
            showToast(ToastKind.ERROR, msg("page.toggle.failed", id));
            refresh(ref, store);
            return;
        }
        World world = store.getExternalData().getWorld();
        if (world != null) {
            NpcPlacementReconciler.forceSweep(world, store);
        }
        showToast(ToastKind.SUCCESS,
                msg("page.toggle.done", id, msg(target ? "page.on" : "page.off")));
        refresh(ref, store);
    }

    /**
     * Stand {@code role} where the admin is, through the same path the command writes with; the rows then repaint in
     * place (a new placement in this world is a new row), the role list and both scrolls kept.
     */
    private void handlePlace(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nullable String role, @Nonnull String filter) {
        search = filter;
        World world = store.getExternalData().getWorld();
        TransformComponent transform =
                store.getComponent(ref, TransformComponent.getComponentType());
        if (role == null || role.isBlank() || world == null || transform == null) {
            showToast(ToastKind.ERROR, msg("place.noPosition"));
            refresh(ref, store);
            return;
        }
        var position = transform.getPosition();
        NpcPlacementAuthoring.Result result = NpcPlacementAuthoring.place(world, store, role, role,
                null, NpcPlacementService.worldName(world),
                NpcPlacementAuthoring.round(position.x(), 2),
                NpcPlacementAuthoring.round(position.y(), 2),
                NpcPlacementAuthoring.round(position.z(), 2),
                NpcPlacementAuthoring.capturedYaw(transform.getRotation()));

        switch (result.outcome()) {
            case PLACED -> showToast(ToastKind.SUCCESS,
                    msg("place.done", result.id(), result.role(), result.worldName()));
            case ID_TAKEN -> showToast(ToastKind.ERROR, msg("place.idTaken", result.id()));
            case ROLE_NOT_SPAWNABLE -> showToast(ToastKind.ERROR,
                    msg("place.roleNotSpawnable", result.role()));
            case WRITE_FAILED -> showToast(ToastKind.ERROR,
                    msg("place.writeFailed", NpcPlacementOverrides.getInstance().getFile().toString()));
        }
        refresh(ref, store);
    }

    /**
     * The placements half again from a live read, in place: {@code #Rows} is the scroll group itself, so clearing it and
     * appending the rows anew (each row's switch bound in this same update) keeps where the admin had scrolled to, and
     * the role picker, its search field and its scroll are left as they are. The toast shows by itself.
     */
    @Override
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        String worldName = world == null ? "" : NpcPlacementService.worldName(world);
        cmd.clear("#Rows");
        buildPlacements(cmd, events, store, world, worldName);
        return true;
    }

    /** Open the page again on {@code filter}: a search changes the role list, so it starts at its top. */
    private void reopen(@Nonnull Player player, @Nonnull Ref<EntityStore> ref,
            @Nonnull Store<EntityStore> store, @Nonnull String filter) {
        // REOPEN-OK: a search or its clear is a change of view, the role list filtered anew from its top
        player.getPageManager().openCustomPage(ref, store, new NpcPlacementAdminPage(playerRef, filter));
    }
}
