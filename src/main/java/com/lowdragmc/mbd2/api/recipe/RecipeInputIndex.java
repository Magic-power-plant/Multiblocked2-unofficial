package com.lowdragmc.mbd2.api.recipe;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.google.common.collect.ImmutableList;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.capability.recipe.IRecipeCapabilityHolder;
import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import javax.annotation.Nullable;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** One required input per recipe is enough to reject an impossible match. */
final class RecipeInputIndex {
    // RecipeTablePublisher shares one immutable list per published type. Weak identity keys isolate managers
    // and reload generations. Postings contain only positions, never references back to the list.
    private static final LoadingCache<List<MBDRecipe>, RecipeInputIndex> INDEXES = CacheBuilder.newBuilder()
            .weakKeys().build(CacheLoader.from(RecipeInputIndex::new));

    private final Map<RecipeCapability<?>, Map<Object, IntArrayList>> postings = new HashMap<>();

    private RecipeInputIndex(List<MBDRecipe> recipes) {
        for (int i = 0; i < recipes.size(); i++) {
            var recipe = recipes.get(i);
            if (recipe.getClass() != MBDRecipe.class) continue; // subclasses can override matching
            RecipeCapability<?> witness = null;
            Object key = null;
            for (var entry : recipe.inputs.entrySet()) {
                var contents = entry.getValue();
                if (contents.isEmpty()) continue;
                var cap = entry.getKey();
                if (witness == null) witness = cap;
                key = cap.inputSignature(contents.get(0).content);
                if (key != null) {
                    witness = cap;
                    break;
                }
            }
            if (witness != null) {
                postings.computeIfAbsent(witness, ignored -> new HashMap<>())
                        .computeIfAbsent(key, ignored -> new IntArrayList()).add(i);
            }
        }
    }

    /** Null denotes an unrestricted search. Bits follow the published order, including datapack aliases. */
    @Nullable
    static BitSet exclusions(List<MBDRecipe> recipes, IRecipeCapabilityHolder holder) {
        if (!(recipes instanceof ImmutableList<?>) || recipes.isEmpty()) return null;
        return INDEXES.getUnchecked(recipes).excluded(recipes, holder);
    }

    @Nullable
    private BitSet excluded(List<MBDRecipe> recipes, IRecipeCapabilityHolder holder) {
        if (postings.isEmpty()) return null;
        var proxies = holder.getRecipeCapabilitiesProxy();
        BitSet excluded = null;
        for (var entry : postings.entrySet()) {
            var cap = entry.getKey();
            var byKey = entry.getValue();
            var available = new HashSet<>();
            boolean hasHandler = false;
            boolean complete = true;
            for (var io : INPUT_SIDES) {
                var handlers = proxies.get(io, cap);
                if (handlers == null || handlers.isEmpty()) continue;
                hasHandler = true;
                if (byKey.size() == 1 && byKey.containsKey(null)) break;
                for (var handler : handlers) {
                    if (!handler.collectInputSignatures(available::add)) {
                        complete = false;
                        break;
                    }
                }
                if (!complete) break;
            }
            if (!complete) continue;
            for (var posting : byKey.entrySet()) {
                var key = posting.getKey();
                if (hasHandler && (key == null || available.contains(key))) continue;
                // Published recipes still expose mutable input lists. Recheck the witness before excluding
                // a position so an in-place content edit can make a formerly impossible recipe runnable.
                for (int i = 0; i < posting.getValue().size(); i++) {
                    int position = posting.getValue().getInt(i);
                    var inputs = recipes.get(position).getInputContents(cap);
                    if (inputs.isEmpty() || (inputs.get(0).perTick && !recipes.get(position).hasTick())) continue;
                    if (!hasHandler || Objects.equals(key, cap.inputSignature(inputs.get(0).content))) {
                        if (excluded == null) excluded = new BitSet();
                        excluded.set(position);
                    }
                }
            }
        }
        return excluded;
    }

    private static final List<IO> INPUT_SIDES = List.of(IO.IN, IO.BOTH);
}
