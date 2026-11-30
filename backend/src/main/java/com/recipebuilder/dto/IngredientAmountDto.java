// RB-291

package com.recipebuilder.dto;

/**
 * RB-291: one ingredient's numeric amount, for scaling the recipe's servings.
 *
 * Alongside {@code ingredients}, not instead of it - the frontend shows the
 * rich original phrase at the recipe's own serving count, and only falls
 * back to rebuilding a line from this amount and unit once the cook has
 * changed the serving count. See docs/recipe-scaling-contract.md.
 *
 * {@code us} and {@code metric} are Spoonacular's own conversions of the same
 * amount, for the Ingredients card's Original / US / Metric switch.
 */
public record IngredientAmountDto(String name, double amount, String unit,
        Measure us, Measure metric) {

    /** For the call sites that have no US or metric conversion to give. */
    public IngredientAmountDto(String name, double amount, String unit) {
        this(name, amount, unit, null, null);
    }

    /** The same amount in one system, null when Spoonacular sent none. */
    public record Measure(double amount, String unit) {
    }
}
