package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.GameObjects;
import dev.codeonigiri.milequests.data.Chapter;
import dev.codeonigiri.milequests.data.EntryType;
import dev.codeonigiri.milequests.data.Ids;
import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import dev.codeonigiri.milequests.data.QuestBook;
import dev.codeonigiri.milequests.data.QuestBook.ChapterEntry;
import dev.codeonigiri.milequests.data.Translations;
import dev.codeonigiri.milequests.progress.NextGuide;
import dev.codeonigiri.milequests.progress.Progress;
import dev.codeonigiri.milequests.progress.QuestEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static dev.codeonigiri.milequests.client.ChapterLayout.GRID;
import static dev.codeonigiri.milequests.client.ChapterLayout.NODE;

/** The quest book: chapter list, quest tree and the panel of the opened quest. */
final class QuestView extends View {
    private static final int SIDEBAR = 120;
    private static final int TOP = 20;
    private static final int CHAPTER_ROW = 22;
    private static final int CHAPTER_TOGGLE = 10;
    private static final int GUIDE_ROW = 36;
    private static final int ZOOM_MARGIN = 4;
    private static final int ZOOM_GAP = 2;
    private static final Component ZOOM_OUT = Component.literal("-");
    private static final Component ZOOM_IN = Component.literal("+");
    private static final Component CLAIMABLE = Component.literal("!");

    private String chapterId = "";
    private final Set<String> collapsed = new HashSet<>();
    private String openQuest;
    private String linking;
    private Menu menu;
    private boolean editing;
    private final TreeViewport viewport = new TreeViewport();
    private boolean centred;
    private int panelScroll;
    private int sidebarScroll;
    private boolean guideOpen;
    private int guideScroll;
    private QuestBook sidebarBook;
    private List<ChapterEntry> sidebarChapters;
    private final ChapterLayout.Cache treeLayout = new ChapterLayout.Cache();
    private final List<ChapterLayout.Node> visibleNodes = new ArrayList<>();
    private final BitSet lockedNodes = new BitSet();
    private final BitSet claimableNodes = new BitSet();
    private TooltipSnapshot tooltipSnapshot;
    private DetailLayout detailLayout;
    private GuideSnapshot guideSnapshot;
    private final InventorySnapshot guideInventory = new InventorySnapshot();

    private final TreeGesture gesture = new TreeGesture();

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        gesture.cancel();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        clearHits();
        editing &= ClientState.canEdit;
        Chapter chapter = chapter();
        g.fill(0, 0, width, height, 0xD0101014);
        boolean modal = openQuest != null || menu != null || guideOpen;
        int hoverX = modal ? -1 : mouseX;
        int hoverY = modal ? -1 : mouseY;

