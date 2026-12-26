package com.processVisualisation.virtualKitchen.admin.config;

import com.processVisualisation.virtualKitchen.common.logging.FailureLogger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Admin runtime config: stores per-section overrides in Mongo, layered over application properties, and applies
 * them to the live beans without a restart. Overrides are re-applied at startup.
 * <p>
 * Every write is checked against the section's field catalog (only the offered dropdown values are accepted), then
 * applied, and only stored once applying succeeded, so a rejected change never reaches the database.
 */
@Service
public class RuntimeConfigService {

    private static final Logger log = LoggerFactory.getLogger(RuntimeConfigService.class);

    private final Map<String, ConfigSection> sections;
    private final RuntimeConfigOverridesRepository overridesRepository;
    private final AdminConfigAuditRepository auditRepository;
    /** Sections whose overrides couldn't be read at startup because the database didn't answer; tried again. */
    private final Set<String> notLoaded = ConcurrentHashMap.newKeySet();

    public RuntimeConfigService(List<ConfigSection> sections,
                                RuntimeConfigOverridesRepository overridesRepository,
                                AdminConfigAuditRepository auditRepository) {
        this.sections = sections.stream()
                .collect(Collectors.toMap(ConfigSection::id, Function.identity(), (a, b) -> {
                    throw new IllegalStateException("Duplicate config section id " + a.id());
                }, LinkedHashMap::new));
        this.overridesRepository = overridesRepository;
        this.auditRepository = auditRepository;
    }

    /**
     * Re-applies stored overrides at startup. A section whose overrides no longer apply keeps its baseline. Runs
     * first among the startup listeners: the quality levels load after it, once admin-added models are registered.
     * Nothing here may throw: an exception in a startup listener shuts the application down.
     */
    @EventListener(ApplicationReadyEvent.class)
    @org.springframework.core.annotation.Order(0)
    public void applyStoredOverrides() {
        sections.values().forEach(this::applyStored);
    }

    /** A section whose overrides couldn't be read at startup would run on its baseline for good; read it again. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void applyOverridesNotLoadedYet() {
        for (String sectionId : List.copyOf(notLoaded)) {
            applyStored(sections.get(sectionId));
        }
    }

    private synchronized void applyStored(ConfigSection section) {
        int count = 0;
        try {
            if (!section.available()) {
                return;
            }
            Map<String, String> overrides = storedOverrides(section);
            notLoaded.remove(section.id());
            if (overrides.isEmpty() && !section.applyAtStartup()) {
                return;
            }
            count = overrides.size();
            section.apply(overrides);
            log.info("event=runtime_config_overrides_applied section={} count={}", section.id(), count);
        } catch (DataAccessException e) {
            notLoaded.add(section.id());
            log.error("event=runtime_config_overrides_not_read section={} errorType={} using=baseline retry=true",
                    section.id(), e.getClass().getSimpleName());
        } catch (RuntimeException e) {
            log.warn("event=runtime_config_override_stale section={} count={} errorType={} error=\"{}\"",
                    section.id(), count, e.getClass().getSimpleName(), FailureLogger.oneLine(e.getMessage()));
        }
    }

    public List<SectionView> list() {
        return sections.values().stream().map(this::view).toList();
    }

    public SectionView get(String sectionId) {
        return view(require(sectionId));
    }

    /**
     * Applies {@code changes} on top of the section's current overrides. A value equal to the field's baseline
     * removes that override.
     *
     * @throws IllegalArgumentException for an unknown section/field, a value that is not offered, or an invalid
     *         combination (the live config and the stored overrides are then unchanged)
     */
    // Every change is synchronized: two admins saving at once would each start from the same stored values, and the
    // slower one would drop the other's change.
    public synchronized SectionView update(String sectionId, Map<String, String> changes, Long adminId) {
        ConfigSection section = requireAvailable(sectionId);
        Map<String, String> current = storedOverrides(section);
        Map<String, ConfigField> fields = fieldsByKey(section, current);

        Map<String, String> next = new LinkedHashMap<>(current);
        Map<String, String> before = new LinkedHashMap<>();
        Map<String, String> after = new LinkedHashMap<>();
        for (Map.Entry<String, String> change : changes.entrySet()) {
            ConfigField field = fields.get(change.getKey());
            if (field == null) {
                throw new IllegalArgumentException("Unknown setting '" + change.getKey() + "' in " + section.label());
            }
            String value = change.getValue() == null ? "" : change.getValue().trim();
            if (!field.accepts(value)) {
                throw new IllegalArgumentException("'" + value + "' is not an allowed value for " + field.label());
            }
            boolean isBaseline = field.type() != ConfigField.Type.SECRET && value.equals(field.baseline());
            String previous = current.get(field.key());
            if (isBaseline) {
                next.remove(field.key());
            } else {
                next.put(field.key(), value);
            }
            if (!Objects.equals(previous, next.get(field.key()))) {
                before.put(field.key(), previous == null ? "" : section.forAudit(field.key(), previous));
                after.put(field.key(), isBaseline ? "" : section.forAudit(field.key(), value));
            }
        }
        if (after.isEmpty()) {
            return view(section);
        }

        section.apply(next);
        save(section, next, adminId);
        audit(section, "UPDATE", adminId, before, after);
        log.info("event=admin_config_updated section={} changedCount={} overrideCount={} adminId={}",
                section.id(), after.size(), next.size(), adminId);
        return view(section);
    }

