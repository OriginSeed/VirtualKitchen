package com.processVisualisation.virtualKitchen.kitchen.service;

import com.processVisualisation.virtualKitchen.common.persistence.SequenceGeneratorService;
import com.processVisualisation.virtualKitchen.kitchen.dto.InventoryRequestDTO;
import com.processVisualisation.virtualKitchen.kitchen.dto.InventoryResponseDTO;
import com.processVisualisation.virtualKitchen.kitchen.mapper.InventoryMapper;
import com.processVisualisation.virtualKitchen.kitchen.model.Inventory;
import com.processVisualisation.virtualKitchen.kitchen.repository.InventoryRepository;
import com.processVisualisation.virtualKitchen.store.model.Equipment;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.model.ItemType;
import com.processVisualisation.virtualKitchen.store.repository.EquipmentRepository;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.BulkOperationException;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Manages inventory items that may be scoped to a kitchen or to a user. When
 * adding or updating stock, kitchen-scoped matches are preferred over
 * user-scoped matches; if no existing record is found a new one is created
 * with an id generated via {@link SequenceGeneratorService}, otherwise the
 * existing record's quantity is atomically incremented (after converting the
 * added amount into the record's unit). Kitchen-scoped lookups are
 * enriched with the item's display name via the ingredient/equipment
 * repositories.
 */
