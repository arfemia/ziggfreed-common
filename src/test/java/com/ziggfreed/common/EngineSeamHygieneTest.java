package com.ziggfreed.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

/**
 * Every library main source keeps the engine seams: the engine's event-title util is called only from
 * zc-presentation's {@code feedback/EventTitles}, the engine's in-place page update only from
 * {@code ui/toast/ToastablePage} (its {@code writeInPlace}), the two names Update 7 renamed
 * ({@code PageManager.updateCustomPage}, {@code protocol.DurabilityOperator}) appear nowhere, and neither
 * do the engine's two schedulers Update 8 removes ({@code HytaleServer.SCHEDULED_EXECUTOR},
 * {@code World.scheduleAfter}): delayed work goes through zc-core's {@code util/ZigScheduler}. Nor does
 * {@code HudManager.resetHud}, which drops every mod's HUD: {@code ui/CustomHudHelper.restore} drops one.
 *
 * <p><b>Why it is worth a build failure.</b> Each seam is where the next engine rename lands: the
 * banner's boolean overloads and the page update moved under Update 7, and a second caller is a second
 * place that move breaks, silently, since every caller sits in a catch. The renamed names and the
 * schedulers Update 8 removes fail the compile anyway; the scan says what to use instead.
 *
 * <p><b>What is scanned</b>: every {@code .java} file under the wiring root's and every module's
 * {@code src/main/java}, found by walking, so a new module is covered the day it appears. Comments,
 * string and character literals and text blocks are blanked first, so prose naming a rule never trips
 * it. There is no escape marker: a call that needs the engine directly belongs inside its seam.
 *
 * <p><b>Pages answer through the base (gate A of the scroll work).</b> A page that answers a click by making
 * itself anew throws every list it holds back to the top: {@code openCustomPage} given {@code this} or
 * {@code Own.this}, {@code openCustomPage} given a {@code new} copy of the file's own class from instance code (a
 * static opener is fine), {@code rebuild()}, and {@code sendUpdate(..., true)}. Each counts against its file's
 * entry in {@link #REOPEN_CEILINGS} (none: zero) unless its line or the line above carries
 * {@code // REOPEN-OK: <reason>} (a change of view, which lands at the top by design). A page class extending the
 * engine's page types directly, not zc's {@code ui/ZigPage}, must be on {@link #DIRECT_PAGE_BASES}. Both are today's
 * debt and only fall: a file's count must EQUAL its entry, so converting a page (to {@code refresh(ref, store)}
 * with a {@code repaintInPlace}, or a marker) lowers its entry in the same change, dropping it at zero, and a page
 * rebased onto {@code ZigPage} leaves the list. Keys are paths under {@code src/main/java/}. The MMO's
 * {@code RepoHygieneTest} holds the MMO and its sibling mods to the same rule.
 */
class EngineSeamHygieneTest {

    /** One rule: a code pattern, the files allowed to hold it (library-root-relative, forward slashes), the fix. */
    private record Rule(@Nonnull String name, @Nonnull Pattern pattern, @Nonnull Set<String> allowedFiles,
                        @Nonnull String fix) {
    }

    static final String EVENT_TITLES =
            "zc-presentation/src/main/java/com/ziggfreed/common/feedback/EventTitles.java";
    static final String TOASTABLE_PAGE =
            "zc-presentation/src/main/java/com/ziggfreed/common/ui/toast/ToastablePage.java";

    private static final List<Rule> RULES = List.of(
            new Rule("the engine's EventTitleUtil outside EventTitles", Pattern.compile("\\bEventTitleUtil\\b"),
                    Set.of(EVENT_TITLES),
                    "show a banner through zc-presentation's feedback/EventTitles, the library's one caller of it"),
            new Rule("the engine's in-place page update outside ToastablePage",
                    Pattern.compile("\\bupdateLegacyCustomPage\\s*\\("), Set.of(TOASTABLE_PAGE),
                    "write an in-place page update through ToastablePage.writeInPlace"),
            new Rule("PageManager.updateCustomPage, which Update 7 renamed",
                    Pattern.compile("\\bupdateCustomPage\\s*\\("), Set.of(),
                    "write an in-place page update through ToastablePage.writeInPlace"),
            new Rule("protocol.DurabilityOperator, which Update 7 renamed",
                    Pattern.compile("\\bDurabilityOperator\\b"), Set.of(),
                    "name ComparisonOperator, the type of DurabilityConditionInteraction.operator"),
            new Rule("HytaleServer.SCHEDULED_EXECUTOR, which Update 8 removes",
                    Pattern.compile("\\bSCHEDULED_EXECUTOR\\b"), Set.of(),
                    "schedule through zc-core's util/ZigScheduler"),
            new Rule("World.scheduleAfter, which Update 8 removes",
                    Pattern.compile("\\.scheduleAfter\\s*\\("), Set.of(),
                    "hop after a delay through ZigScheduler.schedule(task, delay, unit, world)"),
            new Rule("HudManager.resetHud, which drops every mod's HUD and so disconnects a player one still updates",
                    Pattern.compile("\\bresetHud\\s*\\("), Set.of(),
                    "drop your own HUD by its key through zc-presentation's ui/CustomHudHelper.restore"));

