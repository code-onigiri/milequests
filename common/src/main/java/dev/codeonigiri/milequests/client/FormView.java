package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.GameObjects;
import dev.codeonigiri.milequests.data.EntryType;
import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Edits one map (a chapter, quest, task or reward) as a list of fields. Lists of tasks and rewards
 * open further forms on top of this one.
 */
final class FormView extends View {
    private static final int TOP = 30;
    private static final int FOOTER = 30;
    private static final int INSET = 8;
    private static final int ROW = 22;

    private final View parent;
    private final Component heading;
    private final List<EntryType.Field> fields;
    private final Map<String, Object> data;
    private final Consumer<Map<String, Object>> save;
    private final Map<String, Component> chapterParents;
    private final Map<String, EditBox> boxes = new HashMap<>();
    private final Map<String, String> decimalInputs = new HashMap<>();
    private final List<EditBox> shown = new ArrayList<>();
    private Menu menu;
    private int scroll;
    private int contentHeight;

    private int left;
    private int formWidth;
    private int labelWidth;

    FormView(View parent, Component heading, List<EntryType.Field> fields, Map<String, Object> data,
            Consumer<Map<String, Object>> save) {
        this(parent, heading, fields, data, Map.of(), save);
    }

    FormView(View parent, Component heading, List<EntryType.Field> fields, Map<String, Object> data,
            Map<String, Component> chapterParents, Consumer<Map<String, Object>> save) {
        this.parent = parent;
        this.heading = heading;
        this.fields = fields;
        this.data = data;
        this.chapterParents = chapterParents;
        this.save = save;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        clearHits();
        shown.clear();
        formWidth = Math.min(352, width - 16);
        left = (width - formWidth) / 2;
        labelWidth = Math.min(formWidth / 3, fields.stream()
                .filter(field -> !isSection(field.kind()))
                .mapToInt(field -> font().width(label(field.key())) + 10).max().orElse(0));
        int bottom = height - FOOTER;
        int body = Math.max(0, bottom - TOP);
        int mx = menu == null ? mouseX : -1;
        int my = menu == null ? mouseY : -1;
        g.fill(0, 0, width, height, 0xD0101014);
        frame(g, left, 4, formWidth, height - 8, PANEL, EDGE);
        fitted(g, heading, left + INSET, 13, formWidth - 2 * INSET, GOLD);
        g.fill(left + 1, TOP - 4, left + formWidth - 1, TOP - 3, EDGE);
        scroll = Math.max(0, Math.min(scroll, contentHeight - body));

        if (body > 0) {
            g.enableScissor(left + 1, TOP, left + formWidth - 1, bottom);
            int y = TOP + 2 - scroll;
            boolean visible = my >= TOP && my < bottom;
            for (EntryType.Field field : fields) {
                y = field(g, field, y, visible ? mx : -1, visible ? my : -1, partialTick);
            }
            contentHeight = y + scroll - TOP;
            g.disableScissor();
            if (contentHeight > body) {
                int track = left + formWidth - 5;
                int maxScroll = contentHeight - body;
                int thumb = Math.min(body, Math.max(8, body * body / contentHeight));
                int offset = Math.min(scroll, maxScroll) * (body - thumb) / maxScroll;
                g.fill(track, TOP, track + 3, bottom, 0xFF101014);
                g.fill(track, TOP + offset, track + 3, TOP + offset + thumb, MUTED);
            }
        }
        // Scrolled-away buttons must not steal clicks from the footer.
        hit(0, 0, width, TOP, () -> {
        });
        hit(0, bottom, width, height - bottom, () -> {
        });

        g.fill(left + 1, bottom + 2, left + formWidth - 1, bottom + 3, EDGE);
        Component cancel = Component.translatable("milequests.edit.cancel");
        Component saveLabel = Component.translatable("milequests.edit.save");
        int cancelX = left + formWidth - INSET - buttonWidth(cancel);
        button(g, saveLabel, cancelX - buttonWidth(saveLabel) - 4, height - 22, mx, my, this::saveAndClose);
        button(g, cancel, cancelX, height - 22, mx, my, () -> ClientState.show(parent));
        if (menu != null) {
            menu(g, menu, mouseX, mouseY, () -> menu = null);
        }
    }