@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);

    /** MongoDB's code for a unique index refusing a write. */
    private static final int DUPLICATE_KEY = 11000;

    @Autowired
    private InventoryRepository repo;

    @Autowired
    private InventoryMapper mapper;

    @Autowired
    private IngredientRepository ingredientRepository;

    @Autowired
    private EquipmentRepository equipmentRepository;

    @Autowired
    private SequenceGeneratorService seq;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private UnitConversionService unitConversionService;

    /**
     * Creates a new inventory record or increments the quantity of an
     * existing one. Kitchen-scoped inventory is looked up first when
     * {@code dto.getKitchenId()} is present; if no match is found (or no
     * kitchen id was supplied) the method falls back to a user-scoped lookup.
     * When no existing record matches, a new one is created with a generated
     * id. Otherwise the requested amount is converted into the existing
     * record's unit (500 GRAM added to a KG row adds 0.5) and applied with a
     * single atomic {@code $inc}, so concurrent additions and recipe-order
     * reservations on the same row are never lost. If an existing record has
     * no kitchen id set but the request supplies one, it is backfilled.
     *
     * @param dto the item being added/updated, including its user/kitchen
     *            scope, item type/id, quantity and unit
     * @return the resulting inventory record's current state
     * @throws com.processVisualisation.virtualKitchen.store.units.UnitConversionException
     *         when the quantity cannot be converted into the existing record's unit
     */
    public InventoryResponseDTO addOrUpdate(InventoryRequestDTO dto){
        Inventory inv = findExisting(dto);

        if (inv == null) {
            Inventory fresh = mapper.toEntity(dto);
            fresh.setId(seq.generateSequence(Inventory.SEQUENCE_NAME));
            fresh.setLastUpdated(LocalDateTime.now());
            try {
                // insert, not save: with the unique kitchen+item index, a concurrent add of the same item fails here
                // instead of creating a second row.
                Inventory created = repo.insert(fresh);
                log.info("event=inventory_updated inventoryId={} kitchenId={} userId={} itemType={} itemId={} created=true",
                        fresh.getId(), fresh.getKitchenId(), fresh.getUserId(), fresh.getItemType(), fresh.getItemId());
                return mapper.toDTO(created);
            } catch (DuplicateKeyException concurrentAdd) {
                // Lost the race to create the row: add to the one that won, below.
                inv = findExisting(dto);
                if (inv == null) {
                    throw concurrentAdd;
                }
            }
        }

        double delta = quantityInRowUnit(dto, inv);
        Update update = new Update().inc("quantity", delta).set("lastUpdated", LocalDateTime.now());
        // If inventory existed but didn't have kitchenId set, and request provides it, persist it
        if (inv.getKitchenId() == null && dto.getKitchenId() != null) {
            update.set("kitchenId", dto.getKitchenId());
        }
        Inventory updated = mongoTemplate.findAndModify(
                Query.query(where("_id").is(inv.getId())), update,
                FindAndModifyOptions.options().returnNew(true), Inventory.class);
        log.info("event=inventory_updated inventoryId={} kitchenId={} userId={} itemType={} itemId={} created=false unitConverted={}",
                inv.getId(), inv.getKitchenId() != null ? inv.getKitchenId() : dto.getKitchenId(), inv.getUserId(),
                inv.getItemType(), inv.getItemId(), dto.getUnit() != null && inv.getUnit() != null && dto.getUnit() != inv.getUnit());
        return mapper.toDTO(updated != null ? updated : inv);
    }

    /**
     * Adds several items to one kitchen, reading and writing once instead of once per item. An item that is already
     * there, or is listed twice, gets the amounts added up. Nothing is stored when one of the amounts can't be
     * converted into its row's unit.
     *
     * @param items all for the same user and kitchen
     * @throws com.processVisualisation.virtualKitchen.store.units.UnitConversionException when an amount can't be added
     */
    public void addAll(List<InventoryRequestDTO> items) {
        if (items.isEmpty()) return;
        Map<String, Inventory> rows = rowsFor(items);
        Map<Long, Double> added = new LinkedHashMap<>();
        List<Inventory> fresh = new ArrayList<>();
        for (InventoryRequestDTO item : items) {
            Inventory row = rows.get(keyOf(item.getItemType(), item.getItemId()));
            if (row == null) {
                row = mapper.toEntity(item);
                rows.put(keyOf(item.getItemType(), item.getItemId()), row);
                fresh.add(row);
            } else if (row.getId() == null) {
                row.setQuantity(row.getQuantity() + quantityInRowUnit(item, row));
            } else {
                added.merge(row.getId(), quantityInRowUnit(item, row), Double::sum);
            }
        }

        LocalDateTime now = LocalDateTime.now();
        Long kitchenId = items.get(0).getKitchenId();
        BulkOperations writes = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, Inventory.class);
        added.forEach((id, amount) -> writes.updateOne(Query.query(where("_id").is(id)),
                new Update().inc("quantity", amount).set("lastUpdated", now).set("kitchenId", kitchenId)));
        if (!fresh.isEmpty()) {
            long id = seq.generateSequences(Inventory.SEQUENCE_NAME, fresh.size());
            for (Inventory row : fresh) {
                row.setId(id++);
                row.setLastUpdated(now);
                writes.insert(row);
            }
        }
        try {
            writes.execute();
        } catch (DuplicateKeyException | BulkOperationException partly) {
            if (partly instanceof BulkOperationException bulk
                    && bulk.getErrors().stream().anyMatch(error -> error.getCode() != DUPLICATE_KEY)) {
                throw partly;
            }
            // Another server created the same row in between; everything else is stored. Add to the row that is there.
            fresh.stream()
                    .filter(row -> !mongoTemplate.exists(Query.query(where("_id").is(row.getId())), Inventory.class))
                    .forEach(row -> addOrUpdate(requestOf(row)));
        }
        log.info("event=inventory_items_added kitchenId={} updated={} created={}", kitchenId, added.size(), fresh.size());
    }

    /** The rows the items would be added to, as {@link #findExisting} picks them. */
    private Map<String, Inventory> rowsFor(List<InventoryRequestDTO> items) {
        Map<String, Inventory> rows = new HashMap<>();
        oldestFirst(repo.findByKitchenId(items.get(0).getKitchenId()))
                .forEach(row -> rows.putIfAbsent(keyOf(row.getItemType(), row.getItemId()), row));
        if (items.stream().anyMatch(item -> !rows.containsKey(keyOf(item.getItemType(), item.getItemId())))) {
            // Rows from before items belonged to a kitchen.
            oldestFirst(repo.findByUserId(items.get(0).getUserId())).stream()
                    .filter(row -> row.getKitchenId() == null)
                    .forEach(row -> rows.putIfAbsent(keyOf(row.getItemType(), row.getItemId()), row));
        }
        return rows;
    }

    private static List<Inventory> oldestFirst(List<Inventory> rows) {
        return rows.stream().sorted(Comparator.comparing(Inventory::getId)).toList();
    }

    private static String keyOf(ItemType type, Long itemId) {
        return type + ":" + itemId;
    }

    private static InventoryRequestDTO requestOf(Inventory row) {
        InventoryRequestDTO request = new InventoryRequestDTO();
        request.setUserId(row.getUserId());
        request.setKitchenId(row.getKitchenId());
        request.setItemType(row.getItemType());
        request.setItemId(row.getItemId());
        request.setQuantity(row.getQuantity());
        request.setUnit(row.getUnit());
        return request;
    }

    /**
     * Checks that {@link #addOrUpdate} can apply {@code dto} — in particular that its quantity can be
     * converted into the unit of the inventory row it would add to — without changing anything.
     *
     * @throws com.processVisualisation.virtualKitchen.store.units.UnitConversionException when it cannot
     */
    public void validateAdd(InventoryRequestDTO dto) {
        Inventory inv = findExisting(dto);
        if (inv != null) {
            quantityInRowUnit(dto, inv);
        }
    }

    private Inventory findExisting(InventoryRequestDTO dto) {
        Inventory inv = null;

        // Prefer kitchen-scoped inventory when kitchenId is provided
        if (dto.getKitchenId() != null) {
            inv = repo.findFirstByKitchenIdAndItemTypeAndItemIdOrderByIdAsc(
                    dto.getKitchenId(), dto.getItemType(), dto.getItemId()
            ).orElse(null);
        }

        // Fallback to user-scoped inventory for backward compatibility; a row of another of the user's kitchens is not it.
        if (inv == null) {
            inv = repo.findFirstByUserIdAndItemTypeAndItemIdOrderByIdAsc(
                    dto.getUserId(), dto.getItemType(), dto.getItemId()
            ).filter(row -> dto.getKitchenId() == null || row.getKitchenId() == null).orElse(null);
        }
        return inv;
    }

    /** {@code dto}'s quantity expressed in {@code inv}'s unit. */
    private double quantityInRowUnit(InventoryRequestDTO dto, Inventory inv) {
        if (dto.getUnit() == null || inv.getUnit() == null || dto.getUnit() == inv.getUnit()) {
            return dto.getQuantity();
        }
        Ingredient ingredient = dto.getItemType() == ItemType.INGREDIENT
                ? ingredientRepository.findById(dto.getItemId()).orElse(null)
                : null;
        return unitConversionService.convert(dto.getQuantity(), dto.getUnit().name(), inv.getUnit(), ingredient).value();
    }

    /**
     * Fetches all inventory items owned directly by the given user.
     *
     * @param userId id of the owning user
     * @return the user's inventory items
     */
    public List<InventoryResponseDTO> getByUser(Long userId){
        return repo.findByUserId(userId)
                .stream()
                .map(mapper::toDTO)
                .collect(Collectors.toList());
    }

    /**
     * Fetches all inventory items allocated to the given kitchen, enriching
     * each result with the item's display name, catalog image URL and icon looked
     * up from the ingredient or equipment repository based on its item type.
     *
     * @param kitchenId id of the kitchen
     * @return the kitchen's inventory items, with item names, image URLs and icons populated
     */
    public List<InventoryResponseDTO> getByKitchen(Long kitchenId){
        List<Inventory> rows = repo.findByKitchenId(kitchenId);

        // One catalog query per item type for the whole pantry, not one per row.
        Map<Long, Ingredient> ingredients = new HashMap<>();
        ingredientRepository.findAllById(idsOf(rows, ItemType.INGREDIENT))
                .forEach(ing -> ingredients.put(ing.getId(), ing));
        Map<Long, Equipment> equipment = new HashMap<>();
        equipmentRepository.findAllById(idsOf(rows, ItemType.EQUIPMENT))
                .forEach(eq -> equipment.put(eq.getId(), eq));

        return rows.stream()
                .map(inv -> {
                    InventoryResponseDTO dto = mapper.toDTO(inv);
                    // Enrich with item name and catalog image similar to KitchenInventoryService
                    if (inv.getItemType() == ItemType.INGREDIENT && ingredients.containsKey(inv.getItemId())) {
                        Ingredient ing = ingredients.get(inv.getItemId());
                        dto.setItemName(ing.getName());
                        dto.setImageUrl(ing.getImageUrl());
                        dto.setIcon(ing.getIcon());
                    } else if (inv.getItemType() == ItemType.EQUIPMENT && equipment.containsKey(inv.getItemId())) {
                        Equipment eq = equipment.get(inv.getItemId());
                        dto.setItemName(eq.getName());
                        dto.setImageUrl(eq.getImageUrl());
                        dto.setIcon(eq.getIcon());
                    }
                    return dto;
                })
                .collect(Collectors.toList());
    }

    private static Set<Long> idsOf(List<Inventory> rows, ItemType type) {
        return rows.stream()
                .filter(inv -> inv.getItemType() == type && inv.getItemId() != null)
                .map(Inventory::getItemId)
                .collect(Collectors.toSet());
    }
}