    private static final String ELSEWHERE = "zc-instance/src/main/java/com/ziggfreed/common/lobby/Elsewhere.java";

    /** The family's page base, the one class allowed to extend the engine's page types directly. */
    static final String ZIG_PAGE = "zc-presentation/src/main/java/com/ziggfreed/common/ui/ZigPage.java";

    /**
     * Gate A's ratchet: each file's count of page answers that make the page anew, unmarked, the day the gate was
     * written (path under {@code src/main/java/}). A file's count must equal its entry: lower it as pages convert and
     * drop it at zero; never add or raise one. Empty since the scroll work closed (B425): every page answers through
     * the base or marks its change of view.
     */
    static final Map<String, Integer> REOPEN_CEILINGS = Map.of();

    /**
     * Gate A's other ratchet: the page classes that extend the engine's page types directly rather than
     * {@code ui/ZigPage} (path under {@code src/main/java/}). A page leaves the list when it is rebased; never add one.
     * Empty since the scroll work closed (B425): every page is on the base.
     */
    static final Set<String> DIRECT_PAGE_BASES = Set.of();

    /** A call gate A reads: the three ways a page can answer by making itself anew. */
    private static final Pattern PAGE_ANSWER_CALL = Pattern.compile("\\b(openCustomPage|sendUpdate|rebuild)\\s*\\(");

    /** Gate A's marker: a change of view, landing at the top by design. The reason is mandatory. */
    private static final Pattern REOPEN_OK = Pattern.compile("//\\s*REOPEN-OK:\\s*\\S");

    /** A page class on the engine's page types rather than the family's base. */
    private static final Pattern DIRECT_PAGE_BASE =
            Pattern.compile("\\bextends\\s+(?:InteractiveCustomUIPage|CustomUIPage|BasicCustomUIPage)\\b");

    /** The page itself as an argument: {@code this}, or {@code Own.this} from an inner class. */
    private static final Pattern SELF_ARGUMENT = Pattern.compile("(?:\\w+\\s*\\.\\s*)?this");

    /** Words that may stand before a call without making it a declaration. */
    private static final Set<String> NOT_A_TYPE = Set.of("return", "new", "else", "throw", "case", "yield", "assert",
            "do");

    /** A block opened by a statement, never a method's body. */
    private static final Pattern CONTROL_HEAD =
            Pattern.compile("^(?:if|for|while|switch|catch|synchronized|try|else|finally|do)\\b");

    /** A type's body (a class, an anonymous class): a call reached through one without a method is instance code. */
    private static final Pattern TYPE_HEAD = Pattern.compile("\\b(?:class|interface|enum|record)\\b|\\bnew\\s+\\w");

    @Test
    void everyLibraryMainSourceKeepsTheEngineSeams() throws IOException {
        Path root = Path.of(".");
        assertTrue(Files.isRegularFile(root.resolve(EVENT_TITLES)) && Files.isRegularFile(root.resolve(TOASTABLE_PAGE)),
                "the two seams must exist where the rules allow them, under " + root.toAbsolutePath());
        List<Path> sources = mainSources(root);
        assertFalse(sources.isEmpty(), "no main source found under " + root.toAbsolutePath());
        List<String> found = new ArrayList<>();
        for (Path source : sources) {
            found.addAll(violations(relative(root, source), Files.readAllLines(source, StandardCharsets.UTF_8)));
        }
        assertTrue(found.isEmpty(), () -> found.size() + " engine-seam violation(s):\n" + String.join("\n", found));
    }

