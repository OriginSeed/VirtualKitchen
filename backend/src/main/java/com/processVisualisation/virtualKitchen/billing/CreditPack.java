package com.processVisualisation.virtualKitchen.billing;

/**
 * A credit pack users can buy.
 *
 * @param pricePaise the price in paise (1/100 rupee), GST included
 */
public record CreditPack(String id, String label, int credits, long pricePaise, boolean enabled) {
}
