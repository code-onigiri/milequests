package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.GameObjects;
import dev.codeonigiri.milequests.data.EntryType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

final class RegistryPicker extends View {
    private static final int ROW = 24;
    private static final int LIST_TOP = 54;
    private static final Map<EntryType.Kind, List<Choice>> CACHED_CHOICES = new EnumMap<>(EntryType.Kind.class);
    private static String cachedLanguage;
    private static int cachedRegistryGeneration;
    private static int cachedPickerRevision;

    private record Choice(String id, String name, ItemStack icon, String index) {
        Choice(String id, String name, ItemStack icon) {
            this(id, name, icon, PickerSearch.index(id, name));
        }
    }

    private final View parent;
    private final Component title;
    private final String current;
    private final boolean allowClear;
    private final Consumer<String> select;
    private final List<Choice> choices;
    private final EditBox search;
    private List<Choice> results;
    private int first;
    private int selected = -1;

    RegistryPicker(View parent, Component title, EntryType.Kind kind, String current, boolean allowClear,
            Consumer<String> select) {
        this.parent = parent;
        this.title = title;
        this.current = current;
        this.allowClear = allowClear;
        this.select = select;
        choices = choices(kind);
        results = choices;
        search = new EditBox(font(), 0, 0, 1, 18, message("search"));
        search.setMaxLength(1024);
        search.setHint(message("search"));
        search.setFocused(true);
        search.setResponder(query -> {
            var matches = PickerSearch.matching(query);
            results = choices.stream().filter(choice -> matches.test(choice.index())).toList();
            first = 0;
            selected = -1;
        });
    }

    private static Component message(String key) {
        return Component.translatable("milequests.picker." + key);
    }

    private static List<Choice> choices(EntryType.Kind kind) {
        if (kind == EntryType.Kind.DIMENSION) {
            return loadChoices(kind);
        }
        String language = Minecraft.getInstance().getLanguageManager().getSelected();
        int registryGeneration = GameObjects.registryGeneration();
        int pickerRevision = ClientState.pickerRevision;
        if (!language.equals(cachedLanguage) || registryGeneration != cachedRegistryGeneration
                || pickerRevision != cachedPickerRevision) {
            CACHED_CHOICES.clear();
            cachedLanguage = language;
            cachedRegistryGeneration = registryGeneration;
            cachedPickerRevision = pickerRevision;
        }
        return CACHED_CHOICES.computeIfAbsent(kind, RegistryPicker::loadChoices);
    }

    private static List<Choice> loadChoices(EntryType.Kind kind) {
        List<Choice> choices = new ArrayList<>();
        switch (kind) {
            case ITEM -> {
                BuiltInRegistries.ITEM.entrySet().forEach(entry -> {
                    ItemStack stack = new ItemStack(entry.getValue());
                    if (!stack.isEmpty()) {
                        choices.add(new Choice(entry.getKey().location().toString(), stack.getHoverName().getString(), stack));
                    }
                });
                BuiltInRegistries.ITEM.getTagNames().forEach(tag -> {
                    String id = "#" + tag.location();
                    choices.add(new Choice(id, id, GameObjects.icon(id)));
                });
            }
            case ENTITY -> {
                BuiltInRegistries.ENTITY_TYPE.entrySet().stream()
                        .filter(entry -> DefaultAttributes.hasSupplier(entry.getValue()))
                        .forEach(entry -> choices.add(new Choice(entry.getKey().location().toString(),
                                entry.getValue().getDescription().getString(), ItemStack.EMPTY)));
                BuiltInRegistries.ENTITY_TYPE.getTagNames().forEach(tag -> {
                    for (var member : BuiltInRegistries.ENTITY_TYPE.getTagOrEmpty(tag)) {
                        if (DefaultAttributes.hasSupplier(member.value())) {
                            String id = "#" + tag.location();
                            choices.add(new Choice(id, id, ItemStack.EMPTY));
                            break;
                        }
                    }
                });
            }
            case DIMENSION -> {
                ClientPacketListener connection = Minecraft.getInstance().getConnection();
                if (connection != null) {
                    connection.levels().forEach(level -> {
                        String id = level.location().toString();
                        choices.add(new Choice(id, id, ItemStack.EMPTY));
                    });
                }
            }
            case STAT -> BuiltInRegistries.STAT_TYPE.entrySet().forEach(entry -> {
                var type = entry.getValue();
                String prefix = entry.getKey().location().toString() + "/";
                String category = type.getDisplayName().getString();
                type.getRegistry().entrySet().forEach(stat -> {
                    var id = stat.getKey().location();
                    if (type == Stats.CUSTOM) {
                        String name = Component.translatableWithFallback("stat." + id.toLanguageKey(), id.toString())
                                .getString();
                        choices.add(new Choice(id.toString(), name, ItemStack.EMPTY));
                        return;
                    }
                    Object value = stat.getValue();
                    ItemStack icon = value instanceof Item item ? new ItemStack(item)
                            : value instanceof Block block ? new ItemStack(block) : ItemStack.EMPTY;
                    String name = value instanceof EntityType<?> entity ? entity.getDescription().getString()
                            : value instanceof Block block ? block.getName().getString()
                            : !icon.isEmpty() ? icon.getHoverName().getString() : id.toString();
                    choices.add(new Choice(prefix + id, category + ": " + name, icon));
                });
            });
            default -> throw new IllegalArgumentException(kind.name());
        }
        choices.sort(Comparator.comparing(Choice::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Choice::id));
        return List.copyOf(choices);
    }

