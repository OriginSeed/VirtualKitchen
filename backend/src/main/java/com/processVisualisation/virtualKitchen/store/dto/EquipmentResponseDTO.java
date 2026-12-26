package com.processVisualisation.virtualKitchen.store.dto;

import lombok.Builder;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Response payload representing an equipment catalog entry, including its
 * identifier and creation/update timestamps.
 */
@Data
@Builder
public class EquipmentResponseDTO {
    private Long id;
    private String name;
    private String description;
    private String imageUrl;
    private String icon;
    private List<String> aliases;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