    /** Gate A: every page answers a click through zc's {@code ui/ZigPage}, held to today's debt. */
    @Test
    void everyPageAnswersThroughTheBaseWithinItsCeiling() throws IOException {
        Path root = Path.of(".");
        assertTrue(Files.isRegularFile(root.resolve(ZIG_PAGE)), "the page base must exist at " + ZIG_PAGE);
        Map<String, List<Reopen>> counted = new TreeMap<>();
        Set<String> direct = new TreeSet<>();
        for (Path source : mainSources(root)) {
            String relative = relative(root, source);
            String key = relative.substring(relative.indexOf("src/main/java/") + "src/main/java/".length());
            List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
            String own = source.getFileName().toString().replace(".java", "");
            List<Reopen> found = reopens(own, lines);
            if (!found.isEmpty()) {
                counted.put(key, found);
            }
            if (!relative.equals(ZIG_PAGE) && extendsAPageTypeDirectly(lines)) {
                direct.add(key);
            }
        }
        List<String> problems = reopenProblems(counted, REOPEN_CEILINGS, direct, DIRECT_PAGE_BASES);
        assertTrue(problems.isEmpty(), () -> problems.size() + " page answer problem(s). A click that changed what a"
                + " page shows is answered by ZigPage.refresh(ref, store), in place through the page's repaintInPlace"
                + " (a reopen, rebuild() or sendUpdate(..., true) throws every list back to its top); a change of view"
                + " keeps its reopen with \"// REOPEN-OK: <reason>\" on its line or the line above; a page class"
                + " extends ZigPage (or a base on it). The ceilings in this test only fall:\n"
                + String.join("\n", problems));
    }

    // ==================== fixtures: prove each rule ====================

    @Test
    void theTitleUtilIsFlaggedOutsideEventTitlesAndPassesInsideIt() {
        List<String> call = List.of("        EventTitleUtil.showEventTitleToPlayer(p, a, b, EventTitleStyle.Major);");
        assertEquals(1, violations(ELSEWHERE, call).size());
        assertEquals(0, violations(EVENT_TITLES, call).size());
        assertEquals(1, violations(ELSEWHERE, List.of("import com.hypixel.hytale.server.core.util.EventTitleUtil;")).size(),
                "an import alone is a direct use");
    }

    @Test
    void thePageWriteIsFlaggedOutsideToastablePageAndTheRenamedOneEverywhere() {
        List<String> write = List.of("            p.getPageManager().updateLegacyCustomPage(page);");
        assertEquals(1, violations(ELSEWHERE, write).size());
        assertEquals(0, violations(TOASTABLE_PAGE, write).size());
        List<String> renamed = List.of("            p.getPageManager().updateCustomPage(page);");
        assertEquals(1, violations(TOASTABLE_PAGE, renamed).size(), "no file keeps the 0.6.8 name, the seam included");
    }

    @Test
    void theRenamedOperatorTypeIsFlaggedAndItsSuccessorPasses() {
        assertEquals(1, violations(ELSEWHERE, List.of("import com.hypixel.hytale.protocol.DurabilityOperator;")).size());
        assertEquals(1, violations(ELSEWHERE, List.of("        DurabilityOperator operator = wear.operator;")).size());
        assertEquals(0, violations(ELSEWHERE, List.of("        ComparisonOperator operator = wear.operator;")).size());
    }

    @Test
    void theSchedulersUpdate8RemovesAreFlaggedAndTheLibrarysOnePasses() {
        assertEquals(1, violations(ELSEWHERE,
                List.of("        HytaleServer.SCHEDULED_EXECUTOR.schedule(task, 3, TimeUnit.SECONDS);")).size());
        assertEquals(1, violations(ELSEWHERE,
                List.of("        world.scheduleAfter(() -> recheck(world), 50, TimeUnit.MILLISECONDS);")).size());
        assertEquals(0, violations(ELSEWHERE,
                List.of("        ZigScheduler.schedule(() -> recheck(world), 50, TimeUnit.MILLISECONDS, world);")).size());
    }

    @Test
    void theResetOfEveryModsHudIsFlaggedAndDroppingOnesOwnPasses() {
        assertEquals(1, violations(ELSEWHERE,
                List.of("            player.getHudManager().resetHud(playerRef);")).size());
        assertEquals(0, violations(ELSEWHERE, List.of(
                "            manager.resetVisibleHudComponents(playerRef);",
                "            manager.removeCustomHud(playerRef, hudKey);")).size());
    }

