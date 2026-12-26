package com.processVisualisation.virtualKitchen.admin.config.sections;

import com.processVisualisation.virtualKitchen.admin.config.ConfigField;
import com.processVisualisation.virtualKitchen.admin.config.ConfigSection;
import com.processVisualisation.virtualKitchen.billing.CreditPack;
import com.processVisualisation.virtualKitchen.billing.CreditPackCatalog;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Credit packs: for each configured pack ({@code billing.packs}), whether it is on sale, how many credits it gives
 * and its price. Applied to {@link CreditPackCatalog}. A price change applies to orders opened afterwards only: every
 * purchase stores the credits and price it was opened with.
 */
@Component
@Order(15)
public class CreditPacksConfigSection implements ConfigSection {

    static final String PREFIX = "pack.";

    private static final List<String> CREDITS = Fields.values(25, 50, 100, 200, 250, 500, 750, 1000, 1200, 1500,
            2000, 2500, 3000, 5000, 10000);
    /** Prices in paise, shown to the admin as rupees in the help text. */
    private static final List<String> PRICES = Fields.values(4900, 9900, 14900, 19900, 24900, 29900, 39900, 44900,
            49900, 59900, 74900, 79900, 99900, 129900, 149900, 199900, 229900, 249900, 299900, 499900, 999900);

    private final CreditPackCatalog catalog;

    public CreditPacksConfigSection(CreditPackCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public String id() {
        return "credit-packs";
    }

    @Override
    public String label() {
        return "Credit packs";
    }

    @Override
    public String description() {
        return "The credit packs users can buy, with their credits and price (in paise, GST included: 9900 = ₹99). "
                + "Changes apply to new orders only.";
    }

    @Override
    public List<ConfigField> fields(Map<String, String> overrides) {
        List<ConfigField> fields = new ArrayList<>();
        for (CreditPack pack : catalog.baseline()) {
            String group = pack.label() + " (" + pack.id() + ")";
            String prefix = PREFIX + pack.id() + ".";
            fields.add(Fields.toggle(prefix + "enabled", "On sale", group, pack.enabled(), overrides,
                    "Offered under Buy credits on the Account page."));
            fields.add(Fields.select(prefix + "credits", "Credits", group, CREDITS, pack.credits(), overrides,
                    "Credits added to the balance when paid."));
            fields.add(Fields.select(prefix + "pricePaise", "Price (paise)", group, PRICES, pack.pricePaise(),
                    overrides, "What the user pays, in paise, GST included (9900 = ₹99)."));
        }
        return fields;
    }

    @Override
    public void apply(Map<String, String> overrides) {
        Fields.requireKnown(overrides, fields(Map.of()));
        List<CreditPack> packs = new ArrayList<>();
        for (CreditPack pack : catalog.baseline()) {
            String prefix = PREFIX + pack.id() + ".";
            boolean enabled = overrides.containsKey(prefix + "enabled")
                    ? Boolean.parseBoolean(overrides.get(prefix + "enabled")) : pack.enabled();
            int credits = Fields.intValue(overrides, prefix + "credits", pack.credits());
            long price = Fields.longValue(overrides, prefix + "pricePaise", pack.pricePaise());
            if (credits <= 0 || price < 100) {
                throw new IllegalArgumentException("Pack '" + pack.id() + "' needs credits above 0 and a price of "
                        + "at least 100 paise (₹1)");
            }
            packs.add(new CreditPack(pack.id(), pack.label(), credits, price, enabled));
        }
        catalog.replace(packs);
    }
}
