package com.ziggfreed.common.asset;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The load-ORDER edges between framework stores, which nothing else can assert.
 *
 * <p>A store is registered with a {@code loadsAfter} list or without one, and the registry iterates
 * an unordered map, so two stores with no edge between them fold in whatever order that map hands
 * out. Where one store's content is written in another's vocabulary, that is a coin flip a server
 * pays for at boot: a pass reads the dependent content while the vocabulary is half there, and the
 * result is a warning about a name that arrives milliseconds later.
 *
 * <p>Each edge below exists because the arrow really points that way, and the assertion is a source
 * scan because the alternative is standing up the engine's asset registry for one array argument.
 */
class FrameworkStoreOrderTest {

    private static final Path REGISTRAR = Path.of("src", "main", "java", "com", "ziggfreed",
            "common", "asset", "FrameworkAssetRegistrar.java");

    /** {dependent store, the store it must load after, why}; one dependent may need several. */
    private static final List<String[]> REQUIRED_EDGES = List.of(
            new String[]{"QuestGeneratorAsset", "QuestAsset",
                    "a generated child is resolved against its Base out of the quest store"},
            new String[]{"ZcDialogueAsset", "DialogueFragmentAsset",
                    "a conversation splices the shared option groups it names as it is read, so a group "
                            + "that has not loaded yet drops its lines out of the screen silently"},
            new String[]{"ZcDialogueAsset", "DialogueExtensionAsset",
                    "a conversation splices the extension lines that land on it as it is read, so it "
                            + "reads them in one pass instead of waiting for a re-splice"},
            new String[]{"ShopEntryGeneratorAsset", "ShopEntryAsset",
                    "a generated offer is decoded against its Base out of the offer store, so a "
                            + "generator that folds first writes a whole family inheriting nothing"},
            new String[]{"TrackPickGeneratorAsset", "TrackPickAsset",
                    "a generated pick is decoded against its Base out of the pick store, so a generator "
                            + "that folds first writes no tree node at all until the picks load again"},
            new String[]{"QuestGeneratorAsset", "GeneratorRowAsset",
                    "an axis may walk a set of generator rows, so a generator that folds first writes that "
                            + "family empty and has to be expanded again when the rows land"},
            new String[]{"ShopEntryGeneratorAsset", "GeneratorRowAsset",
                    "an axis may walk a set of generator rows, so a generator that folds first writes that "
                            + "family empty and has to be expanded again when the rows land"},
            new String[]{"TrackPickGeneratorAsset", "GeneratorRowAsset",
                    "an axis may walk a set of generator rows, so a generator that folds first writes that "
                            + "family empty and has to be expanded again when the rows land"},
            new String[]{"TrackSourceGeneratorAsset", "TrackSourceAsset",
                    "a generated source is decoded against its Base out of the source store, so a generator "
                            + "that folds first pays none of its family until the sources load again"},
            new String[]{"TrackSourceGeneratorAsset", "GeneratorRowAsset",
                    "an axis may walk a set of generator rows, so a generator that folds first writes that "
                            + "family empty and has to be expanded again when the rows land"},
            new String[]{"AchievementGeneratorAsset", "AchievementAsset",
                    "a generated achievement is decoded against its Base out of the achievement files, so a "
                            + "generator that folds first writes a family inheriting nothing"},
            new String[]{"AchievementGeneratorAsset", "GeneratorRowAsset",
                    "an axis may walk a set of generator rows, so a generator that folds first writes that "
                            + "family empty and has to be expanded again when the rows land"},
            new String[]{"TitleGeneratorAsset", "TitleAsset",
                    "a generated title is decoded against its Base (a skeleton title) out of the title files, so "
                            + "a generator that folds first writes no title of its family"},
            new String[]{"TitleGeneratorAsset", "GeneratorRowAsset",
                    "an axis may walk a set of generator rows, so a generator that folds first writes that "
                            + "family empty and has to be expanded again when the rows land"},
            new String[]{"BonusRowGeneratorAsset", "BonusRowAsset",
                    "a generated bonus row is decoded against its Base (a switched-off skeleton) out of the row "
                            + "files, so a generator that folds first writes no row of its family"},
            new String[]{"BonusRowGeneratorAsset", "GeneratorRowAsset",
                    "an axis may walk a set of generator rows, so a generator that folds first writes that "
                            + "family empty and has to be expanded again when the rows land"},
            new String[]{"AchievementAsset", "CalendarEventAsset",
                    "a yearly achievement's Occurrence names a calendar event, so an achievement fold "
                            + "that runs first finds no event and makes no yearly copy until the next fold"},
            new String[]{"ReputationAsset", "ReputationGroup",
                    "the native groups' gain stats are made as the groups load, and only this store's edge "
                            + "before the items and effects puts the groups ahead of them in every pack"});

