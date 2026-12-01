package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;

/**
 * A step of any interaction chain that moves one of its owner's counters ({@link CounterAsset}): the change a proc's
 * {@code Counter} action makes, from inside a chain (an ability's body spending a charge a talent saved up, a lever
 * adding a mark). {@code Add} and {@code Take} move the stacks, {@code Clear} empties them; with {@code Spend} true the
 * step takes {@code Take} only when the owner holds that many, and otherwise takes nothing and resolves Failed, so the
 * chain's {@code Failed} branch is the "none left" path (a free cast when a charge is saved, the paid one when not).
 *
 * <pre>{@code
 * { "Type": "ZigCounter", "Counter": "Yourpack_Charge", "Take": 1, "Spend": true,
 *   "Next": "Yourpack_Free_Cast", "Failed": "Yourpack_Paid_Cast" }
 * }</pre>
 *
 * <p>Silent either way. A counter no file names, or a chain no entity owns, resolves Failed. Deciding needs the
 * server's answer, hence {@link WaitForDataFrom#Server}; only the server moves it.
 */
public final class ZigCounterInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigCounter";

    @Nullable protected String counter;
    @Nullable protected Double add;
    @Nullable protected Double take;
    @Nullable protected Boolean clear;
    @Nullable protected Boolean spend;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigCounterInteraction> CODEC = BuilderCodec.builder(
                        ZigCounterInteraction.class, ZigCounterInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Counter", Codec.STRING, false),
                        (i, v) -> i.counter = v, i -> i.counter, (i, p) -> i.counter = p.counter)
                .metadata(EditorSchema.assetRef(CounterAsset.class))
                .documentation("The counter the chain's owner holds, by id.").add()
                .appendInherited(new KeyedCodec<>("Add", Codec.DOUBLE, false),
                        (i, v) -> i.add = v, i -> i.add, (i, p) -> i.add = p.add)
                .documentation("Stacks to add, up to its Size. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Take", Codec.DOUBLE, false),
                        (i, v) -> i.take = v, i -> i.take, (i, p) -> i.take = p.take)
                .documentation("Stacks to take away, never below 0. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Clear", Codec.BOOLEAN, false),
                        (i, v) -> i.clear = v, i -> i.clear, (i, p) -> i.clear = p.clear)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True empties it, after any Add or Take. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Spend", Codec.BOOLEAN, false),
                        (i, v) -> i.spend = v, i -> i.spend, (i, p) -> i.spend = p.spend)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: Take is taken only when the owner holds that many stacks; holding fewer, "
                        + "nothing moves and the chain takes its Failed branch. False when unauthored: Take takes "
                        + "what there is.").add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigCounterInteraction> codec() {
        return Holder.CODEC;
    }

    /** This Type resolves Failed when a spend finds too few stacks, so the client waits for the server's state. */
    @Nonnull
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    /** Only the server moves a counter. */
    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        InteractionOutcome.guard(ctx, TYPE_NAME, () -> {
            Ref<EntityStore> owner = InteractionCtx.owner(ctx);
            CommandBuffer<EntityStore> buffer = InteractionCtx.buffer(ctx);
            CounterConfig.Def def = counter == null || counter.isBlank() ? null
                    : CounterConfig.getInstance().live(counter);
            if (owner == null || !owner.isValid() || buffer == null || def == null) {
                return false;
            }
            Store<EntityStore> store = buffer.getStore();
            double taking = take == null || !Double.isFinite(take) ? 0.0 : Math.max(0.0, take);
            if (Boolean.TRUE.equals(spend) && Counters.stacks(owner, def.key()) + 1e-9 < taking) {
                return false;
            }
            double adding = add == null || !Double.isFinite(add) ? 0.0 : Math.max(0.0, add);
            ProcMoment self = new ProcMoment(ProcTrigger.CROUCH_STILL, store, buffer, owner, null, null, 0.0, null);
            Counters.change(self, def, adding, taking, Boolean.TRUE.equals(clear), Procs.context(self, null));
            return true;
        });
    }
}
