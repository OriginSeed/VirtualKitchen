package com.processVisualisation.virtualKitchen.store.repository;

import com.processVisualisation.virtualKitchen.store.model.Equipment;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

/**
 * Spring Data MongoDB repository for {@link Equipment} catalog documents,
 * keyed by the numeric sequence id assigned at creation time.
 */
public interface EquipmentRepository extends MongoRepository<Equipment, Long> {

    /** The items with this name, whatever the capitals. */
    List<Equipment> findByNameIgnoreCase(String name);
}
