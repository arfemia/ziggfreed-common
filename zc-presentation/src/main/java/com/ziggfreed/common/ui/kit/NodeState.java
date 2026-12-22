package com.ziggfreed.common.ui.kit;

import com.ziggfreed.common.util.Internal;

/**
 * Where a talent stands for the player, as a tree node ({@link BoardNode}) and a medallion ({@link MedallionView}) draw
 * it: its row is not open yet ({@link #LOCKED}, a veil and the lock), it is open but there is nothing to take it with
 * ({@link #NO_POINTS}, a lighter veil while none of it is taken), a rank can be taken now ({@link #CAN_TAKE}, the lit
 * gold edge), or the talent is switched off on this server ({@link #OFF}: on the plain frame under the veil, with no
 * lock, no count and no edge, since nothing the player does opens it). How far it is taken (partway, at its top rank)
 * is read off its ranks, never a state of its own, and whether the page reads it or the player planned it are a node's
 * own fields.
 */
@Internal
public enum NodeState {
    LOCKED,
    NO_POINTS,
    CAN_TAKE,
    OFF
}
