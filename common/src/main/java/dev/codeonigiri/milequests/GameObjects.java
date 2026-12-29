package dev.codeonigiri.milequests;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.stats.Stat;
import net.minecraft.stats.StatType;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Resolves the registry names written in quest files: an id, or {@code #tag} where noted. */
public final class GameObjects {
    private static final Map<String, Optional<ResourceLocation>> IDS = cache();
    private static final Map<String, ItemSpec> ITEM_SPECS = cache();
    private static final Map<String, ItemStack> ICONS = cache();
    private static final Map<String, EntitySpec> ENTITY_SPECS = cache();
    private static final Map<String, Optional<Stat<?>>> STATS = cache();
    private static volatile int registryGeneration;

    private GameObjects() {
    }

    /** The item for an id or the first item of a {@code #tag}; empty if there is none. */
    public static ItemStack stack(String spec) {
        return icon(spec).copy();
    }

    /** Shared stack for read-only rendering and display names; use stack() if it will be modified. */
    public static synchronized ItemStack icon(String spec) {
        return ICONS.computeIfAbsent(spec, key -> {
            ItemSpec parsed = itemSpec(key);
            if (parsed.tag() != null) {
                for (Holder<Item> item : BuiltInRegistries.ITEM.getTagOrEmpty(parsed.tag())) {
                    return new ItemStack(item.value());
                }
            }
            return parsed.item() == Items.AIR ? ItemStack.EMPTY : new ItemStack(parsed.item());
        });
    }

    public static synchronized void clearCaches() {
        IDS.clear();
        ICONS.clear();
        ITEM_SPECS.clear();
        ENTITY_SPECS.clear();
        STATS.clear();
        registryGeneration++;
    }

    public static int registryGeneration() {
        return registryGeneration;
    }

    public static synchronized ResourceLocation id(String spec) {
        return IDS.computeIfAbsent(spec, key -> Optional.ofNullable(ResourceLocation.tryParse(key))).orElse(null);
    }

    public static boolean matches(ItemStack stack, String spec) {
        if (stack.isEmpty()) {
            return false;
        }
        ItemSpec parsed = itemSpec(spec);
        return parsed.tag() != null ? stack.is(parsed.tag()) : stack.is(parsed.item());
    }

    public static boolean matches(EntityType<?> type, String spec) {
        EntitySpec parsed = entitySpec(spec);
        return parsed.tag() != null ? type.is(parsed.tag()) : type == parsed.type();
    }

    public static EntityType<?> entity(String spec) {
        return entitySpec(spec).type();
    }

    public static ResourceLocation entityKey(String spec) {
        EntityType<?> type = entity(spec);
        ResourceLocation key = type == null ? null : BuiltInRegistries.ENTITY_TYPE.getKey(type);
        return key == null ? id(spec) : key;
    }

    public static synchronized ItemSpec itemSpec(String spec) {
        return ITEM_SPECS.computeIfAbsent(spec, key -> {
            boolean tagged = key.startsWith("#");
            ResourceLocation id = id(tagged ? key.substring(1) : key);
            return tagged && id != null
                    ? new ItemSpec(Items.AIR, TagKey.create(Registries.ITEM, id))
                    : new ItemSpec(id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id), null);
        });
    }

    private static synchronized EntitySpec entitySpec(String spec) {
        return ENTITY_SPECS.computeIfAbsent(spec, key -> {
            boolean tagged = key.startsWith("#");
            ResourceLocation id = id(tagged ? key.substring(1) : key);
            return tagged && id != null
                    ? new EntitySpec(null, TagKey.create(Registries.ENTITY_TYPE, id))
                    : new EntitySpec(id == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null), null);
        });
    }

    public static synchronized Stat<?> stat(String spec) {
        return STATS.computeIfAbsent(spec, key -> Optional.ofNullable(resolveStat(key))).orElse(null);
    }

    /** A custom stat such as {@code minecraft:jump}, or {@code <stat type>/<id>} for the others. */
    private static Stat<?> resolveStat(String spec) {
        int slash = spec.indexOf('/');
        if (slash > 0) {
            ResourceLocation typeId = id(spec.substring(0, slash));
            StatType<?> type = typeId == null ? null : BuiltInRegistries.STAT_TYPE.get(typeId);
            if (type != null) {
                return resolveStat(type, id(spec.substring(slash + 1)));
            }
        }
        return resolveStat(Stats.CUSTOM, id(spec));
    }

    private static <T> Stat<T> resolveStat(StatType<T> type, ResourceLocation id) {
        return id == null || !type.getRegistry().containsKey(id) ? null : type.get(type.getRegistry().get(id));
    }

    private static <V> Map<String, V> cache() {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > 1024;
            }
        };
    }

    public record ItemSpec(Item item, TagKey<Item> tag) {
        public boolean matchesTag(Item item) {
            return item.builtInRegistryHolder().is(tag);
        }
    }

    private record EntitySpec(EntityType<?> type, TagKey<EntityType<?>> tag) {
    }
}