    private void saveAndClose() {
        for (EntryType.Field field : fields) {
            String key = field.key();
            if (field.kind() == EntryType.Kind.SHAPE) {
                String shape = Maps.str(data, key);
                if (field.initial().equals(shape) || !Quest.SHAPES.contains(shape)) {
                    data.remove(key);
                }
            } else if (field.kind() == EntryType.Kind.DECIMAL) {
                double size = Quest.sizeInput(decimalInputs.get(key), decimal(field));
                if (field.initial().equals(size)) {
                    data.remove(key);
                } else {
                    data.put(key, size);
                }
            }
        }
        Maps.removeEmpty(data, fields.stream().map(EntryType.Field::key).toList());
        if (data.get("description") instanceof List<?> lines && lines.stream().allMatch(""::equals)) {
            data.remove("description");
        }
        ClientState.show(parent);
        save.accept(data);
    }

    private static Component label(String key) {
        return Component.translatable("milequests.field." + key);
    }

    private static boolean isSection(EntryType.Kind kind) {
        return kind == EntryType.Kind.LINES || kind == EntryType.Kind.TASKS
                || kind == EntryType.Kind.QUEST_REWARDS || kind == EntryType.Kind.REWARDS;
    }

    private double decimal(EntryType.Field field) {
        double fallback = ((Number) field.initial()).doubleValue();
        return Quest.clampSize(Maps.decimal(data, field.key(), fallback));
    }

    private static Component shapeLabel(String shape) {
        return Component.translatable("milequests.shape." + shape);
    }

