package com.processVisualisation.virtualKitchen.store.catalog;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.processVisualisation.virtualKitchen.common.persistence.SequenceGeneratorService;
import com.processVisualisation.virtualKitchen.store.model.Equipment;
import com.processVisualisation.virtualKitchen.store.repository.EquipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.processVisualisation.virtualKitchen.store.catalog.IngredientCatalogSeeder.normalize;

/**
 * Fills the equipment catalog with common kitchen equipment ({@code equipment-catalog.json}), so there is something
 * to pick in the Pantry.
 * <p>
 * Safe to run at every start: an entry is matched to an existing item by catalog slug, else by name or alias, and
 * only fields that are still empty are filled. So a renamed item stays renamed and nothing is added twice.
 */
@Component
public class EquipmentCatalogSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EquipmentCatalogSeeder.class);
    private static final String RESOURCE = "equipment-catalog.json";

    private final EquipmentRepository equipment;
    private final SequenceGeneratorService sequences;
    private final boolean enabled;

    public EquipmentCatalogSeeder(EquipmentRepository equipment, SequenceGeneratorService sequences,
                                  @Value("${vk.catalog.seed-equipment.enabled:true}") boolean enabled) {
        this.equipment = equipment;
        this.sequences = sequences;
        this.enabled = enabled;
    }

    /** One entry of the seed list; {@code id} becomes the item's catalog slug. */
    record SeedEntry(String id, String name, String icon, String description, List<String> aliases) {
        SeedEntry {
            aliases = aliases == null ? List.of() : aliases;
        }
    }

    /** What one seeding pass did. */
    record SeedResult(int created, int linked) {}

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        try {
            SeedResult result = seed();
            log.info("event=equipment_catalog_seeded created={} linked={}", result.created(), result.linked());
        } catch (RuntimeException e) {
            // Never block startup over the catalog; the next start adds what is still missing.
            log.error("event=equipment_catalog_seed_failed errorType={}", e.getClass().getSimpleName(), e);
        }
    }

    SeedResult seed() {
        Set<String> slugs = new HashSet<>();
        Map<String, Equipment> unlinkedByName = new HashMap<>();
        for (Equipment item : equipment.findAll()) {
            if (item.getCatalogSlug() != null) slugs.add(item.getCatalogSlug());
            else unlinkedByName.putIfAbsent(normalize(item.getName()), item);
        }

        int created = 0, linked = 0;
        for (SeedEntry entry : readEntries()) {
            if (slugs.contains(entry.id())) continue;
            Equipment item = takeByName(entry, unlinkedByName);
            boolean isNew = item == null;
            if (isNew) item = newItem(entry);
            fillMissing(item, entry);
            try {
                equipment.save(item);
                if (isNew) created++;
                else linked++;
            } catch (DuplicateKeyException e) {
                log.warn("event=equipment_catalog_seed_skipped slug={} reason=duplicate_key", entry.id());
            }
        }
        return new SeedResult(created, linked);
    }

    /** An item added by hand that this entry describes, or null. It is taken out, so no second entry gets it. */
    private static Equipment takeByName(SeedEntry entry, Map<String, Equipment> unlinkedByName) {
        Equipment item = unlinkedByName.remove(normalize(entry.name()));
        for (String alias : entry.aliases()) {
            if (item != null) break;
            item = unlinkedByName.remove(normalize(alias));
        }
        return item;
    }

    private Equipment newItem(SeedEntry entry) {
        Equipment item = new Equipment();
        item.setId(sequences.generateSequence(Equipment.SEQUENCE_NAME));
        item.setName(entry.name());
        item.setCreatedAt(LocalDateTime.now());
        return item;
    }

    private static void fillMissing(Equipment item, SeedEntry entry) {
        item.setCatalogSlug(entry.id());
        if (!StringUtils.hasText(item.getIcon())) item.setIcon(entry.icon());
        if (!StringUtils.hasText(item.getDescription())) item.setDescription(entry.description());
        if (item.getAliases() == null || item.getAliases().isEmpty()) item.setAliases(entry.aliases());
        item.setUpdatedAt(LocalDateTime.now());
    }

    static List<SeedEntry> readEntries() {
        try (InputStream stream = new ClassPathResource(RESOURCE).getInputStream()) {
            return new ObjectMapper().readValue(stream, new TypeReference<>() {});
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load " + RESOURCE + " from the classpath", e);
        }
    }
}
