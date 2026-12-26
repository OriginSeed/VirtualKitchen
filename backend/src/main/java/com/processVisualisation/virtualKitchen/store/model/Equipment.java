package com.processVisualisation.virtualKitchen.store.model;


import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.List;

/**
 * MongoDB document representing a piece of kitchen equipment (e.g. pan,
 * oven, mixer) in the store catalog. Referenced by identifier from
 * {@code Inventory} and {@link ItemCost} via {@link ItemType#EQUIPMENT}.
 */
@Data
@Document(collection = "equipment")
public class Equipment {

    public static final String SEQUENCE_NAME = "equipment_sequence";

    @Id
    private Long id;

    @Indexed(unique = true)
    private String name;

    private String description;

    /**
     * The equipment's global image, reused everywhere it appears rather than generated per
     * recipe. Populated by the admin global-asset image generation.
     */
    private String imageUrl;

    /** Which entry of the built-in list this is (see {@code EquipmentCatalogSeeder}); null for items added by hand. */
    private String catalogSlug;

    /** Emoji shown while there is no picture. */
    private String icon;

    /** Other names it is found by, e.g. "Skillet" for a frying pan. */
    private List<String> aliases;

    @CreatedDate
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;
}
