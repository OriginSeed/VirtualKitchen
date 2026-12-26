package com.processVisualisation.virtualKitchen.store.catalog;

import com.processVisualisation.virtualKitchen.common.persistence.SequenceGeneratorService;
import com.processVisualisation.virtualKitchen.common.web.InputLimits;
import com.processVisualisation.virtualKitchen.store.model.Equipment;
import com.processVisualisation.virtualKitchen.store.repository.EquipmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EquipmentCatalogSeederTest {

    private final Map<Long, Equipment> stored = new LinkedHashMap<>();
    private final EquipmentRepository repository = mock(EquipmentRepository.class);
    private final SequenceGeneratorService sequences = mock(SequenceGeneratorService.class);

    @BeforeEach
    void setUp() {
        AtomicLong ids = new AtomicLong(100);
        when(sequences.generateSequence(anyString())).thenAnswer(invocation -> ids.incrementAndGet());
        when(repository.findAll()).thenAnswer(invocation -> new ArrayList<>(stored.values()));
        when(repository.save(any(Equipment.class))).thenAnswer(invocation -> {
            Equipment item = invocation.getArgument(0);
            stored.put(item.getId(), item);
            return item;
        });
    }

    @Test
    void fillsAnEmptyCatalogOnce() {
        EquipmentCatalogSeeder seeder = seeder(true);
        int listed = EquipmentCatalogSeeder.readEntries().size();

        assertEquals(new EquipmentCatalogSeeder.SeedResult(listed, 0), seeder.seed());
        Equipment pan = bySlug("frying-pan");
        assertEquals("Frying Pan", pan.getName());
        assertTrue(pan.getAliases().contains("Skillet"));

        assertEquals(new EquipmentCatalogSeeder.SeedResult(0, 0), seeder.seed(), "a second start adds nothing");
        assertEquals(listed, stored.size());
    }

    @Test
    void keepsWhatAnAdminAddedOrRenamed() {
        Equipment skillet = new Equipment();
        skillet.setId(3L);
        skillet.setName("skillet");
        skillet.setDescription("Our cast iron one");
        stored.put(3L, skillet);
        EquipmentCatalogSeeder seeder = seeder(true);

        assertEquals(1, seeder.seed().linked());
        assertEquals("skillet", bySlug("frying-pan").getName(), "found by another name, and keeps its own");
        assertEquals("Our cast iron one", bySlug("frying-pan").getDescription());

        bySlug("whisk").setName("Big Whisk");
        assertEquals(new EquipmentCatalogSeeder.SeedResult(0, 0), seeder.seed());
        assertEquals("Big Whisk", bySlug("whisk").getName());
    }

    @Test
    void doesNothingWhileSwitchedOff() {
        seeder(false).run(null);
        verifyNoInteractions(repository, sequences);
    }

    @Test
    void theListHasNoDoublesAndFitsTheLimits() {
        List<EquipmentCatalogSeeder.SeedEntry> entries = EquipmentCatalogSeeder.readEntries();
        assertEquals(entries.size(), entries.stream().map(EquipmentCatalogSeeder.SeedEntry::id).distinct().count());
        assertEquals(entries.size(), entries.stream().map(entry -> IngredientCatalogSeeder.normalize(entry.name())).distinct().count());
        assertTrue(entries.stream().allMatch(entry -> entry.icon() != null && entry.name().length() <= InputLimits.NAME));
    }

    private EquipmentCatalogSeeder seeder(boolean enabled) {
        return new EquipmentCatalogSeeder(repository, sequences, enabled);
    }

    private Equipment bySlug(String slug) {
        return stored.values().stream().filter(item -> slug.equals(item.getCatalogSlug())).findFirst().orElseThrow();
    }
}
