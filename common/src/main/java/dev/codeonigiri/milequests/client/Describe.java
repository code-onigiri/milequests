package dev.codeonigiri.milequests.client;

import dev.codeonigiri.milequests.GameObjects;
import dev.codeonigiri.milequests.data.Maps;
import dev.codeonigiri.milequests.data.Quest;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.Map;

/** How tasks and rewards look to the player. */
final class Describe {
    private static final Map<Item, ItemStack> FALLBACK_ICONS = new HashMap<>();

    private Describe() {
    }

    private static Component entry(Map<String, Object> entry, String title) {
        if (!title.isEmpty()) {
            return Component.literal(title);
        }
        String type = Maps.str(entry, "type");
        return switch (type) {
            case "checkbox" -> Component.translatable("milequests.task.checkbox");
            case "item" -> item(entry);
            case "kill" -> Component.translatable("milequests.task.kill", entity(Maps.str(entry, "entity")));
            case "dimension" -> Component.translatable("milequests.task.dimension", Maps.str(entry, "dimension"));
            case "location" -> Component.translatable("milequests.task.location",
                    Maps.num(entry, "x", 0), Maps.num(entry, "y", 0), Maps.num(entry, "z", 0));
            case "stat" -> stat(Maps.str(entry, "stat"));
            case "xp" -> Component.translatable(
                    Maps.bool(entry, "levels") ? "milequests.reward.levels" : "milequests.reward.xp",
                    Maps.num(entry, "amount", 0));
            case "command" -> Component.translatable("milequests.reward.command");
            case "random" -> Component.translatable("milequests.reward.random");
            case "choice" -> Component.translatable("milequests.reward.choice");
            default -> Component.literal(type);
        };
    }

    /** Both item tasks and item rewards use the type {@code item}; only tasks say what to do. */
    static Component task(String quest, Map<String, Object> task) {
        String title = QuestText.entryTitle(quest, "task", task);
        if (Maps.str(task, "type").equals("item") && title.isEmpty()) {
            return Component.translatable(
                    Maps.bool(task, "consume") ? "milequests.task.submit" : "milequests.task.collect", item(task));
        }
        return entry(task, title);
    }

    static Component reward(String quest, Map<String, Object> reward) {
        Component label = entry(reward, QuestText.entryTitle(quest, "reward", reward));
        if (Maps.str(reward, "type").equals("item") && Maps.num(reward, "count", 1) > 1) {
            return Component.empty().append(label).append(" ×" + Maps.num(reward, "count", 1));
        }
        return label;
    }

    private static Component item(Map<String, Object> entry) {
        String spec = Maps.str(entry, "item");
        ItemStack stack = GameObjects.icon(spec);
        return stack.isEmpty() || spec.startsWith("#") ? Component.literal(spec) : stack.getHoverName();
    }

    private static Component entity(String spec) {
        var entity = GameObjects.entity(spec);
        return entity == null ? Component.literal(spec) : entity.getDescription();
    }

    private static Component stat(String spec) {
        return spec.contains("/")
                ? Component.literal(spec)
                : Component.translatable("stat." + (spec.contains(":") ? spec : "minecraft:" + spec).replace(':', '.'));
    }

    static ItemStack icon(Map<String, Object> entry) {
        ItemStack named = GameObjects.icon(Maps.str(entry, "icon", Maps.str(entry, "item")));
        if (!named.isEmpty()) {
            return named;
        }
        return fallbackIcon(switch (Maps.str(entry, "type")) {
            case "checkbox" -> Items.WRITABLE_BOOK;
            case "kill" -> Items.IRON_SWORD;
            case "dimension" -> Items.ENDER_EYE;
            case "location" -> Items.COMPASS;
            case "stat" -> Items.CLOCK;
            case "xp" -> Items.EXPERIENCE_BOTTLE;
            case "command" -> Items.COMMAND_BLOCK;
            case "random" -> Items.ENDER_CHEST;
            case "choice" -> Items.CHEST;
            default -> Items.BOOK;
        });
    }

    static ItemStack icon(Quest quest) {
        ItemStack named = GameObjects.icon(Maps.str(quest.data(), "icon"));
        if (!named.isEmpty()) {
            return named;
        }
        return quest.tasksView().isEmpty() ? fallbackIcon(Items.BOOK) : icon(quest.tasksView().get(0));
    }

    static ItemStack fallbackIcon(Item item) {
        return FALLBACK_ICONS.computeIfAbsent(item, ItemStack::new);
    }
}
