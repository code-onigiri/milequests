package dev.codeonigiri.milequests;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Resolves the registry names written in quest files: an id, or {@code #tag} where noted. */
public final class GameObjects {
    private GameObjects() {
    }

    /** The item for an id or the first item of a {@code #tag}; empty if there is none. */
    public static ItemStack stack(String spec) {
        if (spec.startsWith("#")) {
            ResourceLocation id = ResourceLocation.tryParse(spec.substring(1));
            if (id != null) {
                for (Holder<Item> item : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, id))) {
                    return new ItemStack(item.value());
                }
            }
            return ItemStack.EMPTY;
        }
        ResourceLocation id = ResourceLocation.tryParse(spec);
        Item item = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    public static boolean matches(ItemStack stack, String spec) {
        if (stack.isEmpty()) {
            return false;
        }
        if (spec.startsWith("#")) {
            ResourceLocation id = ResourceLocation.tryParse(spec.substring(1));
            return id != null && stack.is(TagKey.create(Registries.ITEM, id));
        }
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(ResourceLocation.tryParse(spec));
    }

    public static boolean matches(EntityType<?> type, String spec) {
        if (spec.startsWith("#")) {
            ResourceLocation id = ResourceLocation.tryParse(spec.substring(1));
            return id != null && type.is(TagKey.create(Registries.ENTITY_TYPE, id));
        }
        return BuiltInRegistries.ENTITY_TYPE.getKey(type).equals(ResourceLocation.tryParse(spec));
    }
}