    /**
     * {store, an engine store it must load BEFORE, why}: its last argument array (the {@code loadsBefore} one) names
     * the second.
     */
    private static final List<String[]> REQUIRED_BEFORE = List.of(
            new String[]{"TrackAsset", "Item",
                    "a track's fold makes its own gain stat, and an item's stat lines naming a stat not loaded yet are "
                            + "dropped as it decodes"},
            new String[]{"TrackAsset", "EntityEffect",
                    "a track's fold makes its own gain stat, and an effect naming a stat not loaded yet fails to load"},
            new String[]{"ReputationAsset", "Item",
                    "a reputation's gain stat is made as its native group loads, and an item's stat lines naming a "
                            + "stat not loaded yet are dropped as it decodes"},
            new String[]{"ReputationAsset", "EntityEffect",
                    "a reputation's gain stat is made as its native group loads, and an effect naming a stat not "
                            + "loaded yet fails to load"});

    @Test
    void everyStoreThatMakesStatsLoadsBeforeTheItemsAndEffects() throws IOException {
        String source = strip(Files.readString(REGISTRAR, StandardCharsets.UTF_8));
        for (String[] edge : REQUIRED_BEFORE) {
            String call = registerStoreCall(source, edge[0]);
            int last = call.lastIndexOf("new Class<?>[]{");
            assertTrue(last >= 0 && call.substring(last).contains(edge[1] + ".class"),
                    () -> edge[0] + " must be registered loadsBefore " + edge[1] + ": " + edge[2]
                            + ". Its registerStore call reads: " + call);
        }
    }

    @Test
    void everyDeclaredStoreOrderingEdgeIsRegistered() throws IOException {
        assertTrue(Files.isRegularFile(REGISTRAR), "missing " + REGISTRAR.toAbsolutePath());
        String source = strip(Files.readString(REGISTRAR, StandardCharsets.UTF_8));

        for (String[] edge : REQUIRED_EDGES) {
            String dependent = edge[0];
            String prerequisite = edge[1];
            String call = registerStoreCall(source, dependent);
            assertTrue(call.contains(prerequisite + ".class"),
                    () -> dependent + " must be registered loadsAfter " + prerequisite + ": "
                            + edge[2] + ". Its registerStore call reads: " + call);
        }
    }

    /**
     * The argument list of the {@code registerStore} call for {@code assetClass}, whitespace
     * collapsed. Cut at the first {@code );}, so the comment block introducing the NEXT store is
     * never mistaken for part of this one.
     */
    private static String registerStoreCall(String source, String assetClass) {
        String opener = "AssetStoreRegistrar.registerStore(";
        int at = source.indexOf(opener + assetClass + ".class,");
        assertTrue(at >= 0, () -> "no registerStore call found for " + assetClass);
        int from = at + opener.length();
        int end = source.indexOf(");", from);
        return end < 0 ? source.substring(from) : source.substring(from, end);
    }

    /** Drop comments and collapse whitespace, so a wrapped call reads as one line. */
    private static String strip(String source) {
        String noBlocks = source.replaceAll("(?s)/\\*.*?\\*/", " ");
        String noLines = noBlocks.replaceAll("(?m)//.*$", " ");
        return noLines.replaceAll("\\s+", " ");
    }
}
