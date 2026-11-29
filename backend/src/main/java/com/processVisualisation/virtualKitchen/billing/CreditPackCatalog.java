package com.processVisualisation.virtualKitchen.billing;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * The live list of credit packs: the configured ones ({@code billing.packs}) as edited by the admin "Credit packs"
 * section. The server always prices an order from here; the browser only ever names a pack id.
 */
@Component
public class CreditPackCatalog {

    private final List<CreditPack> baseline;
    private volatile List<CreditPack> packs;

    public CreditPackCatalog(BillingProperties properties) {
        this.baseline = properties.getPacks().stream()
                .map(p -> new CreditPack(p.getId(), p.getLabel(), p.getCredits(), p.getPricePaise(), p.isEnabled()))
                .toList();
        this.packs = baseline;
    }

    /** The configured packs, before any admin edit. */
    public List<CreditPack> baseline() {
        return baseline;
    }

    /** Every pack, enabled or not, in display order. */
    public List<CreditPack> all() {
        return packs;
    }

    /** The packs users can buy. */
    public List<CreditPack> enabled() {
        return packs.stream().filter(CreditPack::enabled).filter(CreditPackCatalog::valid).toList();
    }

    public Optional<CreditPack> findEnabled(String id) {
        return enabled().stream().filter(p -> p.id().equals(id)).findFirst();
    }

    /** Replaces the live packs (the admin section's apply). */
    public void replace(List<CreditPack> updated) {
        this.packs = List.copyOf(updated);
    }

    /** Razorpay's minimum order is ₹1 (100 paise); a pack must also grant something. */
    static boolean valid(CreditPack pack) {
        return pack.id() != null && !pack.id().isBlank() && pack.credits() > 0 && pack.pricePaise() >= 100;
    }
}
