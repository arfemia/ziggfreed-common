package com.ziggfreed.common.util;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;

/**
 * Failures named once each: the first under a key is a warning with its cause, every later one a line at FINE, until the
 * key is {@linkplain #forget forgotten}. One per class that guards a seam somebody else fills (a registered source, a
 * predicate), so a read made many times never floods the log and still leaves a trace. Safe on any thread; never throws.
 */
@Internal
public final class WarnOnce {

    private final Set<String> said = ConcurrentHashMap.newKeySet();

    /** Say {@code message} and why, a warning the first time {@code key} fails. */
    public void warn(@Nonnull String key, @Nonnull String message, @Nonnull Throwable cause) {
        if (said.add(key)) {
            SafeLog.warn(message + " (named once)", cause);
        } else {
            SafeLog.fine(message + ": " + cause.getMessage());
        }
    }

    /** Say {@code message}, whose cause is the message itself (a key nobody claims), a warning the first time. */
    public void warn(@Nonnull String key, @Nonnull String message) {
        if (said.add(key)) {
            SafeLog.warn(message + " (named once)");
        } else {
            SafeLog.fine(message);
        }
    }

    /** Whoever {@code key} names is new (registered again): its next failure is a warning. */
    public void forget(@Nonnull String key) {
        said.remove(key);
    }
}
