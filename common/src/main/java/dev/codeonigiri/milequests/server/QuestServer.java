package dev.codeonigiri.milequests.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.codeonigiri.milequests.GameObjects;
import dev.codeonigiri.milequests.MileQuests;
import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.data.QuestStore;
import dev.codeonigiri.milequests.data.Translations;
import dev.codeonigiri.milequests.importer.BetterQuestingImporter;
import dev.codeonigiri.milequests.importer.FtbQuestsImporter;
import dev.codeonigiri.milequests.importer.ImportResult;
import dev.codeonigiri.milequests.net.Messages;
import dev.codeonigiri.milequests.progress.Progress;
import dev.codeonigiri.milequests.progress.ProgressData;
import dev.codeonigiri.milequests.progress.QuestEngine;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.StatType;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;

/** Quest detection, rewards, editing and syncing for one running server. */
public final class QuestServer {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final MinecraftServer server;
    private final BiConsumer<ServerPlayer, byte[]> sender;
    private final Path configDir;
    private final Path questRoot;
    private final QuestStore store;
    private final Path progressFile;
    private final ProgressData data;
    private final Map<String, Messages.Decoder> decoders = new HashMap<>();
    private final Set<String> outdated = new HashSet<>();
    private final BookSync bookSync = new BookSync();
    private final Map<UUID, Boolean> progressPermissions = new HashMap<>();
    private List<KillTasks> killTasks;
    private boolean unsaved;
    private int ticks;

    public QuestServer(MinecraftServer server, Path configDir, BiConsumer<ServerPlayer, byte[]> sender) {
        this.server = server;
        this.sender = sender;
        this.configDir = configDir;
        this.questRoot = configDir.resolve(MileQuests.MOD_ID).resolve("quests");
        this.store = new QuestStore(questRoot);
        this.progressFile = server.getWorldPath(new LevelResource(MileQuests.MOD_ID)).resolve("progress.json");
        this.data = loadProgress(progressFile);
        store.reload();
        refreshBookState();
    }

    private static ProgressData loadProgress(Path file) {
        if (!Files.exists(file)) {
            return new ProgressData();
        }
        try {
            ProgressData loaded = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), ProgressData.class);
            return loaded != null ? loaded : new ProgressData();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void save() {
        if (!unsaved) {
            return;
        }
        try {
            Files.createDirectories(progressFile.getParent());
            QuestStore.writeAtomically(progressFile, GSON.toJson(data));
            unsaved = false;
        } catch (IOException e) {
            MileQuests.LOGGER.error("Could not save quest progress", e);
        }
    }

    public void stop() {
        save();
        bookSync.clear();
        progressPermissions.clear();
    }