    private int field(GuiGraphics g, EntryType.Field field, int y, int mouseX, int mouseY, float partialTick) {
        String key = field.key();
        int x = left + INSET;
        int end = left + formWidth - INSET;
        boolean section = isSection(field.kind());
        int inputX = section ? x : x + labelWidth;
        int inputWidth = end - inputX;
        if (section) {
            g.fill(x, y + 2, end, y + 3, EDGE);
            fitted(g, label(key), x, y + 7, inputWidth, GOLD);
            y += 19;
        } else {
            fitted(g, label(key), x, y + 4, labelWidth - 5, MUTED);
        }
        switch (field.kind()) {
            case TEXT -> {
                box(g, key, inputX, y, inputWidth, Maps.str(data, key),
                        value -> data.put(key, value), mouseX, mouseY, partialTick);
                return y + ROW;
            }
            case NUMBER -> {
                box(g, key, inputX, y, 70, String.valueOf(Maps.num(data, key, 0)), value -> {
                    try {
                        data.put(key, Long.parseLong(value.trim()));
                    } catch (NumberFormatException ignored) {
                        // Half-typed input such as "-" keeps the previous number.
                    }
                }, mouseX, mouseY, partialTick);
                return y + ROW;
            }
            case DECIMAL -> {
                box(g, key, inputX, y, 70, decimalInputs.getOrDefault(key, Double.toString(decimal(field))),
                        value -> decimalInputs.put(key, value),
                        mouseX, mouseY, partialTick);
                return y + ROW;
            }
            case SHAPE -> {
                String current = Maps.str(data, key);
                Component selected = shapeLabel(Quest.SHAPES.contains(current) ? current : (String) field.initial());
                button(g, selected, inputX, y + 1, mouseX, mouseY, () -> {
                    Menu next = new Menu(inputX, mouseY);
                    Quest.SHAPES.forEach(shape -> next.add(shapeLabel(shape), () -> data.put(key, shape)));
                    menu = next;
                });
                return y + ROW;
            }
            case FLAG -> {
                button(g, Component.translatable(Maps.bool(data, key) ? "gui.yes" : "gui.no"), inputX, y + 1,
                        mouseX, mouseY, () -> data.put(key, !Maps.bool(data, key)));
                return y + ROW;
            }
            case CHAPTER_PARENT -> {
                String id = Maps.str(data, key);
                Component current = chapterParents.getOrDefault(id, Component.literal(id));
                int top = y + 1;
                boolean hovered = inside(mouseX, mouseY, inputX, top, inputWidth, 14);
                frame(g, inputX, top, inputWidth, 14, hovered ? 0xFF50567A : PANEL, EDGE);
                fitted(g, current, inputX + 5, top + 3, inputWidth - 18, TEXT);
                text(g, Component.literal("v"), inputX + inputWidth - 10, top + 3, TEXT);
                hit(inputX, top, inputWidth, 14, () -> chapterParentMenu(key, inputX, top + 14, 0));
                return y + ROW;
            }
            case ITEM, ENTITY, DIMENSION, STAT -> {
                registryField(g, field, inputX, y, inputWidth, mouseX, mouseY);
                return y + ROW;
            }
            case POSITION -> {
                button(g, Component.translatable("milequests.edit.here"), inputX, y + 1, mouseX, mouseY, () -> {
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        data.put("dimension", player.level().dimension().location().toString());
                        data.put("x", (long) player.getBlockX());
                        data.put("y", (long) player.getBlockY());
                        data.put("z", (long) player.getBlockZ());
                        boxes.clear();
                    }
                });
                return y + ROW;
            }
            case LINES -> {
                return lines(g, key, y, inputX, inputWidth, mouseX, mouseY, partialTick);
            }
            case TASKS -> {
                return entries(g, key, EntryType.TASKS, y, mouseX, mouseY);
            }
            case QUEST_REWARDS -> {
                return entries(g, key, EntryType.REWARDS, y, mouseX, mouseY);
            }
            case REWARDS -> {
                return entries(g, key, EntryType.SUB_REWARDS, y, mouseX, mouseY);
            }
            default -> throw new IllegalStateException(field.kind().name());
        }
    }

    private void registryField(GuiGraphics g, EntryType.Field field, int x, int y, int width, int mouseX, int mouseY) {
        String key = field.key();
        String value = Maps.str(data, key);
        boolean item = field.kind() == EntryType.Kind.ITEM;
        Component held = Component.translatable("milequests.edit.held");
        int pickerWidth = item ? width - buttonWidth(held) - 4 : width;
        boolean hovered = inside(mouseX, mouseY, x, y, pickerWidth, 16);
        frame(g, x, y, pickerWidth, 16, hovered ? 0xFF50567A : PANEL, EDGE);
        Component caption = value.isEmpty() ? Component.translatable("milequests.picker.choose") : Component.literal(value);
        int textX = x + 5;
        if (item) {
            var stack = GameObjects.stack(value);
            if (!stack.isEmpty()) {
                icon(g, stack, x + 2, y);
                textX += 17;
                if (!value.startsWith("#")) {
                    caption = stack.getHoverName();
                }
            }
        }
        fitted(g, caption, textX, y + 4, x + pickerWidth - textX - 11, value.isEmpty() ? MUTED : TEXT);
        text(g, Component.literal("…"), x + pickerWidth - 10, y + 4, TEXT);
        hit(x, y, pickerWidth, 16, () -> ClientState.show(
                new RegistryPicker(this, label(key), field.kind(), value, key.equals("icon"),
                        selected -> data.put(key, selected))));
        if (item) {
            button(g, held, x + pickerWidth + 4, y + 1, mouseX, mouseY, () -> {
                LocalPlayer player = Minecraft.getInstance().player;
                if (player != null && !player.getMainHandItem().isEmpty()) {
                    data.put(key, BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString());
                }
            });
        }
    }

    private void chapterParentMenu(String key, int x, int y, int requestedPage) {
        Menu next = new Menu(x, y);
        var choices = new ArrayList<>(chapterParents.entrySet());
        int pageSize = Math.max(1, (height - 6) / 14 - 2);
        int page = Math.min(requestedPage, (choices.size() - 1) / pageSize);
        int from = page * pageSize;
        int to = Math.min(from + pageSize, choices.size());
        if (page > 0) {
            next.add(Component.literal("<"), () -> chapterParentMenu(key, x, y, page - 1));
        }
        for (var choice : choices.subList(from, to)) {
            String label = choice.getValue().getString();
            if (font().width(label) > width - 14) {
                label = font().plainSubstrByWidth(label, Math.max(0, width - 14 - font().width("…"))) + "…";
            }
            next.add(Component.literal(label), () -> data.put(key, choice.getKey()));
        }
        if (to < choices.size()) {
            next.add(Component.literal(">"), () -> chapterParentMenu(key, x, y, page + 1));
        }
        menu = next;
    }

    private void box(GuiGraphics g, String name, int x, int y, int width, String value, Consumer<String> changed,
            int mouseX, int mouseY, float partialTick) {
        EditBox box = boxes.computeIfAbsent(name, key -> {
            EditBox created = new EditBox(font(), x, y, width, 16, Component.literal(key));
            created.setMaxLength(1024);
            created.setValue(value);
            created.setCursorPosition(0);
            created.setHighlightPos(0);
            created.setResponder(changed);
            return created;
        });
        box.setX(x);
        box.setY(y);
        box.setWidth(width);
        box.render(g, mouseX, mouseY, partialTick);
        if (y + 16 > TOP && y < height - FOOTER) {
            shown.add(box);
        }
    }

    private int lines(GuiGraphics g, String key, int y, int x, int width, int mouseX, int mouseY, float partialTick) {
        List<String> lines = Maps.strings(data, key);
        for (int i = 0; i < lines.size(); i++) {
            int index = i;
            box(g, key + i, x, y, width - 18, lines.get(i), value -> {
                List<String> current = Maps.strings(data, key);
                current.set(index, value);
                data.put(key, current);
            }, mouseX, mouseY, partialTick);
            button(g, Component.literal("x"), x + width - 16, y + 1, mouseX, mouseY, () -> {
                List<String> current = Maps.strings(data, key);
                current.remove(index);
                data.put(key, current);
                boxes.clear();
            });
            y += ROW;
        }
        button(g, Component.translatable("milequests.edit.addLine"), x, y + 1, mouseX, mouseY, () -> {
            List<String> current = Maps.strings(data, key);
            current.add("");
            data.put(key, current);
        });
        return y + ROW;
    }

    private int entries(GuiGraphics g, String key, Map<String, EntryType> types, int y, int mouseX, int mouseY) {
        boolean tasks = types == EntryType.TASKS;
        List<Map<String, Object>> entries = Maps.maps(data, key);
        int x = left + INSET;
        int end = left + formWidth - INSET;
        for (int i = 0; i < entries.size(); i++) {
            int index = i;
            Map<String, Object> entry = entries.get(i);
            icon(g, Describe.icon(entry), x, y);
            Component edit = Component.translatable("milequests.edit.entry");
            int buttons = end - 16 - buttonWidth(edit);
            fitted(g, tasks ? Describe.task(null, entry) : Describe.reward(null, entry),
                    x + 20, y + 4, buttons - x - 24, TEXT);
            EntryType type = types.get(Maps.str(entry, "type"));
            if (type != null) {
                button(g, edit, buttons - 2, y + 1, mouseX, mouseY,
                        () -> openEntry(key, type, entry, index));
            }
            button(g, Component.literal("x"), end - 16, y + 1, mouseX, mouseY, () -> {
                List<Map<String, Object>> current = Maps.maps(data, key);
                current.remove(index);
                data.put(key, current);
            });
            y += ROW;
        }
        button(g, Component.translatable("milequests.edit.add." + key), x, y + 1, mouseX, mouseY, () -> {
            Menu next = new Menu(x, mouseY);
            types.values().forEach(type -> next.add(Component.translatable("milequests.type." + type.name()),
                    () -> openEntry(key, type, type.create(), -1)));
            menu = next;
        });
        return y + ROW + 4;
    }

    private void openEntry(String key, EntryType type, Map<String, Object> entry, int index) {
        ClientState.show(new FormView(this, Component.translatable("milequests.type." + type.name()),
                type.fields(), Maps.copy(entry), result -> {
                    List<Map<String, Object>> current = Maps.maps(data, key);
                    if (index < 0) {
                        current.add(result);
                    } else {
                        current.set(index, result);
                    }
                    data.put(key, current);
                }));
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button != 0) {
            return false;
        }
        boolean onBox = false;
        if (menu == null) {
            for (EditBox box : boxes.values()) {
                boolean over = shown.contains(box) && y >= TOP && y < height - FOOTER
                        && inside(x, y, box.getX(), box.getY(), box.getWidth(), 16);
                box.setFocused(over);
                if (over) {
                    box.mouseClicked(x, y, button);
                    onBox = true;
                }
            }
        }
        return onBox || press(x, y);
    }

    @Override
    public boolean scroll(double x, double y, double amount) {
        if (menu == null) {
            scroll -= (int) (amount * ROW);
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            return false;
        }
        for (EditBox box : shown) {
            if (box.isFocused()) {
                box.keyPressed(key, scanCode, modifiers);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        for (EditBox box : shown) {
            if (box.isFocused()) {
                return box.charTyped(character, modifiers);
            }
        }
        return false;
    }

    @Override
    public boolean back() {
        if (menu != null) {
            menu = null;
        } else {
            ClientState.show(parent);
        }
        return true;
    }
}