    /** Drops every override in the section and re-applies the baseline. */
    public synchronized SectionView reset(String sectionId, Long adminId) {
        ConfigSection section = requireAvailable(sectionId);
        Map<String, String> current = storedOverrides(section);
        section.apply(Map.of());
        overridesRepository.deleteById(section.id());
        if (!current.isEmpty()) {
            Map<String, String> before = new LinkedHashMap<>();
            current.forEach((key, value) -> before.put(key, section.forAudit(key, value)));
            audit(section, "RESET", adminId, before, Map.of());
        }
        log.info("event=admin_config_reset section={} clearedCount={} adminId={}", section.id(), current.size(), adminId);
        return view(section);
    }

    /**
     * Applies the section's stored overrides again, e.g. after something the section reads besides its overrides
     * changed (admin-added models).
     *
     * @throws IllegalArgumentException if they no longer apply; the live config is then unchanged
     */
    public synchronized void reapply(String sectionId) {
        ConfigSection section = requireAvailable(sectionId);
        section.apply(storedOverrides(section));
    }

    /** Drops the section's overrides whose key matches {@code keyFilter} (e.g. those of a deleted model). */
    public void dropOverrides(String sectionId, Predicate<String> keyFilter, Long adminId) {
        dropOverrides(sectionId, (key, value) -> keyFilter.test(key), adminId);
    }

    /** Drops the section's overrides whose key and value match {@code filter}. */
    public synchronized void dropOverrides(String sectionId, BiPredicate<String, String> filter, Long adminId) {
        ConfigSection section = requireAvailable(sectionId);
        Map<String, String> current = storedOverrides(section);
        Map<String, String> next = new LinkedHashMap<>(current);
        next.entrySet().removeIf(entry -> filter.test(entry.getKey(), entry.getValue()));
        if (next.size() != current.size()) {
            save(section, next, adminId);
        }
    }

    /** Records an admin change made outside the field catalog (e.g. a model added or deleted). */
    public void audit(String sectionId, String action, Long adminId, Map<String, String> before, Map<String, String> after) {
        audit(require(sectionId), action, adminId, before, after);
    }

    private SectionView view(ConfigSection section) {
        Map<String, String> overrides = section.available() ? storedOverrides(section) : Map.of();
        return new SectionView(section.id(), section.label(), section.description(), section.available(),
                section.unavailableReason(), section.fields(overrides));
    }

    /** The section's stored overrides, decoded for {@link ConfigSection#apply}. */
    private Map<String, String> storedOverrides(ConfigSection section) {
        Optional<RuntimeConfigOverrides> stored = overridesRepository.findById(section.id());
        Map<String, String> decoded = new LinkedHashMap<>();
        stored.ifPresent(doc -> doc.valueMap().forEach((key, value) -> decoded.put(key, section.fromStored(key, value))));
        return decoded;
    }

    private void save(ConfigSection section, Map<String, String> overrides, Long adminId) {
        if (overrides.isEmpty()) {
            overridesRepository.deleteById(section.id());
            return;
        }
        RuntimeConfigOverrides doc = overridesRepository.findById(section.id()).orElseGet(() -> {
            RuntimeConfigOverrides created = new RuntimeConfigOverrides();
            created.setSection(section.id());
            return created;
        });
        Map<String, String> encoded = new LinkedHashMap<>();
        overrides.forEach((key, value) -> encoded.put(key, section.toStored(key, value)));
        doc.putValues(encoded);
        doc.setVersion(doc.getVersion() + 1);
        doc.setUpdatedBy(adminId);
        doc.setUpdatedAt(LocalDateTime.now());
        overridesRepository.save(doc);
    }

    private void audit(ConfigSection section, String action, Long adminId,
                       Map<String, String> before, Map<String, String> after) {
        AdminConfigAudit entry = new AdminConfigAudit();
        entry.setSection(section.id());
        entry.setAction(action);
        entry.setAdminId(adminId);
        entry.setBefore(ConfigEntry.listOf(before));
        entry.setAfter(ConfigEntry.listOf(after));
        entry.setAt(LocalDateTime.now());
        auditRepository.save(entry);
    }

    private static Map<String, ConfigField> fieldsByKey(ConfigSection section, Map<String, String> overrides) {
        return section.fields(overrides).stream()
                .collect(Collectors.toMap(ConfigField::key, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    private ConfigSection require(String sectionId) {
        ConfigSection section = sections.get(sectionId);
        if (section == null) {
            throw new IllegalArgumentException("Unknown config section '" + sectionId + "'");
        }
        return section;
    }

    private ConfigSection requireAvailable(String sectionId) {
        ConfigSection section = require(sectionId);
        if (!section.available()) {
            throw new IllegalArgumentException(section.label() + " can't be edited: " + section.unavailableReason());
        }
        return section;
    }

    /** A section as the admin UI shows it. */
    public record SectionView(String id, String label, String description, boolean available,
                              String unavailableReason, List<ConfigField> fields) {
    }
}
