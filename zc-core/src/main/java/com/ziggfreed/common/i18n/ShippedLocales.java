package com.ziggfreed.common.i18n;

import java.util.List;

/**
 * The locales the library ships its words in, as the engine names its language folders
 * ({@code Server/Languages/<code>/}): the one list a writer of generated rows, or a consumer shipping the same set,
 * reads, so a language is added in one place.
 */
public final class ShippedLocales {

    /** The codes, English first: a writer that keeps only the rows reading otherwise than English reads it first. */
    public static final List<String> CODES = List.of(
            "en-US", "es-ES", "fr-FR", "de-DE", "it-IT", "pt-BR", "ru-RU", "hu-HU", "tr-TR");

    private ShippedLocales() {
    }
}
