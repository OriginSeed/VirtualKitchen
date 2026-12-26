package com.processVisualisation.virtualKitchen.recipe.service;

import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;

import org.springframework.beans.BeanWrapper;
import org.springframework.beans.PropertyAccessorFactory;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

/** Backs a mocked {@link RecipeTemplateRepository}'s version-group queries with an in-memory store. */
final class RecipeRepoStubs {

    private RecipeRepoStubs() {
    }

    static void stubVersionQueries(RecipeTemplateRepository repo, Map<Long, RecipeTemplate> store) {
        when(repo.findGroup(anyLong())).thenAnswer(inv -> inGroup(store, inv.<Long>getArgument(0)));
        when(repo.findGroupIdsIn(anyCollection())).thenAnswer(inv -> {
            Collection<Long> groupIds = inv.getArgument(0);
            return store.values().stream().filter(recipe -> groupIds.contains(recipe.groupId())).toList();
        });
        when(repo.findPrimaryByCreatedBy(anyLong())).thenAnswer(inv -> store.values().stream()
                .filter(recipe -> inv.getArgument(0).equals(recipe.getCreatedBy()) && recipe.isPrimary())
                .toList());
        when(repo.findPrimaryByVisibilityAndCreatedByNot(any(), anyLong())).thenAnswer(inv -> store.values().stream()
                .filter(recipe -> recipe.getVisibility() == inv.getArgument(0)
                        && !inv.getArgument(1).equals(recipe.getCreatedBy()) && recipe.isPrimary())
                .toList());
        when(repo.setGroupName(anyLong(), nullable(String.class))).thenAnswer(inv -> {
            List<RecipeTemplate> group = inGroup(store, inv.<Long>getArgument(0));
            group.forEach(recipe -> recipe.setName(inv.getArgument(1)));
            return (long) group.size();
        });
        when(repo.setGroupVisibility(anyLong(), any(Visibility.class))).thenAnswer(inv -> {
            List<RecipeTemplate> group = inGroup(store, inv.<Long>getArgument(0));
            group.forEach(recipe -> recipe.setVisibility(inv.getArgument(1)));
            return (long) group.size();
        });
        when(repo.clearOtherPrimaries(anyLong(), anyLong())).thenAnswer(inv -> {
            List<RecipeTemplate> others = inGroup(store, inv.<Long>getArgument(0)).stream()
                    .filter(recipe -> !recipe.getId().equals(inv.<Long>getArgument(1))).toList();
            others.forEach(recipe -> recipe.setPrimaryVersion(false));
            return (long) others.size();
        });
        when(repo.setFields(anyLong(), anyLong(), anyMap())).thenAnswer(inv -> {
            RecipeTemplate recipe = store.get(inv.<Long>getArgument(0));
            if (recipe == null || !recipe.getCreatedBy().equals(inv.<Long>getArgument(1))) return Optional.empty();
            BeanWrapper bean = PropertyAccessorFactory.forBeanPropertyAccess(recipe);
            inv.<Map<String, Object>>getArgument(2).forEach(bean::setPropertyValue);
            return Optional.of(recipe);
        });
        when(repo.markPrimary(anyLong())).thenAnswer(inv -> {
            RecipeTemplate recipe = store.get(inv.<Long>getArgument(0));
            if (recipe == null) return 0L;
            recipe.setPrimaryVersion(true);
            return 1L;
        });
    }

    private static List<RecipeTemplate> inGroup(Map<Long, RecipeTemplate> store, Long groupId) {
        return store.values().stream().filter(recipe -> Objects.equals(recipe.groupId(), groupId)).toList();
    }
}