    @Test
    void proseInCommentsJavadocAndLiteralsNeverTripsARule() {
        assertEquals(List.of(), violations(ELSEWHERE, List.of(
                "    // never EventTitleUtil here, nor updateCustomPage(page)",
                "    /**",
                "     * {@code DurabilityOperator} and updateLegacyCustomPage( stay in prose.",
                "     */",
                "    String s = \"EventTitleUtil.showEventTitleToPlayer(\";",
                "    char quote = '\"'; int n = 1; /* EventTitleUtil */ int m = 2;",
                "    String block = \"\"\"",
                "        p.getPageManager().updateCustomPage(page)",
                "        \"\"\";")));
    }

    @Test
    void codeAfterACharacterLiteralOrAClosedCommentIsStillRead() {
        assertEquals(1, violations(ELSEWHERE,
                List.of("    char quote = '\"'; EventTitleUtil.hideEventTitleFromPlayer(p, 1.5F);")).size());
        assertEquals(1, violations(ELSEWHERE, List.of("    /* a note */ DurabilityOperator op = null;")).size());
    }

    // ==================== fixtures: prove gate A ====================

    @Test
    void aPageOpeningItselfAgainIsCountedAndAMarkedOnePasses() {
        assertEquals(1, reopens("FooPage", List.of(
                "    void answer(Player player) {",
                "        player.getPageManager().openCustomPage(ref, store, this);",
                "    }")).size());
        assertEquals(1, reopens("FooPage", List.of(
                "    void answer(Player player) {",
                "        player.getPageManager().openCustomPage(ref, store, FooPage.this);",
                "    }")).size(), "an inner class reopening its page is the same reopen");
        assertEquals(1, reopens("FooPage", List.of(
                "    void answer(Player player) {",
                "        player.getPageManager().openCustomPage(ref, store,",
                "                this);",
                "    }")).size(), "a call wrapped over two lines is still one");
        assertEquals(0, reopens("FooPage", List.of(
                "    void answer(Player player) {",
                "        // REOPEN-OK: another tab is a change of view",
                "        player.getPageManager().openCustomPage(ref, store, this);",
                "        player.getPageManager().openCustomPage(ref, store, this); // REOPEN-OK: a page turn",
                "    }")).size());
        assertEquals(1, reopens("FooPage", List.of(
                "    void answer(Player player) {",
                "        // REOPEN-OK:",
                "        player.getPageManager().openCustomPage(ref, store, this);",
                "    }")).size(), "a marker with no reason is no marker");
    }

    @Test
    void aNewCopyOfItsOwnClassCountsFromInstanceCodeOnly() {
        assertEquals(1, reopens("FooPage", List.of(
                "    private void reopen(Player player) {",
                "        if (ok) {",
                "            player.getPageManager().openCustomPage(ref, store, new FooPage(playerRef, next));",
                "        }",
                "    }")).size());
        assertEquals(1, reopens("FooPage", List.of(
                "    private final class Host implements Book.Host {",
                "        public void reopen(State next) {",
                "            player.getPageManager().openCustomPage(ref, store, new FooPage(playerRef, next));",
                "        }",
                "    }")).size(), "an inner class's method is the page's instance code");
        assertEquals(0, reopens("FooPage", List.of(
                "    public static void open(Player player, Ref<EntityStore> ref, Store<EntityStore> store) {",
                "        Runnable r = () -> {",
                "            player.getPageManager().openCustomPage(ref, store, new FooPage(playerRef));",
                "        };",
                "    }")).size(), "a static opener opens the page, it does not answer a click");
        assertEquals(0, reopens("FooPage", List.of(
                "    void back(Player player) {",
                "        player.getPageManager().openCustomPage(ref, store, new BarPage(playerRef));",
                "    }")).size(), "another page is navigation");
    }