        boolean overZoom = !modal && chapter != null && overZoom(mouseX, mouseY);
        Quest hovered = chapter == null ? null : tree(g, chapter, overZoom ? -1 : hoverX, hoverY);
        sidebar(g, hoverX, hoverY);
        header(g, chapter, hoverX, hoverY);
        if (!modal && chapter != null) {
            zoomControls(g, mouseX, mouseY);
        }
        if (hovered != null && !modal && gesture.pressed == null) {
            tooltip(g, hovered, mouseX, mouseY);
        }
        if (openQuest != null) {
            Quest quest = ClientState.book.quests().get(openQuest);
            if (quest == null) {
                openQuest = null;
            } else {
                panel(g, quest, menu == null ? mouseX : -1, menu == null ? mouseY : -1);
            }
        }
        if (menu != null) {
            menu(g, menu, mouseX, mouseY, () -> menu = null);
        }
        if (guideOpen) {
            guide(g, mouseX, mouseY);
        }
    }

    private Chapter chapter() {
        Chapter chapter = ClientState.book.chapters().get(chapterId);
        if (chapter == null && !ClientState.book.chapters().isEmpty()) {
            chapter = sidebarChapters().get(0).chapter();
            select(chapter.id());
        }
        return chapter;
    }

    private void select(String id) {
        chapterId = id;
        centred = false;
    }

    private boolean inCanvas(double x, double y) {
        return inside(x, y, SIDEBAR, TOP, width - SIDEBAR, height - TOP);
    }

    private double canvasCenterX() {
        return (SIDEBAR + width) / 2.0;
    }

    private double canvasCenterY() {
        return (TOP + height) / 2.0;
    }

    private Quest nodeAt(double x, double y) {
        Chapter chapter = chapter();
        if (chapter == null || !inCanvas(x, y)) {
            return null;
        }
        ChapterLayout layout = treeLayout.get(ClientState.book, chapter);
        return ChapterLayout.nodeAt(layout.nodes(), viewport.worldX(x), viewport.worldY(y));
    }

    private Quest tree(GuiGraphics g, Chapter chapter, int mouseX, int mouseY) {
        ChapterLayout layout = treeLayout.get(ClientState.book, chapter);
        if (!centred) {
            centred = true;
            viewport.center(layout.centerX(), layout.centerY(), canvasCenterX(), canvasCenterY());
        }
        double left = viewport.worldX(SIDEBAR);
        double top = viewport.worldY(TOP);
        double right = viewport.worldX(width);
        double bottom = viewport.worldY(height);
        layout.visibleNodes(left, top, right, bottom, visibleNodes);
        Quest hovered = inCanvas(mouseX, mouseY)
                ? ChapterLayout.nodeAt(visibleNodes, viewport.worldX(mouseX), viewport.worldY(mouseY)) : null;
        g.enableScissor(SIDEBAR, TOP, width, height);
        edges(g, layout.edges(), left, top, right, bottom);
        g.pose().pushPose();
        g.pose().translate(viewport.offsetX(), viewport.offsetY(), 0);
        float zoom = (float) viewport.scale();
        g.pose().scale(zoom, zoom, 1);
        lockedNodes.clear();
        claimableNodes.clear();
        g.drawManaged(() -> {
            for (int i = 0; i < visibleNodes.size(); i++) {
                ChapterLayout.Node node = visibleNodes.get(i);
                Quest quest = node.quest();
                boolean done = ClientState.progress.completed.contains(quest.id());
                boolean unlocked = done || QuestEngine.isUnlocked(ClientState.progress, quest);
                boolean claimable = claimable(quest, done);
                lockedNodes.set(i, !unlocked);
                claimableNodes.set(i, claimable);
                int edge = quest.id().equals(linking) ? 0xFF6BB8FF
                        : claimable ? GOLD : done ? GOOD : unlocked ? 0xFFD8D8D8 : EDGE;
                int fill = quest == hovered ? 0xFF4A4A56 : done ? 0xFF23382A : 0xFF2C2C32;
                NodeShape.draw(g, node.shape(), node.x(), node.y(), node.size(), fill, edge);
            }
        });
        for (ChapterLayout.Node node : visibleNodes) {
            int size = node.size();
            int centerX = node.centerX();
            int centerY = node.centerY();
            if (size == NODE) {
                icon(g, Describe.icon(node.quest()), centerX - 8, centerY - 8);
            } else {
                float scale = (float) size / NODE;
                g.pose().pushPose();
                g.pose().translate(centerX, centerY, 0);
                g.pose().scale(scale, scale, 1);
                icon(g, Describe.icon(node.quest()), -8, -8);
                g.pose().popPose();
            }
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.drawManaged(() -> {
            for (int i = 0; i < visibleNodes.size(); i++) {
                ChapterLayout.Node node = visibleNodes.get(i);
                if (lockedNodes.get(i)) {
                    NodeShape.fillInterior(g, node.shape(), node.x(), node.y(), node.size(), 0xA0101014);
                }
                if (claimableNodes.get(i)) {
                    text(g, CLAIMABLE, node.x() + node.size() - 4, node.y() - 2, GOLD);
                }
            }
        });
        g.pose().popPose();
        g.pose().popPose();
        if (layout.nodes().isEmpty()) {
            text(g, Component.translatable(editing ? "milequests.empty.edit" : "milequests.empty.chapter"),
                    SIDEBAR + 10, TOP + 10, MUTED);
        }
        g.disableScissor();
        return hovered;
    }

    private static int zoomWidth() {
        return buttonWidth(ZOOM_OUT) + buttonWidth(Component.literal("300%")) + buttonWidth(ZOOM_IN) + 2 * ZOOM_GAP;
    }

    private int zoomX() {
        return width - ZOOM_MARGIN - zoomWidth();
    }

    private boolean overZoom(double x, double y) {
        return zoomX() >= SIDEBAR && inside(x, y, zoomX(), TOP + ZOOM_MARGIN, zoomWidth(), 14);
    }

    private void zoomControls(GuiGraphics g, int mouseX, int mouseY) {
        int x = zoomX();
        if (x < SIDEBAR) {
            return;
        }
        int y = TOP + ZOOM_MARGIN;
        int plusX = width - ZOOM_MARGIN - buttonWidth(ZOOM_IN);
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        x += button(g, ZOOM_OUT, x, y, mouseX, mouseY,
                () -> viewport.zoom(-1, canvasCenterX(), canvasCenterY())) + ZOOM_GAP;
        Component percent = Component.literal(Math.round(viewport.scale() * 100) + "%");
        int resetX = x + (plusX - ZOOM_GAP - x - buttonWidth(percent)) / 2;
        int resetWidth = button(g, percent, resetX, y, mouseX, mouseY,
                () -> viewport.resetZoom(canvasCenterX(), canvasCenterY()));
        button(g, ZOOM_IN, plusX, y, mouseX, mouseY, () -> viewport.zoom(1, canvasCenterX(), canvasCenterY()));
        g.pose().popPose();
        if (inside(mouseX, mouseY, resetX, y, resetWidth, 14)) {
            g.renderComponentTooltip(font(), List.of(Component.translatable("milequests.zoom.reset")), mouseX, mouseY);
        }
    }

    @SuppressWarnings("deprecation")
    private void edges(GuiGraphics g, List<ChapterLayout.Edge> edges,
            double left, double top, double right, double bottom) {
        if (edges.isEmpty()) {
            return;
        }
        int stroke = viewport.screenStroke(2);
        double padding = GraphEdge.cullPadding(stroke, viewport.scale());
        g.drawManaged(() -> {
            for (ChapterLayout.Edge edge : edges) {
                if (edge.bounds().intersects(left - padding, top - padding, right + padding, bottom + padding)) {
                    int color = ClientState.progress.completed.contains(edge.dependency()) ? 0xFF4E9E4E : 0xFF5A5A62;
                    GraphEdge.draw(viewport.screenX(edge.from().centerX()), viewport.screenY(edge.from().centerY()),
                            viewport.screenX(edge.to().centerX()), viewport.screenY(edge.to().centerY()),
                            stroke, SIDEBAR, TOP, width, height, (x1, y1, x2, y2) -> g.fill(x1, y1, x2, y2, color));
                }
            }
        });
    }

    private boolean claimable(Quest quest, boolean done) {
        if (done) {
            for (Map<String, Object> reward : quest.rewardsView()) {
                if (QuestEngine.canClaim(ClientState.progress, ClientState.claimed, quest, reward)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void tooltip(GuiGraphics g, Quest quest, int mouseX, int mouseY) {
        QuestBook book = ClientState.book;
        Progress progress = ClientState.progress;
        String locale = QuestText.locale();
        if (tooltipSnapshot == null || tooltipSnapshot.quest() != quest || tooltipSnapshot.book() != book
                || tooltipSnapshot.progress() != progress || !tooltipSnapshot.locale().equals(locale)) {
            tooltipSnapshot = new TooltipSnapshot(quest, book, progress, locale, tooltipLines(quest));
        }
        g.renderComponentTooltip(font(), tooltipSnapshot.lines(), mouseX, mouseY);
    }

    private List<Component> tooltipLines(Quest quest) {
        List<Component> lines = new ArrayList<>(3);
        lines.add(title(quest));
        String subtitle = QuestText.subtitle(quest);
        if (!subtitle.isEmpty()) {
            lines.add(Component.literal(subtitle));
        }
        boolean done = ClientState.progress.completed.contains(quest.id());
        lines.add(Component.translatable(claimable(quest, done) ? "milequests.state.claimable"
                : done ? "milequests.state.completed"
                : QuestEngine.isUnlocked(ClientState.progress, quest) ? "milequests.state.available"
                : "milequests.state.locked"));
        return lines;
    }

    private record TooltipSnapshot(Quest quest, QuestBook book, Progress progress, String locale,
            List<Component> lines) {
    }

    private static Component title(Quest quest) {
        return QuestText.title(quest.id(), quest.title());
    }

    private List<ChapterEntry> sidebarChapters() {
        if (sidebarBook != ClientState.book) {
            sidebarBook = ClientState.book;
            sidebarChapters = sidebarBook.chapterTree(collapsed);
        }
        return sidebarChapters;
    }

    private void sidebar(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(0, 0, SIDEBAR, height, PANEL);
        g.fill(SIDEBAR - 1, 0, SIDEBAR, height, EDGE);
        text(g, Component.translatable("milequests.title"), 6, 6, TEXT);
        int bottom = sidebarBottom();
        List<ChapterEntry> chapters = sidebarChapters();
        sidebarScroll = clampedSidebarScroll(chapters.size());
        g.enableScissor(0, TOP, SIDEBAR, bottom);
        if (mouseY < TOP || mouseY >= bottom) {
            mouseX = -1;
        }
        int origin = TOP - sidebarScroll;
        for (int i = sidebarScroll / CHAPTER_ROW; i < chapters.size(); i++) {
            int y = origin + i * CHAPTER_ROW;
            if (y >= bottom) {
                break;
            }
            if (y + 20 <= TOP) {
                continue;
            }
            ChapterEntry entry = chapters.get(i);
            Chapter chapter = entry.chapter();
            int toggleX = 3 + Math.min(entry.depth(), 4) * 8;
            int iconX = toggleX + CHAPTER_TOGGLE;
            boolean selected = chapter.id().equals(chapterId);
            boolean over = inside(mouseX, mouseY, 2, y, SIDEBAR - 5, 20);
            if (selected || over) {
                g.fill(2, y, SIDEBAR - 3, y + 20, selected ? 0xFF50567A : 0xFF36363E);
            }
            if (entry.hasChildren()) {
                boolean toggleOver = inside(mouseX, mouseY, toggleX, y, CHAPTER_TOGGLE, 20);
                text(g, Component.literal(collapsed.contains(chapter.id()) ? ">" : "v"),
                        toggleX + 2, y + 6, toggleOver ? TEXT : MUTED);
            }
            ItemStack icon = GameObjects.icon(Maps.str(chapter.data(), "icon"));
            icon(g, icon.isEmpty() ? Describe.fallbackIcon(Items.BOOK) : icon, iconX, y + 2);
            fitted(g, QuestText.chapter(chapter), iconX + 20, y + 6, SIDEBAR - iconX - 26, TEXT);
            int from = Math.max(TOP, y);
            int to = Math.min(bottom, y + 20);
            if (from < to) {
                hit(2, from, SIDEBAR - 5, to - from, () -> select(chapter.id()));
                if (entry.hasChildren()) {
                    hit(toggleX, from, CHAPTER_TOGGLE, to - from, () -> {
                        if (!collapsed.add(chapter.id())) {
                            collapsed.remove(chapter.id());
                        }
                        sidebarBook = null;
                    });
                }
            }
        }
        int y = origin + chapters.size() * CHAPTER_ROW;
        // Only once fully in view, so that it cannot be clicked while cut off.
        if (editing && y + 2 >= TOP && y + 16 <= bottom) {
            button(g, Component.translatable("milequests.edit.newChapter"), 4, y + 2, mouseX, mouseY,
                    () -> editChapter(null, ""));
        }
        g.disableScissor();
        if (!ClientState.team.isEmpty()) {
            fitted(g, Component.translatable("milequests.team.label", ClientState.team), 6, height - 12,
                    SIDEBAR - 10, MUTED);
        }
    }

    private void header(GuiGraphics g, Chapter chapter, int mouseX, int mouseY) {
        g.fill(SIDEBAR, 0, width, TOP, 0xE0202024);
        int right = width - 4;
        if (ClientState.canEdit) {
            Component label = Component.translatable(editing ? "milequests.edit.done" : "milequests.edit.start");
            right -= buttonWidth(label);
            button(g, label, right, 3, mouseX, mouseY, () -> {
                editing = !editing;
                linking = null;
            });
        }
        Component next = Component.translatable("milequests.guide.button");
        right -= buttonWidth(next) + 4;
        button(g, next, right, 3, mouseX, mouseY, () -> {
            guideOpen = true;
            guideScroll = 0;
            gesture.cancel();
            clearHits();
        });
        Component heading = linking != null
                ? Component.translatable("milequests.edit.linking")
                : chapter == null
                ? Component.translatable(editing ? "milequests.empty.editBook" : "milequests.empty.book")
                : QuestText.chapter(chapter);
        fitted(g, heading, SIDEBAR + 8, 6, right - SIDEBAR - 14, linking != null ? GOLD : TEXT);
        if (editing) {
            int y = height - 11;
            for (String error : ClientState.errors) {
                fitted(g, Component.literal(error.replace('\n', ' ')), SIDEBAR + 4, y, width - SIDEBAR - 8, BAD);
                y -= 10;
            }
        }
    }

    private void guide(GuiGraphics g, int mouseX, int mouseY) {
        clearHits();
        hit(0, 0, width, height, () -> guideOpen = false);

        List<NextGuide.Suggestion> suggestions = suggestions();

        int w = Math.min(330, width - 16);
        int content = Math.max(24, suggestions.size() * GUIDE_ROW);
        int h = Math.min(content + 30, height - TOP - 16);
        int x = (width - w) / 2;
        int y = TOP + (height - TOP - h) / 2;
        int top = y + 24;
        int bottom = y + h - 2;
        guideScroll = Math.max(0, Math.min(guideScroll, content + 30 - h));

        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.fill(0, 0, width, height, 0x80000000);
        frame(g, x, y, w, h, PANEL, EDGE);
        hit(x, y, w, h, () -> {
        });
        fitted(g, Component.translatable("milequests.guide.title"), x + 8, y + 8, w - 36, GOLD);
        button(g, Component.literal("x"), x + w - 21, y + 5, mouseX, mouseY, () -> guideOpen = false);
        g.fill(x + 1, y + 22, x + w - 1, y + 23, EDGE);

        g.enableScissor(x + 1, top, x + w - 1, bottom);
        if (suggestions.isEmpty()) {
            fitted(g, Component.translatable(ClientState.book.quests().isEmpty()
                    ? "milequests.empty.book" : "milequests.guide.allDone"), x + 8, top + 8, w - 16, MUTED);
        }
        int start = guideScroll / GUIDE_ROW;
        for (int i = start; i < suggestions.size(); i++) {
            int row = top + 4 + i * GUIDE_ROW - guideScroll;
            if (row >= bottom) {
                break;
            }
            guideRow(g, suggestions.get(i), x + 5, row, w - 10, top, bottom, mouseX, mouseY);
        }
        g.disableScissor();
        g.pose().popPose();
    }

    private List<NextGuide.Suggestion> suggestions() {
        var player = Minecraft.getInstance().player;
        Inventory inventory = player == null ? null : player.getInventory();
        boolean inventoryChanged = guideInventory.update(inventory);
        QuestBook book = ClientState.book;
        Progress progress = ClientState.progress;
        Set<String> claimed = ClientState.claimed;
        String locale = QuestText.locale();
        int registryGeneration = GameObjects.registryGeneration();
        if (inventoryChanged || guideSnapshot == null || guideSnapshot.book() != book
                || guideSnapshot.progress() != progress || guideSnapshot.claimed() != claimed
                || !guideSnapshot.locale().equals(locale) || guideSnapshot.registryGeneration() != registryGeneration) {
            Map<String, Long> inventoryCounts = new HashMap<>();
            Map<String, Long> submitCounts = new HashMap<>();
            List<NextGuide.Suggestion> suggestions = NextGuide.suggest(book, progress, claimed,
                    spec -> inventoryCounts.computeIfAbsent(spec, key -> countItems(inventory, key, false)),
                    spec -> submitCounts.computeIfAbsent(spec, key -> countItems(inventory, key, true)));
            guideSnapshot = new GuideSnapshot(book, progress, claimed, locale, registryGeneration, suggestions);
        }
        return guideSnapshot.suggestions();
    }

    private record GuideSnapshot(QuestBook book, Progress progress, Set<String> claimed, String locale,
            int registryGeneration, List<NextGuide.Suggestion> suggestions) {
    }

    private static final class InventorySnapshot {
        private Inventory inventory;
        private Item[] items = new Item[0];
        private int[] counts = new int[0];

        boolean update(Inventory next) {
            int size = next == null ? 0 : next.getContainerSize();
            boolean changed = inventory != next || items.length != size;
            inventory = next;
            if (items.length != size) {
                items = new Item[size];
                counts = new int[size];
            }
            for (int i = 0; i < size; i++) {
                ItemStack stack = next.getItem(i);
                Item item = stack.isEmpty() ? null : stack.getItem();
                int count = item == null ? 0 : stack.getCount();
                if (items[i] != item || counts[i] != count) {
                    items[i] = item;
                    counts[i] = count;
                    changed = true;
                }
            }
            return changed;
        }
    }

    private static long countItems(Inventory inventory, String spec, boolean submit) {
        if (inventory == null) {
            return 0;
        }
        long count = 0;
        int size = submit ? inventory.items.size() : inventory.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = submit ? inventory.items.get(i) : inventory.getItem(i);
            if (GameObjects.matches(stack, spec)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private void guideRow(GuiGraphics g, NextGuide.Suggestion suggestion, int x, int y, int w,
            int top, int bottom, int mouseX, int mouseY) {
        int from = Math.max(top, y);
        int to = Math.min(bottom, y + GUIDE_ROW - 2);
        if (from >= to) {
            return;
        }
        boolean hover = inside(mouseX, mouseY, x, from, w, to - from);
        frame(g, x, y, w, GUIDE_ROW - 2, hover ? 0xFF36363E : 0xFF2C2C32, EDGE);
        Quest quest = suggestion.quest();
        icon(g, Describe.icon(quest), x + 5, y + 9);
        int color = switch (suggestion.kind()) {
            case CLAIM_REWARD -> GOLD;
            case READY_NOW -> GOOD;
            case MAKE_PROGRESS -> 0xFF6BB8FF;
            case AVAILABLE -> MUTED;
        };
        Component badge = Component.translatable(switch (suggestion.kind()) {
            case CLAIM_REWARD -> "milequests.state.claimable";
            case READY_NOW -> "milequests.guide.ready";
            case MAKE_PROGRESS -> "milequests.guide.progress";
            case AVAILABLE -> "milequests.state.available";
        });
        int right = x + w - 5;
        int badgeWidth = font().width(badge);
        int labelX = x + 26;
        text(g, badge, right - badgeWidth, y + 3, color);
        fitted(g, title(quest), labelX, y + 3, right - badgeWidth - labelX - 5, TEXT);
        Chapter chapter = ClientState.book.chapters().get(quest.chapter());
        if (chapter != null) {
            fitted(g, QuestText.chapter(chapter), labelX, y + 13, right - labelX, MUTED);
        }
        fitted(g, guideReason(suggestion), labelX, y + 23, right - labelX, TEXT);
        hit(x, from, w, to - from, () -> {
            select(quest.chapter());
            guideOpen = false;
            openQuest = quest.id();
            panelScroll = 0;
            clearHits();
        });
    }

    private static Component guideReason(NextGuide.Suggestion suggestion) {
        if (suggestion.kind() == NextGuide.Kind.CLAIM_REWARD) {
            return Component.translatable("milequests.guide.claim");
        }
        Map<String, Object> task = suggestion.focusTask();
        if (task == null) {
            return Component.translatable("milequests.guide.tasksDone");
        }
        Component action = Describe.task(suggestion.quest().id(), task);
        long required = QuestEngine.required(task);
        long value = required - suggestion.remaining();
        boolean submit = Maps.bool(task, "consume");
        if (Maps.str(task, "type").equals("item") && suggestion.inInventory() > (submit ? 0 : value)) {
            return Component.translatable("milequests.guide.items", action, suggestion.inInventory(),
                    submit ? suggestion.remaining() : required);
        }
        if (suggestion.kind() == NextGuide.Kind.AVAILABLE && suggestion.unlocksCount() > 0) {
            return Component.translatable("milequests.guide.unlocks", action, suggestion.unlocksCount());
        }
        if (value > 0) {
            return Component.translatable("milequests.guide.taskProgress", action, value, required);
        }
        return action;
    }

    // Quest panel

    private void panel(GuiGraphics g, Quest quest, int mouseX, int mouseY) {
        clearHits();
        hit(0, 0, width, height, () -> openQuest = null);
        int w = Math.min(280, width - 16);
        int inner = w - 16;
        DetailLayout layout = detailLayout(quest, inner);
        boolean unlocked = QuestEngine.isUnlocked(ClientState.progress, quest);
        boolean done = ClientState.progress.completed.contains(quest.id());
        int content = layout.contentHeight() + (unlocked ? 0 : quest.dependenciesView().size() * 10 + 4);
        int h = Math.min(content + 30, height - 16);
        int x = (width - w) / 2;
        int y = (height - h) / 2;
        panelScroll = Math.max(0, Math.min(panelScroll, content + 30 - h));

        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.fill(0, 0, width, height, 0x80000000);
        frame(g, x, y, w, h, PANEL, EDGE);
        hit(x, y, w, h, () -> {
        });
        fitted(g, title(quest), x + 8, y + 8, inner - 20, GOLD);
        button(g, Component.literal("x"), x + w - 21, y + 5, mouseX, mouseY, () -> openQuest = null);
        g.fill(x + 1, y + 22, x + w - 1, y + 23, EDGE);

        int top = y + 24;
        int bottom = y + h - 2;
        g.enableScissor(x + 1, top, x + w - 1, bottom);
        boolean visible = mouseY >= top && mouseY < bottom;
        int mx = visible ? mouseX : -1;
        int my = visible ? mouseY : -1;
        int row = top + 4 - panelScroll;
        if (!layout.subtitle().isEmpty()) {
            if (visibleRow(row, 12, top, bottom)) {
                fitted(g, Component.literal(layout.subtitle()), x + 8, row, inner, MUTED);
            }
            row += 12;
        }
        List<FormattedCharSequence> description = layout.description();
        for (int i = Math.max(0, (top - row) / 10); i < description.size() && row + i * 10 < bottom; i++) {
            g.drawString(font(), description.get(i), x + 8, row + i * 10, TEXT, false);
        }
        row += description.size() * 10 + 4;
        if (!unlocked && !done) {
            for (String dependency : quest.dependenciesView()) {
                if (!ClientState.progress.completed.contains(dependency)) {
                    if (visibleRow(row, 10, top, bottom)) {
                        Quest required = ClientState.book.quests().get(dependency);
                        fitted(g, Component.translatable("milequests.requires",
                                required == null ? Component.literal(dependency) : title(required)),
                                x + 8, row, inner, BAD);
                    }
                    row += 10;
                }
            }
            row += 4;
        }
        if (visibleRow(row, 12, top, bottom)) {
            text(g, Component.translatable("milequests.tasks"), x + 8, row, MUTED);
        }
        row += 12;
        for (Map<String, Object> task : quest.tasksView()) {
            if (visibleRow(row, 20, top, bottom)) {
                taskRow(g, quest, task, x + 8, row, inner, unlocked && !done, mx, my, top, bottom);
            }
            row += 20;
        }
        row += 4;
        if (visibleRow(row, 12, top, bottom)) {
            text(g, Component.translatable("milequests.rewards"), x + 8, row, MUTED);
        }
        row += 12;
        for (int i = 0; i < quest.rewardsView().size() && row < bottom; i++) {
            List<Map<String, Object>> choices = layout.choices().get(i);
            int rowHeight = (1 + choices.size()) * 20;
            if (visibleRow(row, rowHeight, top, bottom)) {
                rewardRows(g, quest, quest.rewardsView().get(i), choices, x + 8, row, inner, mx, my, top, bottom);
            }
            row += rowHeight;
        }
        g.disableScissor();
        g.pose().popPose();
    }

    private static boolean visibleRow(int y, int height, int top, int bottom) {
        return y < bottom && y + height > top;
    }

    private DetailLayout detailLayout(Quest quest, int width) {
        QuestBook book = ClientState.book;
        String locale = QuestText.locale();
        if (detailLayout != null && detailLayout.book() == book && detailLayout.questId().equals(quest.id())
                && detailLayout.locale().equals(locale) && detailLayout.width() == width) {
            return detailLayout;
        }
        List<FormattedCharSequence> description = new ArrayList<>();
        for (String paragraph : QuestText.description(quest)) {
            if (paragraph.isEmpty()) {
                description.add(FormattedCharSequence.EMPTY);
            } else {
                description.addAll(font().split(Component.literal(paragraph), width));
            }
        }
        String subtitle = QuestText.subtitle(quest);
        int height = 40 + description.size() * 10 + quest.tasksView().size() * 20 + (subtitle.isEmpty() ? 0 : 12);
        List<List<Map<String, Object>>> choices = new ArrayList<>();
        for (Map<String, Object> reward : quest.rewardsView()) {
            List<Map<String, Object>> entries = Maps.str(reward, "type").equals("choice")
                    ? Maps.maps(reward, "entries") : List.of();
            choices.add(entries);
            height += (1 + entries.size()) * 20;
        }
        detailLayout = new DetailLayout(book, quest.id(), locale, width, subtitle, description, choices, height);
        return detailLayout;
    }

    void invalidateLayout() {
        detailLayout = null;
        tooltipSnapshot = null;
    }

    private record DetailLayout(QuestBook book, String questId, String locale, int width, String subtitle,
            List<FormattedCharSequence> description, List<List<Map<String, Object>>> choices, int contentHeight) {
    }

    /** A button inside the scrolled panel, clickable only where it can be seen. */
    private void rowButton(GuiGraphics g, Component label, int right, int y, int mouseX, int mouseY,
            int top, int bottom, Runnable action) {
        int x = right - buttonWidth(label);
        button(g, label, x, y + 1, mouseX, mouseY, () -> {
        });
        if (y + 15 > top && y + 1 < bottom) {
            hit(x, Math.max(top, y + 1), buttonWidth(label), Math.min(bottom, y + 15) - Math.max(top, y + 1), action);
        }
    }

    private void taskRow(GuiGraphics g, Quest quest, Map<String, Object> task, int x, int y, int width,
            boolean active, int mouseX, int mouseY, int top, int bottom) {
        icon(g, Describe.icon(task), x, y);
        long required = QuestEngine.required(task);
        boolean done = ClientState.progress.completed.contains(quest.id());
        long value = done ? required : QuestEngine.value(ClientState.progress, quest, task);
        boolean complete = value >= required;
        String type = Maps.str(task, "type");
        String status = required > 1 ? value + "/" + required : complete ? "✔" : "";
        int right = x + width;
        Runnable act = null;
        Component label = null;
        if (active && !complete && type.equals("checkbox")) {
            label = Component.translatable("milequests.action.check");
            act = () -> ClientState.send("check", "quest", quest.id(), "task", Maps.str(task, "id"));
        } else if (active && !complete && type.equals("item") && Maps.bool(task, "consume")) {
            label = Component.translatable("milequests.action.submit");
            act = () -> ClientState.send("submit", "quest", quest.id(), "task", Maps.str(task, "id"));
        }
        if (label != null) {
            rowButton(g, label, right, y, mouseX, mouseY, top, bottom, act);
            right -= buttonWidth(label) + 4;
        }
        if (!status.isEmpty()) {
            right -= font().width(status);
            text(g, Component.literal(status), right, y + 4, complete ? GOOD : TEXT);
            right -= 4;
        }
        fitted(g, Describe.task(quest.id(), task), x + 20, y + 4, right - x - 22, complete ? GOOD : TEXT);
    }

    private void rewardRows(GuiGraphics g, Quest quest, Map<String, Object> reward,
            List<Map<String, Object>> entries, int x, int y, int width, int mouseX, int mouseY, int top, int bottom) {
        String id = Maps.str(reward, "id");
        boolean claimable = QuestEngine.canClaim(ClientState.progress, ClientState.claimed, quest, reward);
        if (visibleRow(y, 20, top, bottom)) {
            boolean claimed = ClientState.claimed.contains(QuestEngine.key(quest, reward));
            icon(g, Describe.icon(reward), x, y);
            int right = x + width;
            if (claimed) {
                Component label = Component.translatable("milequests.state.claimed");
                right -= font().width(label);
                text(g, label, right, y + 4, GOOD);
            } else if (claimable && !Maps.str(reward, "type").equals("choice")) {
                Component label = Component.translatable("milequests.action.claim");
                rowButton(g, label, right, y, mouseX, mouseY, top, bottom,
                        () -> ClientState.send("claim", "quest", quest.id(), "reward", id));
                right -= buttonWidth(label);
            }
            fitted(g, Describe.reward(quest.id(), reward), x + 20, y + 4, right - x - 24, TEXT);
        }
        y += 20;
        for (int i = Math.max(0, (top - y) / 20); i < entries.size() && y + i * 20 < bottom; i++) {
            int index = i;
            int row = y + i * 20;
            Map<String, Object> entry = entries.get(i);
            icon(g, Describe.icon(entry), x + 16, row);
            int end = x + width;
            if (claimable) {
                Component label = Component.translatable("milequests.action.take");
                rowButton(g, label, end, row, mouseX, mouseY, top, bottom,
                        () -> ClientState.send("claim", "quest", quest.id(), "reward", id, "choice", index));
                end -= buttonWidth(label);
            }
            fitted(g, Describe.reward(null, entry), x + 36, row + 4, end - x - 40, MUTED);
        }
    }

    // Input

    static final class TreeGesture {
        QuestDrag pressed;
        boolean panning;

        void start(QuestDrag press) {
            pressed = press;
            panning = press == null;
        }

        void cancel() {
            pressed = null;
            panning = false;
        }
    }

    record QuestDrag(String id, double pressX, double pressY) {
        boolean isClick(double x, double y) {
            return Math.abs(x - pressX) < 4 && Math.abs(y - pressY) < 4;
        }

        long gridOffsetX(TreeViewport viewport, double x) {
            return Math.round(viewport.worldDelta(x - pressX) / GRID);
        }

        long gridOffsetY(TreeViewport viewport, double y) {
            return Math.round(viewport.worldDelta(y - pressY) / GRID);
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (openQuest != null || menu != null || guideOpen) {
            return button == 0 ? press(x, y) : back();
        }
        if (button == 0 && press(x, y)) {
            return true;
        }
        if (chapter() != null && overZoom(x, y)) {
            return true;
        }
        Quest node = nodeAt(x, y);
        boolean canvas = inCanvas(x, y);
        if (linking != null) {
            if (node != null && button == 0) {
                toggleDependency(node.id());
                return true;
            }
            if (button == 1) {
                linking = null;
                return true;
            }
        }
        if (button == 1 && editing) {
            openMenu(x, y, node);
            return true;
        }
        if (canvas && (button == 0 || button == 2)) {
            gesture.start(button == 0 && node != null ? new QuestDrag(node.id(), x, y) : null);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (gesture.panning) {
            viewport.pan(dx, dy);
            return true;
        }
        return gesture.pressed != null;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        QuestDrag drag = gesture.pressed;
        gesture.cancel();
        Quest quest = drag == null ? null : ClientState.book.quests().get(drag.id());
        if (quest == null) {
            return false;
        }
        if (drag.isClick(x, y)) {
            if (editing) {
                editQuest(quest);
            } else {
                openQuest = drag.id();
                panelScroll = 0;
            }
        } else if (editing) {
            Map<String, Object> data = Maps.copy(quest.data());
            data.put("x", quest.x() + drag.gridOffsetX(viewport, x));
            data.put("y", quest.y() + drag.gridOffsetY(viewport, y));
            saveQuest(quest, quest.data(), data);
        }
        return true;
    }

    @Override
    public boolean scroll(double x, double y, double amount) {
        if (menu != null) {
            return true;
        } else if (guideOpen) {
            guideScroll -= (int) (amount * 18);
        } else if (openQuest != null) {
            panelScroll -= (int) (amount * 16);
        } else if (x < SIDEBAR) {
            sidebarScroll -= (int) (amount * CHAPTER_ROW);
        } else if (inCanvas(x, y) && chapter() != null) {
            if (centred && gesture.pressed == null) {
                viewport.zoom(amount, x, y);
            }
        } else {
            return false;
        }
        return true;
    }

    @Override
    public boolean back() {
        if (guideOpen) {
            guideOpen = false;
        } else if (menu != null) {
            menu = null;
        } else if (openQuest != null) {
            openQuest = null;
        } else if (linking != null) {
            linking = null;
        } else {
            return false;
        }
        return true;
    }

    // Editing

    /** Where the chapter list ends, above the team label if there is one. */
    private int sidebarBottom() {
        return height - (ClientState.team.isEmpty() ? 0 : 14);
    }

    private int clampedSidebarScroll(int chapters) {
        int content = chapters * CHAPTER_ROW + (editing ? 18 : 0);
        return Math.max(0, Math.min(sidebarScroll, content - (sidebarBottom() - TOP)));
    }

    private void openMenu(double mouseX, double mouseY, Quest node) {
        int x = (int) mouseX;
        int y = (int) mouseY;
        Menu next = new Menu(x, y);
        String locale = QuestText.locale();
        Component translate = Component.translatable("milequests.edit.translate", locale);
        if (node != null) {
            next.add(Component.translatable("milequests.edit.quest"), () -> editQuest(node))
                    .add(translate, () -> editTranslation(locale, field -> Translations.questKey(node.id(), field),
                            List.of("title", "subtitle", "description")))
                    .add(Component.translatable("milequests.edit.view"), () -> openQuest = node.id())
                    .add(Component.translatable("milequests.edit.link"), () -> linking = node.id())
                    .add(Component.translatable("milequests.edit.deleteQuest"),
                            () -> confirm(x, y, () -> ClientState.send("deleteQuest", "id", node.id())));
        } else if (x < SIDEBAR) {
            List<ChapterEntry> chapters = sidebarChapters();
            int index = (y - TOP + clampedSidebarScroll(chapters.size())) / CHAPTER_ROW;
            if (y < TOP || y >= sidebarBottom() || index >= chapters.size()) {
                return;
            }
            Chapter chapter = chapters.get(index).chapter();
            next.add(Component.translatable("milequests.edit.chapter"), () -> editChapter(chapter, chapter.parent()))
                    .add(Component.translatable("milequests.edit.newSubChapter"), () -> editChapter(null, chapter.id()))
                    .add(translate, () -> editTranslation(locale, field -> Translations.chapterKey(chapter.id()),
                            List.of("title")))
                    .add(Component.translatable("milequests.edit.deleteChapter"),
                            () -> confirm(x, y, () -> ClientState.send("deleteChapter", "id", chapter.id())));
        } else if (chapter() != null) {
            int gridX = (int) Math.round(viewport.worldX(mouseX) / GRID);
            int gridY = (int) Math.round(viewport.worldY(mouseY) / GRID);
            next.add(Component.translatable("milequests.edit.newQuest"), () -> newQuest(gridX, gridY));
        } else {
            return;
        }
        menu = next;
    }

    private void editTranslation(String locale, Function<String, String> key, List<String> names) {
        Map<String, String> translations = ClientState.book.translations(locale);
        Map<String, String> base = new LinkedHashMap<>();
        Map<String, Object> initial = new LinkedHashMap<>();
        List<EntryType.Field> fields = new ArrayList<>();
        for (String name : names) {
            String translationKey = key.apply(name);
            String text = translations.getOrDefault(translationKey, "");
            base.put(translationKey, text);
            boolean lines = name.equals("description");
            fields.add(new EntryType.Field(name, lines ? EntryType.Kind.LINES : EntryType.Kind.TEXT, null));
            if (!text.isEmpty()) {
                initial.put(name, lines ? List.of(text.split("\\n", -1)) : text);
            }
        }
        ClientState.show(new FormView(this, Component.translatable("milequests.edit.translate", locale), fields, initial,
                data -> {
                    Map<String, String> updates = new LinkedHashMap<>();
                    for (String name : names) {
                        String translationKey = key.apply(name);
                        String text = name.equals("description")
                                ? String.join("\n", Maps.strings(data, name)) : Maps.str(data, name);
                        if (!text.equals(base.get(translationKey))) {
                            updates.put(translationKey, text);
                        }
                    }
                    if (!updates.isEmpty()) {
                        ClientState.send("saveTranslations", "locale", locale, "base", base, "data", updates);
                    }
                }));
    }

    private void confirm(int x, int y, Runnable action) {
        menu = new Menu(x, y)
                .add(Component.translatable("milequests.edit.confirmDelete"), action)
                .add(Component.translatable("milequests.edit.cancel"), () -> {
                });
    }

    private void toggleDependency(String dependency) {
        Quest quest = ClientState.book.quests().get(linking);
        linking = null;
        if (quest == null || quest.id().equals(dependency)) {
            return;
        }
        List<String> dependencies = quest.dependencies();
        if (!dependencies.remove(dependency)) {
            dependencies.add(dependency);
        }
        Map<String, Object> data = Maps.copy(quest.data());
        data.put("dependencies", dependencies);
        saveQuest(quest, quest.data(), data);
    }

    private static void saveQuest(Quest quest, Map<String, Object> base, Map<String, Object> data) {
        ClientState.send("saveQuest", "chapter", quest.chapter(), "id", quest.id(), "base", base, "data", data);
    }

    private void newQuest(int x, int y) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("title", "");
        data.put("x", (long) x);
        data.put("y", (long) y);
        data.put("tasks", new ArrayList<>(List.of(EntryType.TASKS.get("checkbox").create())));
        editQuest(new Quest(Ids.random(), chapter().id(), data));
    }

    private void editQuest(Quest quest) {
        Map<String, Object> base = ClientState.book.quests().containsKey(quest.id()) ? quest.data() : null;
        List<EntryType.Field> fields = List.of(
                new EntryType.Field("title", EntryType.Kind.TEXT, ""),
                new EntryType.Field("subtitle", EntryType.Kind.TEXT, ""),
                new EntryType.Field("icon", EntryType.Kind.ITEM, ""),
                new EntryType.Field("shape", EntryType.Kind.SHAPE, Quest.DEFAULT_SHAPE),
                new EntryType.Field("size", EntryType.Kind.DECIMAL, Quest.DEFAULT_SIZE),
                new EntryType.Field("description", EntryType.Kind.LINES, null),
                new EntryType.Field("tasks", EntryType.Kind.TASKS, null),
                new EntryType.Field("rewards", EntryType.Kind.QUEST_REWARDS, null));
        ClientState.show(new FormView(this, Component.translatable("milequests.edit.quest"), fields,
                Maps.copy(quest.data()), data -> saveQuest(quest, base, data)));
    }

    private void editChapter(Chapter chapter, String parentId) {
        String id = chapter == null ? Ids.random() : chapter.id();
        Map<String, Object> initial = chapter == null ? new LinkedHashMap<>() : Maps.copy(chapter.data());
        if (chapter == null) {
            initial.put("order", (long) ClientState.book.chapters().size());
            initial.put("parent", parentId);
        }
        Map<String, Component> parents = new LinkedHashMap<>();
        parents.put("", Component.translatable("milequests.edit.topLevel"));
        Map<String, String> paths = new HashMap<>();
        for (ChapterEntry entry : ClientState.book.chapterTree(Set.of())) {
            Chapter parent = entry.chapter();
            String title = QuestText.chapter(parent).getString();
            String path = entry.depth() == 0 ? title : paths.get(parent.parent()) + " / " + title;
            paths.put(parent.id(), path);
            if (Ids.isValid(parent.id()) && !ClientState.book.createsChapterCycle(id, parent.id())) {
                parents.put(parent.id(), Component.literal(path));
            }
        }
        List<EntryType.Field> fields = List.of(
                new EntryType.Field("title", EntryType.Kind.TEXT, ""),
                new EntryType.Field("icon", EntryType.Kind.ITEM, ""),
                new EntryType.Field("order", EntryType.Kind.NUMBER, 0L),
                new EntryType.Field("parent", EntryType.Kind.CHAPTER_PARENT, null));
        ClientState.show(new FormView(this, Component.translatable("milequests.edit.chapter"), fields, initial, parents,
                data -> {
                    Set<String> seen = new HashSet<>();
                    String ancestor = Maps.str(data, "parent");
                    while (!ancestor.isEmpty() && seen.add(ancestor)) {
                        if (collapsed.remove(ancestor)) {
                            sidebarBook = null;
                        }
                        Chapter parent = ClientState.book.chapters().get(ancestor);
                        ancestor = parent == null ? "" : parent.parent();
                    }
                    select(id);
                    ClientState.send("saveChapter", "id", id,
                            "base", chapter == null ? null : chapter.data(), "data", data);
                }));
    }
}
