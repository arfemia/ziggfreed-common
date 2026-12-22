package com.ziggfreed.common.util;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a type that is {@code public} only because Java needs it to be: another package or module of this library, or a
 * mod of its own family, uses it, and no other mod is meant to. It may
 * change or go in any release, a patch included, with no line in the
 * developer notes, so a mod that calls one can break on any update. The mark covers every type nested in the marked one.
 *
 * <p>A type without it is the library's public API, kept for the whole major version. The release's API check reads
 * the mark from the compiled class (hence {@link RetentionPolicy#CLASS}); nothing reads it at runtime.
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface Internal {
}
