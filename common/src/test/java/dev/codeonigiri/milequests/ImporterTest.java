package dev.codeonigiri.milequests;

import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.data.QuestStore;
import dev.codeonigiri.milequests.importer.BetterQuestingImporter;
import dev.codeonigiri.milequests.importer.FtbQuestsImporter;
import dev.codeonigiri.milequests.importer.ImportResult;
import dev.codeonigiri.milequests.importer.SnbtParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImporterTest {
    @TempDir
    Path temporary;

    @Test
    void parsesFtbSnbt() {
        Map<String, Object> value = SnbtParser.parse("""
                # pack comment
                {
                    "a.b": 'it\\'s fine' // line comment
                    quoted: "line\\nnext"
                    ints: [I; +1, -2, 3s]
                    longs: [L; -10L]
                    flags: [B; 1b, 0b]
                    trailing: [true false,]
                    nested: {key: minecraft:stone}
                    scale: .5f
                    ratio: -1.2e-2D
                }
                """);
        assertEquals("it's fine", value.get("a.b"));
        assertEquals("line\nnext", value.get("quoted"));
        assertEquals(List.of(1L, -2L, 3L), value.get("ints"));
        assertEquals(List.of(-10L), value.get("longs"));
        assertEquals(List.of(1L, 0L), value.get("flags"));
        assertEquals(List.of(true, false), value.get("trailing"));
        assertEquals(Map.of("key", "minecraft:stone"), value.get("nested"));
        assertEquals(0.5, value.get("scale"));
        assertEquals(-0.012, value.get("ratio"));
        assertTrue(SnbtParser.parse("{}").isEmpty());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> SnbtParser.parse("{ a: ['unterminated"))
                .getMessage().contains("line 1"));
        assertThrows(IllegalArgumentException.class, () -> SnbtParser.parse("{} {}"));
    }

    @Test
    void importsFtbQuestsAndReportsConversionLosses() throws IOException {
        Path source = temporary.resolve("pack/config/ftbquests/quests");
        Path root = temporary.resolve("milequests");
        write(source.resolve("../../../kubejs/assets/kubejs/lang/en_us.json").normalize(),
                "{\"pack.key\":\"A pack &alanguage entry&r\"}");
        write(source.resolve("lang/en_us.snbt"), """
                {
                    chapter.AA.title: "First chapter"
                    quest.A0.title: "First quest"
                    quest.A0.quest_subtitle: "Subtitle"
                    quest.A0.quest_desc: ["first" "" "{pack.key}" "last"]
                    task.C0.title: "Confirm"
                    reward.C1.title: "Welcome gift"
                }
                """);
        write(source.resolve("data.snbt"), "{default_consume_items:true, default_reward_team:true}");
        write(source.resolve("chapters/start.snbt"), """
                {
                    id:"AA"
                    order_index:3
                    icon:{id:"minecraft:book"}
                    quests:[
                        {
                            id:"A0", x:0.5d, y:-1.0d, icon:"minecraft:oak_log"
                            dependencies:["B0" "missing" "B0"]
                            tasks:[
                                {id:"C0", type:"checkmark"}
                                {type:"item", count:4L, item:{id:"itemfilters:tag",tag:{value:"minecraft:logs"}}}
                                {type:"item", consume_items:"false", item:"minecraft:bread"}
                                {type:"kill", entity:"minecraft:zombie", value:3}
                                {type:"dimension", dimension:"minecraft:the_nether"}
                                {type:"location", dimension:"minecraft:overworld", position:[I; 1,2,3], size:[I; 3,3,3]}
                                {type:"stat", stat:"minecraft:jump", value:5}
                                {type:"custom"}
                            ]
                            rewards:[
                                {id:"C1", type:"item", item:"minecraft:bread", count:2}
                                {type:"xp", xp:42}
                                {type:"xp_levels", xp_levels:3}
                                {type:"command", command:"say @p finished", elevate_perms:true}
                                {type:"random", table_id:10L}
                                {type:"choice", table_id:"000000000000000A"}
                                {type:"loot", table_id:10L}
                                {type:"random", table_id:"not-found"}
                                {type:"custom"}
                            ]
                        }
                        { id:"B0", title:"Other quest", x:0.5d, y:-1.0d, dependencies:["A0"] }
                    ]
                }
                """);
        write(source.resolve("reward_tables/table.snbt"), """
                {
                    id:"000000000000000A", loot_size:2
                    rewards:[
                        { item:"minecraft:diamond", weight:0.5f }
                        { type:"xp", xp:10 }
                    ]
                }
                """);
        ImportResult result = FtbQuestsImporter.importFrom(source, root);
        assertEquals(1, result.chapters());
        assertEquals(2, result.quests());
        QuestBook book = load(root);
        var chapter = book.chapters().get("ftb-aa");
        assertEquals("First chapter", chapter.title());
        assertEquals(3, chapter.order());
        assertEquals("minecraft:book", chapter.data().get("icon"));
        Quest quest = book.quests().get("ftb-a0");
        assertEquals("First quest", quest.title());
        assertEquals("Subtitle", quest.data().get("subtitle"));
        assertEquals("minecraft:oak_log", quest.data().get("icon"));
        assertEquals(List.of("first", "", "A pack language entry", "last"), quest.data().get("description"));
        assertEquals(1, quest.x());
        assertEquals(-2, quest.y());
        assertEquals(List.of("ftb-b0"), quest.dependencies());
        assertEquals(List.of(), book.quests().get("ftb-b0").dependencies());
        assertEquals(2, book.quests().get("ftb-b0").x());
        var tasks = quest.tasks();
        assertEquals(List.of("checkbox", "item", "item", "kill", "dimension", "location", "stat"), types(tasks));
        assertEquals("Confirm", tasks.get(0).get("title"));
        assertEquals("#minecraft:logs", tasks.get(1).get("item"));
        assertEquals(4L, tasks.get(1).get("count"));
        assertEquals(true, tasks.get(1).get("consume"));
        assertEquals(false, tasks.get(2).get("consume"));
        assertEquals(3L, tasks.get(3).get("count"));
        assertEquals("minecraft:the_nether", tasks.get(4).get("dimension"));
        assertEquals(2.0, tasks.get(5).get("x"));
        assertEquals(1.5, tasks.get(5).get("radius"));
        assertEquals("minecraft:jump", tasks.get(6).get("stat"));
        var rewards = quest.rewards();
        assertEquals(List.of("item", "xp", "xp", "command", "random", "choice", "random"), types(rewards));
        assertEquals("Welcome gift", rewards.get(0).get("title"));
        assertEquals(true, rewards.get(0).get("team"));
        assertEquals(42L, rewards.get(1).get("amount"));
        assertEquals(true, rewards.get(2).get("levels"));
        assertEquals("say {player} finished", rewards.get(3).get("command"));
        assertEquals(2L, rewards.get(4).get("rolls"));
        var entries = Maps.maps(rewards.get(5), "entries");
        assertEquals(List.of("item", "xp"), types(entries));
        assertEquals(500L, entries.get(0).get("weight"));
        assertEquals(1000L, entries.get(1).get("weight"));
        for (String warning : List.of("missing dependency", "duplicate dependency", "cycle",
                "missing reward table", "unsupported task type", "unsupported reward type", "overlapping")) {
            assertTrue(result.warnings().stream().anyMatch(value -> value.contains(warning)), warning);
        }
        result.writeReport(root);
        assertTrue(Files.readString(root.resolve(ImportResult.REPORT)).contains("Imported 1 chapters and 2 quests"));
        assertTrue(Files.readString(root.resolve(ImportResult.REPORT)).contains("unsupported reward type"));
    }

    @Test
    void importsFtbQuestAppearanceAndResolvesDefaults() throws IOException {
        Path source = temporary.resolve("ftbquests");
        Path root = temporary.resolve("milequests");
        write(source.resolve("data.snbt"), "{default_quest_shape: hexagon}");
        write(source.resolve("chapters/start.snbt"), """
                {
                    default_quest_shape: circle
                    quests: [
                        { id: "A0", shape: rsquare, size: 1.5f }
                        { id: "A1", shape: default, size: 9 }
                        { id: "A2", size: .2d }
                        { id: "A3", shape: unsupported, size: "invalid" }
                        { id: "A4", shape: square, size: 1 }
                    ]
                }
                """);
        write(source.resolve("chapters/next.snbt"),
                "{default_quest_shape: default, quests: [{id: \"A5\"}]}");

        ImportResult result = FtbQuestsImporter.importFrom(source, root);
        var quests = load(root).quests();
        assertEquals("rsquare", quests.get("ftb-a0").shape());
        assertEquals(1.5, quests.get("ftb-a0").size());
        assertEquals("circle", quests.get("ftb-a1").shape());
        assertEquals(3.0, quests.get("ftb-a1").size());
        assertEquals("circle", quests.get("ftb-a2").shape());
        assertEquals(0.5, quests.get("ftb-a2").size());
        assertEquals("square", quests.get("ftb-a3").shape());
        assertEquals(1.0, quests.get("ftb-a3").size());
        assertFalse(quests.get("ftb-a4").data().containsKey("shape"));
        assertFalse(quests.get("ftb-a4").data().containsKey("size"));
        assertEquals("hexagon", quests.get("ftb-a5").shape());
        assertFalse(quests.get("ftb-a5").data().containsKey("size"));
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("unsupported quest shape unsupported")));
    }

    @Test
    void inheritsFtbQuestSizesFromChapterThenGlobalDefaults() throws IOException {
        Path source = temporary.resolve("ftbquests");
        Path root = temporary.resolve("milequests");
        write(source.resolve("data.snbt"), "{default_quest_size: 2.5d}");
        write(source.resolve("chapters/chapter_size.snbt"), """
                {
                    default_quest_size: 1.75d
                    quests: [
                        { id: "A0" }
                        { id: "A1", size: 0.0d }
                        { id: "A2", size: 1.25d }
                    ]
                }
                """);
        write(source.resolve("chapters/global_size.snbt"), """
                {
                    default_quest_size: -1
                    quests: [{ id: "A3" } { id: "A4", size: 0.0d }]
                }
                """);
        write(source.resolve("chapters/no_chapter_size.snbt"), "{quests: [{id: \"A5\", size: -1}]}");

        FtbQuestsImporter.importFrom(source, root);
        var quests = load(root).quests();
        assertEquals(1.75, quests.get("ftb-a0").size());
        assertEquals(1.75, quests.get("ftb-a1").size());
        assertEquals(1.25, quests.get("ftb-a2").size());
        assertEquals(2.5, quests.get("ftb-a3").size());
        assertEquals(2.5, quests.get("ftb-a4").size());
        assertEquals(2.5, quests.get("ftb-a5").size());
    }

    @Test
    void honorsFtbChapterAndRewardTypeDefaultsAndConvertsKillTagsAndPlayerPlaceholders() throws IOException {
        Path root = temporary.resolve("milequests");
        Path source = temporary.resolve("ftbquests");
        write(source.resolve("data.snbt"), """
                {
                    default_consume_items: true
                    default_reward_team: true
                    default_reward_team_by_type: {"ftbquests:item": false, "ftbquests:xp_levels": false}
                }
                """);
        write(source.resolve("chapters/override.snbt"), """
                {
                    id:"a", consume_items:"false"
                    quests:[{
                        id:"b"
                        tasks:[
                            {type:"item", item:"minecraft:bread"}
                            {type:"item", item:"minecraft:carrot", consume_items:"true"}
                            {type:"kill", entity:"minecraft:zombie", entityTypeTag:"minecraft:undead", value:4}
                            {type:"kill", entityTypeTag:"#minecraft:raiders"}
                            {type:"kill", entity:"minecraft:creeper", entityTypeTag:""}
                        ]
                        rewards:[
                            {item:"minecraft:bread"}
                            {item:"minecraft:carrot", team_reward:"true"}
                            {type:"xp", xp:5}
                            {type:"xp_levels", xp_levels:1}
                            {type:"command", command:"say {p} @p @p[distance=..2]", elevate_perms:true}
                        ]
                    }]
                }
                """);
        write(source.resolve("chapters/inherit.snbt"), """
                {id:"c", consume_items:"default", quests:[{id:"d", tasks:[{type:"item", item:"minecraft:bread"}]}]}
                """);
        FtbQuestsImporter.importFrom(source, root);
        QuestBook book = load(root);
        Quest quest = book.quests().get("ftb-b");
        assertEquals(false, quest.tasks().get(0).get("consume"));
        assertEquals(true, quest.tasks().get(1).get("consume"));
        assertEquals(true, book.quests().get("ftb-d").tasks().get(0).get("consume"));
        assertEquals("#minecraft:undead", quest.tasks().get(2).get("entity"));
        assertEquals(4L, quest.tasks().get(2).get("count"));
        assertEquals("#minecraft:raiders", quest.tasks().get(3).get("entity"));
        assertEquals("minecraft:creeper", quest.tasks().get(4).get("entity"));
        assertEquals(List.of(false, true, true, false, true),
                quest.rewards().stream().map(reward -> reward.get("team")).toList());
        assertEquals("say {player} {player} @p[distance=..2]", quest.rewards().get(4).get("command"));
    }

    @Test
    void rollsBackChaptersAndQuestsWhenAWriteFails() throws IOException {
        Path root = temporary.resolve("milequests");
        Path source = temporary.resolve("ftbquests");
        Path existing = root.resolve("chapters/ftb-one/chapter.toml");
        write(existing, "title = \"Existing chapter\"\n");
        write(source.resolve("chapters/a.snbt"), """
                {id:"one", quests:[{id:"first", title:"Would have been written"}]}
                """);
        write(source.resolve("chapters/b.snbt"), """
                {id:"two", quests:[{id:"second", title:"\\ud800"}]}
                """);

        assertThrows(CharacterCodingException.class, () -> FtbQuestsImporter.importFrom(source, root));
        assertEquals("title = \"Existing chapter\"\n", Files.readString(existing));
        try (var paths = Files.walk(root)) {
            assertEquals(List.of("chapters", "chapters/ftb-one", "chapters/ftb-one/chapter.toml"),
                    paths.skip(1).map(root::relativize).map(Path::toString).sorted().toList());
        }
    }

    @Test
    void importsTypedBetterQuestingDatabaseAndKeepsFirstQuestPlacement() throws IOException {
        Path source = temporary.resolve("betterquesting");
        Path root = temporary.resolve("milequests");
        write(source.resolve("DefaultQuests.json"), """
                {
                  "questLines:9": {
                    "0:10": {"lineID:3":7,"order:3":0,
                      "properties:10":{"betterquesting:10":{"name:8":"§aFirst chapter","icon:10":{"id:8":"minecraft:book"}}},
                      "quests:9":{"0:10":{"id:3":23,"x:3":48,"y:3":-24}}},
                    "1:10":{"lineID:3":8,"order:3":1,
                      "quests:9":{"0:10":{"id:3":23,"x:3":24,"y:3":0}}}
                  },
                  "questDatabase:9": {
                    "0:10": {"questID:3":23,"preRequisites:11":[24],
                      "properties:10":{"betterquesting:10":{
                        "name:8":"Quest 23","desc:8":"First line\\nSecond line",
                        "icon:10":{"id:8":"minecraft:stone"},"partysinglereward:1":1
                      }},
                      "tasks:9":[
                        {"taskID:8":"bq_standard:retrieval","consume:1":1,
                          "requiredItems:9":{"0:10":{"id:8":"minecraft:stone","Count:3":2},"1:10":{"id:8":"minecraft:dirt","Count:3":3}}},
                        {"taskID:8":"bq_standard:checkbox"},
                        {"taskID:8":"bq_standard:hunt","target:8":"minecraft:zombie","required:3":7},
                        {"taskID:8":"bq_standard:location","dimension:3":-1,"posX:3":10,"posY:3":12,"posZ:3":25,"range:3":4},
                        {"taskID:8":"bq_standard:location","dimension:3":1,"range:3":0},
                        {"taskID:8":"bq_standard:location","dimension:3":0,"range:3":-1},
                        {"taskID:8":"bq_standard:location","dimension:3":42,"range:3":0},
                        {"taskID:8":"addon:unsupported"}
                      ],
                      "rewards:9":[
                        {"rewardID:8":"bq_standard:item","rewards:9":[{"id:8":"minecraft:apple","Count:3":3}]},
                        {"rewardID:8":"bq_standard:xp","amount:3":5,"isLevels:1":1},
                        {"rewardID:8":"bq_standard:command","command:8":"/say VAR_NAME has a reward"},
                        {"rewardID:8":"bq_standard:choice","choices:9":[{"id:8":"minecraft:bread"},{"id:8":"minecraft:carrot"}]},
                        {"rewardID:8":"addon:unsupported"}
                      ]},
                    "1:10":{"questID:3":24}
                  }
                }
                """);
        ImportResult result = BetterQuestingImporter.importFrom(source, root);
        assertEquals(3, result.chapters());
        assertEquals(2, result.quests());
        QuestBook book = load(root);
        assertEquals("First chapter", book.chapters().get("bq-7").title());
        assertEquals("minecraft:book", book.chapters().get("bq-7").data().get("icon"));
        assertTrue(book.chapters().get("bq-8").quests().isEmpty());
        Quest quest = book.quests().get("bq-23");
        assertEquals("Quest 23", quest.title());
        assertEquals("minecraft:stone", quest.data().get("icon"));
        assertEquals(List.of("First line", "Second line"), quest.data().get("description"));
        assertEquals(2, quest.x());
        assertEquals(-1, quest.y());
        assertEquals(List.of("bq-24"), quest.dependencies());
        assertEquals("bq-unassigned", book.quests().get("bq-24").chapter());
        var tasks = quest.tasks();
        assertEquals(List.of("item", "item", "checkbox", "kill", "location", "dimension", "dimension"), types(tasks));
        assertEquals(2L, tasks.get(0).get("count"));
        assertEquals(true, tasks.get(0).get("consume"));
        assertEquals(3L, tasks.get(1).get("count"));
        assertEquals("minecraft:zombie", tasks.get(3).get("entity"));
        assertEquals(7L, tasks.get(3).get("count"));
        assertEquals("minecraft:the_nether", tasks.get(4).get("dimension"));
        assertEquals(4L, tasks.get(4).get("radius"));
        assertEquals(10L, tasks.get(4).get("x"));
        assertEquals("minecraft:the_end", tasks.get(5).get("dimension"));
        assertEquals("minecraft:overworld", tasks.get(6).get("dimension"));
        var rewards = quest.rewards();
        assertEquals(List.of("item", "xp", "command", "choice"), types(rewards));
        assertEquals(3L, rewards.get(0).get("count"));
        assertEquals(5L, rewards.get(1).get("amount"));
        assertEquals(true, rewards.get(1).get("levels"));
        assertEquals(true, rewards.get(1).get("team"));
        assertEquals("/say {player} has a reward", rewards.get(2).get("command"));
        assertEquals(2, Maps.maps(rewards.get(3), "entries").size());
        for (String warning : List.of("also referenced", "unknown legacy dimension", "unsupported task type",
                "unsupported reward type", "Unassigned quests")) {
            assertTrue(result.warnings().stream().anyMatch(value -> value.contains(warning)), warning);
        }
    }

    @Test
    void importsFtbChapterGroupsAndResolvesRemappedParentIds() throws IOException {
        Path source = temporary.resolve("ftbquests");
        Path root = temporary.resolve("milequests");
        write(root.resolve("chapters/ftb-group-ab/chapter.toml"), "title = \"Existing chapter\"\n");
        write(source.resolve("chapter_groups.snbt"), """
                {chapter_groups:[
                    {id:"AB", title:"Fallback", order_index:8}
                    {id:"CD", title:"Empty group", order_index:2}
                ]}
                """);
        write(source.resolve("lang/en_us.snbt"), "{chapter_group.AB.title:\"Localized group\"}");
        write(source.resolve("chapters/a.snbt"), "{id:\"a\", group:\"ab\", order_index:3, quests:[{id:\"q\"}]}");
        write(source.resolve("chapters/b.snbt"), "{id:\"b\", group:\"AB\", order_index:1}");
        write(source.resolve("chapters/c.snbt"), "{id:\"c\", group:\"unknown\", order_index:5}");
        ImportResult result = FtbQuestsImporter.importFrom(source, root);
        QuestBook book = load(root);
        assertEquals(5, result.chapters());
        assertFalse(result.warnings().stream().anyMatch(warning -> warning.contains("flattened")));
        assertEquals("Existing chapter", book.chapters().get("ftb-group-ab").title());
        assertEquals("Localized group", book.chapters().get("ftb-group-ab-2").title());
        assertEquals("Empty group", book.chapters().get("ftb-group-cd").title());
        assertEquals("ftb-group-ab-2", book.chapters().get("ftb-a").parent());
        assertEquals("", book.chapters().get("ftb-c").parent());
        assertEquals("ftb-a", book.quests().get("ftb-q").chapter());
        assertEquals(List.of("ftb-group-ab", "ftb-group-cd", "ftb-c", "ftb-group-ab-2", "ftb-b", "ftb-a"),
                book.chapterTree(Set.of()).stream().map(entry -> entry.chapter().id()).toList());
    }

    @Test
    void importsFtbGroupWithoutSkippingChapterWithMatchingFilename() throws IOException {
        Path source = temporary.resolve("ftbquests");
        Path root = temporary.resolve("milequests");
        write(source.resolve("chapter_groups.snbt"), "{chapter_groups:[{id:\"AB\", title:\"Group\"}]}");
        write(source.resolve("chapters/group-ab.snbt"),
                "{title:\"Chapter\", group:\"AB\", quests:[{id:\"quest\"}]}");

        ImportResult result = FtbQuestsImporter.importFrom(source, root);
        QuestBook book = load(root);
        assertEquals(2, result.chapters());
        assertEquals("Group", book.chapters().get("ftb-group-ab").title());
        assertEquals("Chapter", book.chapters().get("ftb-group-ab-2").title());
        assertEquals("ftb-group-ab", book.chapters().get("ftb-group-ab-2").parent());
        assertEquals("ftb-group-ab-2", book.quests().get("ftb-quest").chapter());
        assertFalse(result.warnings().stream().anyMatch(warning -> warning.contains("duplicate chapter ID")));
    }

    @Test
    void handlesEmptyAndInvalidSourcesWithoutWritingChapters() throws IOException {
        Path root = temporary.resolve("milequests");
        Path source = temporary.resolve("ftbquests");
        Files.createDirectories(source.resolve("chapters"));
        Path json = temporary.resolve("DefaultQuests.json");
        write(json, "{\"questLines:9\": {}, \"questDatabase:9\": {}}");
        var ftb = FtbQuestsImporter.importFrom(source, root);
        var bq = BetterQuestingImporter.importFrom(json, root);
        assertEquals(0, ftb.chapters());
        assertEquals(0, bq.quests());
        assertFalse(ftb.warnings().isEmpty());
        assertFalse(bq.warnings().isEmpty());
        assertFalse(Files.exists(root));
        write(source.resolve("chapters/a-valid.snbt"), "{id:\"a\"}");
        write(source.resolve("chapters/z-broken.snbt"), "{id:");
        write(json, "{\"questDatabase:9\":");
        assertTrue(assertThrows(IOException.class, () -> FtbQuestsImporter.importFrom(source, root))
                .getMessage().contains("z-broken.snbt"));
        assertThrows(IOException.class, () -> BetterQuestingImporter.importFrom(json, root));
        assertFalse(Files.exists(root));
    }

    @Test
    void importingDoesNotOverwriteExistingChapterOrQuestIds() throws IOException {
        Path root = temporary.resolve("milequests");
        Path source = temporary.resolve("ftbquests");
        write(root.resolve("chapters/ftb-a/chapter.toml"), "title = \"Existing chapter\"\n");
        write(root.resolve("chapters/other/ftb-b.toml"), "title = \"Existing quest\"\n");
        write(source.resolve("chapters/test.snbt"), "{id:\"a\", title:\"New chapter\", quests:[{id:\"b\",title:\"New quest\"}]}");
        ImportResult result = FtbQuestsImporter.importFrom(source, root);
        QuestBook book = load(root);
        assertEquals("Existing chapter", book.chapters().get("ftb-a").title());
        assertEquals("Existing quest", book.quests().get("ftb-b").title());
        assertEquals("New chapter", book.chapters().get("ftb-a-2").title());
        assertEquals("New quest", book.quests().get("ftb-b-2").title());
        assertEquals(2, result.warnings().stream().filter(value -> value.contains("already in use")).count());
    }

    private static QuestBook load(Path root) {
        QuestStore store = new QuestStore(root);
        store.reload();
        assertEquals(List.of(), store.errors());
        return store.book();
    }

    private static List<String> types(List<Map<String, Object>> entries) {
        return entries.stream().map(entry -> Maps.str(entry, "type")).toList();
    }

    private static void write(Path file, String contents) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, contents);
    }
}