    @Test
    void aClearingUpdateAndTheEnginesRebuildCountAndAPartialUpdatePasses() {
        assertEquals(1, reopens("FooPage", List.of("        sendUpdate(cmd, events, true);")).size());
        assertEquals(1, reopens("FooPage", List.of("        this.sendUpdate(cmd, true);")).size());
        assertEquals(0, reopens("FooPage", List.of("        sendUpdate(cmd, events, false);")).size());
        assertEquals(1, reopens("FooPage", List.of("        rebuild();")).size());
        assertEquals(1, reopens("FooPage", List.of("        this.rebuild();")).size());
        assertEquals(0, reopens("FooConfig", List.of(
                "    static void reload() {",
                "        rebuild();",
                "    }",
                "    private static void rebuild() {",
                "    }")).size(), "a class's own rebuild() is not the engine's");
        assertEquals(1, reopens("FooPage", List.of(
                "    public void rebuild() {",
                "        super.rebuild();",
                "    }")).size(), "the engine's, reached through super, still counts");
        assertEquals(0, reopens("FooPage", List.of(
                "    protected void sendUpdate(UICommandBuilder cmd, UIEventBuilder events, boolean clear) {",
                "    }",
                "    // never sendUpdate(cmd, events, true) or rebuild() here",
                "    String s = \"openCustomPage(ref, store, this)\";")).size(), "declarations and prose never count");
    }

    @Test
    void aPageOnTheEnginesTypesIsSeenAndOneOnTheBaseIsNot() {
        assertTrue(extendsAPageTypeDirectly(List.of("public final class FooPage extends InteractiveCustomUIPage<Foo> {")));
        assertTrue(extendsAPageTypeDirectly(List.of("class FooPage extends CustomUIPage {")));
        assertFalse(extendsAPageTypeDirectly(List.of("public final class FooPage extends ZigPage<Foo> {")));
        assertFalse(extendsAPageTypeDirectly(List.of("// extends InteractiveCustomUIPage<Foo>")));
    }

    @Test
    void theRatchetFailsACountOverItsCeilingAndACeilingLeftAboveItsCount() {
        Reopen one = new Reopen(3, "opens itself again", "openCustomPage(ref, store, this);");
        assertEquals(1, reopenProblems(Map.of("a/FooPage.java", List.of(one)), Map.of(), Set.of(), Set.of()).size(),
                "a new reopen in a file with no entry");
        assertEquals(0, reopenProblems(Map.of("a/FooPage.java", List.of(one)), Map.of("a/FooPage.java", 1), Set.of(),
                Set.of()).size());
        assertEquals(1, reopenProblems(Map.of("a/FooPage.java", List.of(one)), Map.of("a/FooPage.java", 2), Set.of(),
                Set.of()).size(), "a converted reopen lowers its entry");
        assertEquals(1, reopenProblems(Map.of(), Map.of("a/FooPage.java", 1), Set.of(), Set.of()).size(),
                "an entry at zero is dropped");
        assertEquals(1, reopenProblems(Map.of(), Map.of(), Set.of("a/FooPage.java"), Set.of()).size(),
                "a new page on the engine's types");
        assertEquals(1, reopenProblems(Map.of(), Map.of(), Set.of(), Set.of("a/FooPage.java")).size(),
                "a rebased page leaves the list");
    }

    // ==================== the scan ====================