    private int rows() {
        return Math.max(0, (height - LIST_TOP - 32) / ROW);
    }

    private void moveTo(int offset) {
        first = Math.max(0, Math.min(offset, results.size() - rows()));
        if (!PickerSearch.isVisibleResult(selected, first, rows())) {
            selected = -1;
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        clearHits();
        int panelWidth = Math.min(344, width - 16);
        int left = (width - panelWidth) / 2;
        int x = left + 8;
        int inner = panelWidth - 16;
        g.fill(0, 0, width, height, 0xD0101014);
        frame(g, left, 4, panelWidth, height - 8, PANEL, EDGE);
        fitted(g, title, x, 11, inner, GOLD);
        if (!current.isEmpty()) {
            fitted(g, Component.translatable("milequests.picker.current", current), x, 23, inner, MUTED);
        }
        search.setX(x);
        search.setY(34);
        search.setWidth(inner);
        search.render(g, mouseX, mouseY, partialTick);
        moveTo(first);
        int end = Math.min(first + rows(), results.size());
        for (int i = first; i < end; i++) {
            Choice choice = results.get(i);
            int y = LIST_TOP + (i - first) * ROW;
            int rowWidth = inner - 6;
            boolean hover = inside(mouseX, mouseY, x, y, rowWidth, ROW);
            g.fill(x, y, x + rowWidth, y + ROW - 1, hover || selected == i ? 0xFF50567A : 0xFF303036);
            int nameX = x + 5;
            if (!choice.icon().isEmpty()) {
                icon(g, choice.icon(), nameX, y + 4);
                nameX += 20;
            }
            int available = x + rowWidth - nameX - 4;
            boolean oneLine = choice.name().equals(choice.id());
            fitted(g, Component.literal(choice.name()), nameX, y + (oneLine ? 8 : 3), available, TEXT);
            if (!oneLine) {
                fitted(g, Component.literal(choice.id()), nameX, y + 13, available, MUTED);
            }
            hit(x, y, rowWidth, ROW, () -> choose(choice.id()));
        }
        if (results.isEmpty() && rows() > 0) {
            fitted(g, message("empty"), x, LIST_TOP + 7, inner, MUTED);
        }
        if (rows() > 0 && results.size() > rows()) {
            int barHeight = rows() * ROW;
            int thumb = Math.max(6, barHeight * rows() / results.size());
            int barX = x + inner - 4;
            int y = LIST_TOP + first * (barHeight - thumb) / (results.size() - rows());
            g.fill(barX, LIST_TOP, barX + 4, LIST_TOP + barHeight, 0xFF101014);
            g.fill(barX, y, barX + 4, y + thumb, MUTED);
            hit(barX, LIST_TOP, 4, barHeight, () -> moveTo(first + (mouseY < y ? -rows() : rows())));
        }
        Component range = Component.translatable("milequests.picker.results", end > first ? first + 1 : 0, end,
                results.size());
        fitted(g, range, x, height - 29, inner, MUTED);
        Component cancel = Component.translatable("milequests.edit.cancel");
        int cancelX = x + inner - buttonWidth(cancel);
        button(g, cancel, cancelX, height - 19, mouseX, mouseY, this::back);
        String typed = search.getValue().strip();
        if (!typed.isEmpty() || (allowClear && !current.isEmpty())) {
            button(g, message(typed.isEmpty() ? "clear" : "manual"), x, height - 19, mouseX, mouseY, () -> choose(typed));
        }
    }

    private void choose(String id) {
        select.accept(id);
        back();
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return button == 0 && (search.mouseClicked(x, y, button) || press(x, y));
    }

    @Override
    public boolean scroll(double x, double y, double amount) {
        if (amount != 0) {
            moveTo(first + (amount > 0 ? -3 : 3));
            selected = -1;
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (!results.isEmpty() && rows() > 0) {
            if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
                selected = selected < 0 ? first : Math.max(0, Math.min(results.size() - 1,
                        selected + (key == GLFW.GLFW_KEY_UP ? -1 : 1)));
                if (selected < first) {
                    moveTo(selected);
                } else if (selected >= first + rows()) {
                    moveTo(selected - rows() + 1);
                }
                return true;
            }
            if (PickerSearch.isVisibleResult(selected, first, rows())
                    && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
                choose(results.get(selected).id());
                return true;
            }
        }
        return search.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        return search.charTyped(character, modifiers);
    }

    @Override
    public boolean back() {
        ClientState.show(parent);
        return true;
    }
}