    public void tick() {
        ticks++;
        if (ticks % 40 == 10 && store.reloadIfChanged()) {
            bookChanged();
        }
        if (ticks % 20 == 0) {
            server.getPlayerList().getPlayers().forEach(this::detect);
        }
        if (ticks % 600 == 0) {
            save();
        }
        if (!outdated.isEmpty()) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (outdated.contains(player.getStringUUID())) {
                    sendProgress(player);
                }
            }
            outdated.clear();
        }
    }

    public void join(ServerPlayer player) {
        logout(player);
        sendBook(player);
        sendProgress(player);
    }

    public void logout(ServerPlayer player) {
        bookSync.forget(player.getUUID());
        progressPermissions.remove(player.getUUID());
        decoders.remove(player.getStringUUID());
        outdated.remove(player.getStringUUID());
    }

    private void bookChanged() {
        refreshBookState();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendBook(player);
            outdated.add(player.getStringUUID());
        }
    }

    private void refreshBookState() {
        killTasks = KillTasks.index(store.book());
        bookSync.update(store.book(), store.errors());
        store.errors().forEach(error -> MileQuests.LOGGER.warn("Quest file not loaded: {}", error));
    }

    private void send(ServerPlayer player, Map<String, Object> message) {
        Messages.encode(message).forEach(chunk -> sender.accept(player, chunk));
    }

    private void sendBook(ServerPlayer player) {
        sendBook(player, canEdit(player));
    }

    private void sendBook(ServerPlayer player, boolean editor) {
        UUID id = player.getUUID();
        bookSync.send(id, editor, chunk -> sender.accept(player, chunk));
        if (!editor && Boolean.TRUE.equals(progressPermissions.get(id))) {
            progressPermissions.remove(id);
        }
    }

    private void sendProgress(ServerPlayer player) {
        String id = player.getStringUUID();
        UUID uuid = player.getUUID();
        boolean editor = canEdit(player);
        Progress progress = data.progressOf(id);
        Set<String> claimed = QuestEngine.claimedRewards(store.book(), progress, data.claimedBy(id));
        ProgressData.Team team = data.teamOf(id);
        Map<String, Object> message = Messages.of("progress",
                "tasks", progress.tasks,
                "completed", List.copyOf(progress.completed),
                "claimed", List.copyOf(claimed),
                "team", team == null ? "" : team.name,
                "canEdit", editor);
        if (editor && !Boolean.TRUE.equals(progressPermissions.get(uuid)) && !store.errors().isEmpty()) {
            message.put("errors", store.errors());
        }
        send(player, message);
        progressPermissions.put(uuid, editor);
    }

    public void open(ServerPlayer player) {
        UUID id = player.getUUID();
        boolean editor = canEdit(player);
        boolean needsBook = bookSync.needsSync(id, editor);
        if (needsBook) {
            sendBook(player, editor);
        }
        if (needsBook || outdated.contains(player.getStringUUID())
                || !Boolean.valueOf(editor).equals(progressPermissions.get(id))) {
            sendProgress(player);
            outdated.remove(player.getStringUUID());
        }
        send(player, Messages.of("open"));
    }

    private boolean canEdit(ServerPlayer player) {
        return player.hasPermissions(2) || server.isSingleplayerOwner(player.getGameProfile());
    }

    // Detection

    private void detect(ServerPlayer player) {
        if (player.isSpectator()) {
            return;
        }
        Progress progress = data.progressOf(player.getStringUUID());
        Map<String, Long> itemCounts = new HashMap<>();
        boolean changed = false;
        for (Quest quest : store.book().quests().values()) {
            if (!QuestEngine.isActive(progress, quest)) {
                continue;
            }
            for (Map<String, Object> task : quest.tasksView()) {
                if (QuestEngine.value(progress, quest, task) >= QuestEngine.required(task)) {
                    continue;
                }
                long value = switch (Maps.str(task, "type")) {
                    case "item" -> Maps.bool(task, "consume") ? 0
                            : itemCounts.computeIfAbsent(Maps.str(task, "item"), spec -> countItems(player, spec));
                    case "dimension" -> inDimension(player, task) ? 1 : 0;
                    case "location" -> atLocation(player, task) ? 1 : 0;
                    case "stat" -> stat(player, Maps.str(task, "stat"));
                    default -> 0;
                };
                changed |= QuestEngine.raise(progress, quest, task, value);
            }
        }
        update(player, progress, changed);
    }

    public void kill(ServerPlayer player, LivingEntity entity) {
        if (killTasks.isEmpty()) {
            return;
        }
        Progress progress = data.progressOf(player.getStringUUID());
        boolean changed = false;
        for (KillTasks entry : killTasks) {
            Quest quest = entry.quest();
            if (!QuestEngine.isActive(progress, quest)) {
                continue;
            }
            for (Map<String, Object> task : entry.tasks()) {
                long current = QuestEngine.value(progress, quest, task);
                if (current < QuestEngine.required(task) && GameObjects.matches(entity.getType(), Maps.str(task, "entity"))) {
                    changed |= QuestEngine.raise(progress, quest, task, current + 1);
                }
            }
        }
        if (changed) {
            update(player, progress, true);
        }
    }

    /** Completes what can be completed and marks everyone who shares this progress for a resync. */
    private void update(ServerPlayer player, Progress progress, boolean changed) {
        List<Quest> completed = QuestEngine.complete(store.book(), progress);
        if (!changed && completed.isEmpty()) {
            return;
        }
        unsaved = true;
        for (ServerPlayer member : sharing(player)) {
            outdated.add(member.getStringUUID());
            for (Quest quest : completed) {
                send(member, Messages.of("completed", "quest", quest.id(), "title", quest.title()));
            }
        }
    }

    private List<ServerPlayer> sharing(ServerPlayer player) {
        ProgressData.Team team = data.teamOf(player.getStringUUID());
        if (team == null) {
            return List.of(player);
        }
        return server.getPlayerList().getPlayers().stream()
                .filter(other -> team.members.containsKey(other.getStringUUID()))
                .toList();
    }

    private static long countItems(ServerPlayer player, String spec) {
        long count = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (GameObjects.matches(stack, spec)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static boolean inDimension(ServerPlayer player, Map<String, Object> task) {
        return player.level().dimension().location().equals(GameObjects.id(Maps.str(task, "dimension")));
    }

    private static boolean atLocation(ServerPlayer player, Map<String, Object> task) {
        double radius = Math.max(0, Maps.decimal(task, "radius", 1));
        return inDimension(player, task) && player.distanceToSqr(
                Maps.decimal(task, "x", 0) + 0.5,
                Maps.decimal(task, "y", 0),
                Maps.decimal(task, "z", 0) + 0.5) <= radius * radius;
    }

    /** A custom stat such as {@code minecraft:jump}, or {@code <stat type>/<id>} for the others. */
    private static long stat(ServerPlayer player, String spec) {
        int slash = spec.indexOf('/');
        if (slash > 0) {
            ResourceLocation typeId = GameObjects.id(spec.substring(0, slash));
            StatType<?> type = typeId == null ? null : BuiltInRegistries.STAT_TYPE.get(typeId);
            if (type != null) {
                return stat(player, type, GameObjects.id(spec.substring(slash + 1)));
            }
        }
        return stat(player, Stats.CUSTOM, GameObjects.id(spec));
    }

    private static <T> long stat(ServerPlayer player, StatType<T> type, ResourceLocation id) {
        if (id == null || !type.getRegistry().containsKey(id)) {
            return 0;
        }
        Stat<T> stat = type.get(type.getRegistry().get(id));
        return player.getStats().getValue(stat);
    }

    // Client requests

    public void receive(ServerPlayer player, byte[] chunk) {
        // Only editors send anything bigger than a quest and entry id.
        int limit = canEdit(player) ? Messages.MAX_SIZE : 4096;
        decoders.computeIfAbsent(player.getStringUUID(), key -> new Messages.Decoder()).accept(chunk, limit, message -> {
            try {
                handle(player, message);
            } catch (IllegalArgumentException | UncheckedIOException e) {
                player.sendSystemMessage(Component.literal("MileQuests: " + e.getMessage()));
                sendBook(player);
            }
        });
    }

    private void handle(ServerPlayer player, Map<String, Object> message) {
        switch (Maps.str(message, "type")) {
            case "open" -> open(player);
            case "submit" -> submit(player, message);
            case "check" -> check(player, message);
            case "claim" -> claim(player, message);
            case "saveChapter", "saveQuest", "deleteChapter", "deleteQuest", "saveTranslations" -> edit(player, message);
            default -> MileQuests.LOGGER.warn("Unknown message from {}", player.getGameProfile().getName());
        }
    }

    private static Map<String, Object> entry(List<Map<String, Object>> entries, String id) {
        return entries.stream().filter(entry -> Maps.str(entry, "id").equals(id)).findFirst().orElse(null);
    }

    private void submit(ServerPlayer player, Map<String, Object> message) {
        Quest quest = store.book().quests().get(Maps.str(message, "quest"));
        Progress progress = data.progressOf(player.getStringUUID());
        if (quest == null || !QuestEngine.isActive(progress, quest)) {
            return;
        }
        Map<String, Object> task = entry(quest.tasksView(), Maps.str(message, "task"));
        if (task == null || !Maps.str(task, "type").equals("item") || !Maps.bool(task, "consume")) {
            return;
        }
        long have = QuestEngine.value(progress, quest, task);
        long missing = QuestEngine.required(task) - have;
        long taken = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (taken < missing && GameObjects.matches(stack, Maps.str(task, "item"))) {
                int amount = (int) Math.min(stack.getCount(), missing - taken);
                stack.shrink(amount);
                taken += amount;
            }
        }
        update(player, progress, QuestEngine.raise(progress, quest, task, have + taken));
    }

    private void check(ServerPlayer player, Map<String, Object> message) {
        Quest quest = store.book().quests().get(Maps.str(message, "quest"));
        Progress progress = data.progressOf(player.getStringUUID());
        if (quest == null || !QuestEngine.isActive(progress, quest)) {
            return;
        }
        Map<String, Object> task = entry(quest.tasksView(), Maps.str(message, "task"));
        if (task != null && Maps.str(task, "type").equals("checkbox")) {
            update(player, progress, QuestEngine.raise(progress, quest, task, 1));
        }
    }

    private void claim(ServerPlayer player, Map<String, Object> message) {
        Quest quest = store.book().quests().get(Maps.str(message, "quest"));
        if (quest == null) {
            return;
        }
        String id = player.getStringUUID();
        Progress progress = data.progressOf(id);
        Map<String, Object> reward = entry(quest.rewardsView(), Maps.str(message, "reward"));
        if (reward == null || !QuestEngine.canClaim(progress, data.claimedBy(id), quest, reward)) {
            return;
        }
        Map<String, Object> choice = null;
        if (Maps.str(reward, "type").equals("choice")) {
            List<Map<String, Object>> entries = Maps.maps(reward, "entries");
            int index = (int) Maps.num(message, "choice", -1);
            if (index < 0 || index >= entries.size()) {
                return;
            }
            choice = entries.get(index);
        }
        String key = QuestEngine.key(quest, reward);
        data.claimedBy(id).add(key);
        if (Maps.bool(reward, "team")) {
            progress.teamClaimed.add(key);
        }
        unsaved = true;
        sharing(player).forEach(member -> outdated.add(member.getStringUUID()));
        switch (Maps.str(reward, "type")) {
            case "choice" -> give(player, choice);
            case "random" -> roll(player, reward);
            default -> give(player, reward);
        }
    }

    private void roll(ServerPlayer player, Map<String, Object> reward) {
        List<Map<String, Object>> entries = Maps.maps(reward, "entries");
        long total = entries.stream().mapToLong(e -> Math.max(0, Maps.num(e, "weight", 1))).sum();
        if (total <= 0) {
            return;
        }
        for (long roll = 0; roll < Math.min(64, Maps.num(reward, "rolls", 1)); roll++) {
            long pick = ThreadLocalRandom.current().nextLong(total);
            for (Map<String, Object> entry : entries) {
                pick -= Math.max(0, Maps.num(entry, "weight", 1));
                if (pick < 0) {
                    give(player, entry);
                    break;
                }
            }
        }
    }

    private void give(ServerPlayer player, Map<String, Object> reward) {
        switch (Maps.str(reward, "type")) {
            case "item" -> {
                ItemStack stack = GameObjects.stack(Maps.str(reward, "item"));
                long left = Math.min(Maps.num(reward, "count", 1), 64 * 36);
                while (!stack.isEmpty() && left > 0) {
                    ItemStack part = stack.copy();
                    part.setCount((int) Math.min(left, part.getMaxStackSize()));
                    left -= part.getCount();
                    if (!player.getInventory().add(part)) {
                        player.drop(part, false);
                    }
                }
            }
            case "xp" -> {
                int amount = (int) Maps.num(reward, "amount", 0);
                if (Maps.bool(reward, "levels")) {
                    player.giveExperienceLevels(amount);
                } else {
                    player.giveExperiencePoints(amount);
                }
            }
            case "command" -> server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(2).withSuppressedOutput(),
                    Maps.str(reward, "command").replace("{player}", player.getGameProfile().getName()));
            default -> MileQuests.LOGGER.warn("Unknown reward type: {}", Maps.str(reward, "type"));
        }
    }

    private void edit(ServerPlayer player, Map<String, Object> message) {
        if (!canEdit(player)) {
            return;
        }
        if (store.reloadIfChanged()) {
            bookChanged();
        }
        String id = Maps.str(message, "id");
        @SuppressWarnings("unchecked")
        Map<String, Object> content = message.get("data") instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
        switch (Maps.str(message, "type")) {
            case "saveChapter" -> {
                store.requireChapterUnchanged(id, message.get("base"));
                store.saveChapter(id, content);
            }
            case "saveQuest" -> {
                store.requireQuestUnchanged(id, message.get("base"));
                store.saveQuest(Maps.str(message, "chapter"), id, content);
            }
            case "saveTranslations" -> {
                String locale = Maps.str(message, "locale");
                store.requireTranslationsUnchanged(locale, message.get("base"));
                store.saveTranslations(locale, Translations.strings(content));
            }
            case "deleteChapter" -> store.deleteChapter(id);
            default -> store.deleteQuest(id);
        }
        bookChanged();
    }

    // Commands

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher,
            java.util.function.Supplier<QuestServer> current) {
        dispatcher.register(Commands.literal(MileQuests.MOD_ID)
                .then(Commands.literal("open").executes(context -> {
                    current.get().open(context.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("reload").requires(source -> source.hasPermission(2)).executes(context -> {
                    QuestServer quests = current.get();
                    quests.store.reload();
                    quests.bookChanged();
                    QuestBook book = quests.store.book();
                    context.getSource().sendSuccess(() -> Component.translatable("milequests.reloaded",
                            book.chapters().size(), book.quests().size()), false);
                    quests.store.errors().forEach(error -> context.getSource().sendFailure(Component.literal(error)));
                    return 1;
                }))
                .then(Commands.literal("import").requires(source -> source.hasPermission(2))
                        .then(importCommand(current, "ftbquests", "ftbquests/quests", FtbQuestsImporter::importFrom))
                        .then(importCommand(current, "betterquesting", "betterquesting/DefaultQuests.json",
                                BetterQuestingImporter::importFrom)))
                .then(Commands.literal("lang").requires(source -> source.hasPermission(2))
                        .then(Commands.literal("export")
                                .executes(context -> current.get().exportTranslations(context.getSource(), Translations.DEFAULT_LOCALE))
                                .then(Commands.argument("locale", StringArgumentType.word())
                                        .executes(context -> current.get().exportTranslations(context.getSource(),
                                                StringArgumentType.getString(context, "locale")))))
                        .then(Commands.literal("missing")
                                .then(Commands.argument("locale", StringArgumentType.word())
                                        .executes(context -> current.get().missingTranslations(context.getSource(),
                                                StringArgumentType.getString(context, "locale"))))))
                .then(Commands.literal("team")
                        .then(Commands.literal("create")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(context -> current.get().team(context, "create"))))
                        .then(Commands.literal("invite")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(context -> current.get().team(context, "invite"))))
                        .then(Commands.literal("join")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(context -> current.get().team(context, "join"))))
                        .then(Commands.literal("leave")
                                .executes(context -> current.get().team(context, "leave")))));
    }

    @FunctionalInterface
    private interface Importer {
        ImportResult run(Path source, Path root) throws IOException;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> importCommand(
            java.util.function.Supplier<QuestServer> current, String name, String defaultPath, Importer importer) {
        return Commands.literal(name)
                .executes(context -> {
                    QuestServer quests = current.get();
                    return quests.importQuests(context.getSource(), quests.configDir.resolve(defaultPath).toString(), importer);
                })
                .then(Commands.argument("path", StringArgumentType.greedyString())
                        .executes(context -> current.get().importQuests(context.getSource(),
                                StringArgumentType.getString(context, "path"), importer)));
    }

    private int importQuests(CommandSourceStack source, String path, Importer importer) {
        ImportResult result;
        try {
            if (path.startsWith("\"") && path.endsWith("\"") && path.length() >= 2) {
                path = path.substring(1, path.length() - 1);
            }
            result = importer.run(Path.of(path), questRoot);
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            source.sendFailure(Component.translatable("milequests.import.failed", e.getMessage()));
            return 0;
        }
        store.reload();
        bookChanged();
        source.sendSuccess(() -> Component.translatable("milequests.import.done", result.chapters(), result.quests()), false);
        if (!result.warnings().isEmpty()) {
            try {
                result.writeReport(questRoot);
                source.sendSuccess(() -> Component.translatable("milequests.import.report", result.warnings().size(),
                        questRoot.resolve(ImportResult.REPORT).toString()), false);
            } catch (IOException e) {
                source.sendFailure(Component.translatable("milequests.import.report_failed", e.getMessage()));
                MileQuests.LOGGER.warn("Could not write quest import report: {}", result.warnings(), e);
            }
        }
        return 1;
    }

    private int exportTranslations(CommandSourceStack source, String locale) {
        try {
            if (store.reloadIfChanged()) {
                bookChanged();
            }
            QuestStore.TranslationExport result = store.exportTranslations(locale);
            bookChanged();
            source.sendSuccess(() -> Component.translatable("milequests.lang.exported",
                    result.added(), result.total(), result.file().toString()), false);
            return 1;
        } catch (IllegalArgumentException | UncheckedIOException e) {
            source.sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
    }

    private int missingTranslations(CommandSourceStack source, String locale) {
        try {
            if (store.reloadIfChanged()) {
                bookChanged();
            }
            int missing = store.missingTranslations(locale);
            source.sendSuccess(() -> Component.translatable("milequests.lang.missing", locale, missing), false);
            return 1;
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
    }

    private int team(CommandContext<CommandSourceStack> context, String action) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String id = player.getStringUUID();
        String playerName = player.getGameProfile().getName();
        Set<String> affected = new HashSet<>();
        affected.add(id);
        try {
            ProgressData.Team team;
            switch (action) {
                case "create" -> team = data.create(StringArgumentType.getString(context, "name"), id, playerName);
                case "join" -> team = data.join(StringArgumentType.getString(context, "name"), id, playerName);
                case "leave" -> team = data.leave(id);
                default -> {
                    ServerPlayer invited = EntityArgument.getPlayer(context, "player");
                    data.invite(id, invited.getStringUUID());
                    team = data.teamOf(id);
                    String name = team.name;
                    invited.sendSystemMessage(Component.translatable("milequests.team.invited", playerName, name));
                }
            }
            affected.addAll(team.members.keySet());
            String name = team.name;
            context.getSource().sendSuccess(
                    () -> Component.translatable("milequests.team." + action, name), false);
        } catch (IllegalStateException e) {
            context.getSource().sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
        unsaved = true;
        outdated.addAll(affected);
        return 1;
    }
}