    /** The violations in one file's lines; {@code relativePath} is library-root-relative, forward slashes. */
    @Nonnull
    static List<String> violations(@Nonnull String relativePath, @Nonnull List<String> lines) {
        List<String> code = blankCommentsAndLiterals(lines);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < code.size(); i++) {
            for (Rule rule : RULES) {
                if (!rule.allowedFiles().contains(relativePath) && rule.pattern().matcher(code.get(i)).find()) {
                    out.add(relativePath + ":" + (i + 1) + ": " + rule.name() + "; " + rule.fix() + ": "
                            + lines.get(i).trim());
                }
            }
        }
        return out;
    }

    // ==================== gate A: the page answers ====================

    /** One page answer that makes the page anew: its 1-based line, what it does, the line as written. */
    record Reopen(int line, @Nonnull String kind, @Nonnull String text) {
    }

    /**
     * The unmarked page answers in one file's lines that make the page anew. {@code own} is the file's class name. A
     * call is read whole, however it wraps, after comments and literals are blanked, and is placed at the line its
     * name sits on.
     */
    @Nonnull
    static List<Reopen> reopens(@Nonnull String own, @Nonnull List<String> lines) {
        String text = String.join("\n", blankCommentsAndLiterals(lines));
        boolean ownRebuild = false;
        Matcher call = PAGE_ANSWER_CALL.matcher(text);
        while (call.find()) {
            ownRebuild |= "rebuild".equals(call.group(1)) && declares(text, call.start());
        }
        List<Reopen> out = new ArrayList<>();
        call.reset();
        while (call.find()) {
            if (declares(text, call.start())) {
                continue;
            }
            List<String> args = arguments(text, call.end() - 1);
            if (args == null) {
                continue;
            }
            String last = args.get(args.size() - 1).strip();
            String kind = switch (call.group(1)) {
                case "openCustomPage" -> SELF_ARGUMENT.matcher(last).matches() ? "opens itself again"
                        : Pattern.compile("^new\\s+" + Pattern.quote(own) + "\\s*[(<]").matcher(last).find()
                                && !inStaticCode(text, call.start()) ? "opens a new copy of itself" : null;
                case "sendUpdate" -> "true".equals(last) ? "sends a clearing update" : null;
                default -> rebuildsItself(text, call.start(), args, ownRebuild) ? "rebuilds itself" : null;
            };
            if (kind == null) {
                continue;
            }
            int line = (int) text.substring(0, call.start()).chars().filter(c -> c == '\n').count();
            if (REOPEN_OK.matcher(lines.get(line)).find()
                    || line > 0 && REOPEN_OK.matcher(lines.get(line - 1)).find()) {
                continue;
            }
            out.add(new Reopen(line + 1, kind, lines.get(line).strip()));
        }
        return out;
    }

    /** Whether a class in these lines extends the engine's page types directly. */
    static boolean extendsAPageTypeDirectly(@Nonnull List<String> lines) {
        return DIRECT_PAGE_BASE.matcher(String.join("\n", blankCommentsAndLiterals(lines))).find();
    }

    /** What the two ratchets make of what the scan found ({@code counted} by file, {@code direct} the files). */
    @Nonnull
    static List<String> reopenProblems(@Nonnull Map<String, List<Reopen>> counted,
            @Nonnull Map<String, Integer> ceilings, @Nonnull Set<String> direct, @Nonnull Set<String> allowedDirect) {
        List<String> out = new ArrayList<>();
        Set<String> files = new TreeSet<>(counted.keySet());
        files.addAll(ceilings.keySet());
        for (String file : files) {
            List<Reopen> found = counted.getOrDefault(file, List.of());
            int ceiling = ceilings.getOrDefault(file, 0);
            if (found.size() == ceiling) {
                continue;
            }
            StringBuilder where = new StringBuilder();
            for (Reopen r : found) {
                where.append("\n    ").append(file).append(':').append(r.line()).append(": ").append(r.kind())
                        .append(": ").append(r.text());
            }
            out.add(file + ": " + found.size() + " page answer(s) that make the page anew against a ceiling of "
                    + ceiling + " - " + (found.size() > ceiling
                            ? "one is new: answer through refresh(ref, store), or mark a change of view; never raise"
                                    + " the ceiling"
                            : ceiling == 0 || found.isEmpty() ? "drop the entry" : "lower the entry to " + found.size())
                    + where);
        }
        for (String file : direct) {
            if (!allowedDirect.contains(file)) {
                out.add(file + ": a page class on the engine's page types; extend zc's ui/ZigPage (or a base on it)");
            }
        }
        for (String file : allowedDirect) {
            if (!direct.contains(file)) {
                out.add(file + ": no longer extends the engine's page types directly; drop it from the list");
            }
        }
        return out;
    }

    /** The call whose name starts at {@code at} is a method's declaration: a type or a modifier stands before it. */
    private static boolean declares(@Nonnull String text, int at) {
        int i = at - 1;
        while (i >= 0 && Character.isWhitespace(text.charAt(i))) {
            i--;
        }
        if (i < 0) {
            return false;
        }
        char c = text.charAt(i);
        if (c == '>') {
            return i == 0 || text.charAt(i - 1) != '-';
        }
        if (c == ']') {
            return true;
        }
        if (!Character.isJavaIdentifierPart(c)) {
            return false;
        }
        int start = i;
        while (start >= 0 && Character.isJavaIdentifierPart(text.charAt(start))) {
            start--;
        }
        return !NOT_A_TYPE.contains(text.substring(start + 1, i + 1));
    }

    /** The top-level arguments of the call whose parenthesis opens at {@code open}, or null if it never closes. */
    @Nullable
    private static List<String> arguments(@Nonnull String text, int open) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = open + 1;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
                if (depth == 0) {
                    parts.add(text.substring(start, i));
                    return parts;
                }
            } else if (c == ',' && depth == 1) {
                parts.add(text.substring(start, i));
                start = i + 1;
            }
        }
        return null;
    }

    /** A zero-argument {@code rebuild()} that is the engine's: through {@code super}, or the file declares none. */
    private static boolean rebuildsItself(@Nonnull String text, int at, @Nonnull List<String> args, boolean ownRebuild) {
        if (args.size() != 1 || !args.get(0).isBlank()) {
            return false;
        }
        String before = text.substring(0, at).stripTrailing();
        if (Pattern.compile("\\bsuper\\s*\\.$").matcher(before).find()) {
            return true;
        }
        boolean onThis = !before.endsWith(".") || Pattern.compile("\\bthis\\s*\\.$").matcher(before).find();
        return onThis && !ownRebuild;
    }

    /**
     * Whether the code at {@code at} runs in a static method or initializer: the innermost enclosing method decides,
     * a lambda, an initializer and a statement's block passed through; a type's body reached first is instance code.
     */
    private static boolean inStaticCode(@Nonnull String text, int at) {
        int depth = 0;
        for (int i = at - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == '}') {
                depth++;
            } else if (c == '{' && depth > 0) {
                depth--;
            } else if (c == '{') {
                int j = i - 1;
                while (j >= 0 && ";{}".indexOf(text.charAt(j)) < 0) {
                    j--;
                }
                String head = text.substring(j + 1, i).replaceAll("\\s+", " ").strip();
                if (head.equals("static")) {
                    return true;
                }
                if (head.isEmpty() || head.contains("->") || head.endsWith("=") || CONTROL_HEAD.matcher(head).find()) {
                    continue;
                }
                if (TYPE_HEAD.matcher(head).find()) {
                    return false;
                }
                if (head.contains("(")) {
                    return Pattern.compile("\\bstatic\\b").matcher(head).find();
                }
            }
        }
        return false;
    }

    /** The wiring root's and every module's main sources, outside any build output, in a stable order. */
    @Nonnull
    private static List<Path> mainSources(@Nonnull Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .filter(p -> {
                        String path = "/" + relative(root, p);
                        return path.contains("/src/main/java/") && !path.contains("/build/");
                    })
                    .sorted()
                    .toList();
        }
    }

    @Nonnull
    private static String relative(@Nonnull Path root, @Nonnull Path file) {
        return root.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize()).toString()
                .replace('\\', '/');
    }

    /** Blank comments, string and character literals and text blocks; comment and text-block state cross lines. */
    @Nonnull
    static List<String> blankCommentsAndLiterals(@Nonnull List<String> raw) {
        List<String> out = new ArrayList<>(raw.size());
        boolean inBlockComment = false;
        boolean inTextBlock = false;
        for (String line : raw) {
            StringBuilder code = new StringBuilder();
            int i = 0;
            while (i < line.length()) {
                char c = line.charAt(i);
                char next = i + 1 < line.length() ? line.charAt(i + 1) : '\0';
                if (inBlockComment) {
                    if (c == '*' && next == '/') {
                        inBlockComment = false;
                        i += 2;
                    } else {
                        i++;
                    }
                    continue;
                }
                if (inTextBlock) {
                    if (line.startsWith("\"\"\"", i)) {
                        inTextBlock = false;
                        i += 3;
                    } else {
                        i += c == '\\' ? 2 : 1;
                    }
                    continue;
                }
                if (c == '/' && next == '*') {
                    inBlockComment = true;
                    i += 2;
                    continue;
                }
                if (c == '/' && next == '/') {
                    break;
                }
                if (line.startsWith("\"\"\"", i)) {
                    inTextBlock = true;
                    i += 3;
                    continue;
                }
                if (c == '"' || c == '\'') {
                    i = endOfLiteral(line, i, c);
                    code.append(' ');
                    continue;
                }
                code.append(c);
                i++;
            }
            out.add(code.toString());
        }
        return out;
    }

    /** The index just past the literal {@code quote} opens at {@code start}, or the line's end if it never closes. */
    private static int endOfLiteral(@Nonnull String line, int start, char quote) {
        int i = start + 1;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == quote) {
                return i + 1;
            } else {
                i++;
            }
        }
        return line.length();
    }
}
