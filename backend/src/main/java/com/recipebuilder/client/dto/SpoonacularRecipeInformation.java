package com.recipebuilder.client.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Matches Spoonacular's /recipes/{id}/information reply.
 *
 * They send about 37 top-level fields; these eleven are the ones the detail
 * page needs. Their `summary` is deliberately not among them - see
 * docs/recipe-detail-contract.md before adding it.
 *
 * Every record here ignores unknown fields, because we declare eleven of
 * their 37 and Jackson refuses the whole reply over a single field it was not
 * told about.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SpoonacularRecipeInformation(
        long id,
        String title,
        String image,
        int servings,
        int readyInMinutes,
        /**
         * RB-193: in CENTS, not dollars. 195.54 means $1.96. It was always in
         * this reply and was being dropped - converting it costs no quota.
         */
        double pricePerServing,
        boolean vegetarian,
        boolean vegan,
        boolean glutenFree,
        boolean dairyFree,
        List<ExtendedIngredient> extendedIngredients,
        List<AnalyzedInstruction> analyzedInstructions,
        Nutrition nutrition) {

    /**
    * RB-203: "name" and "aisle" joined it when the shopping list moved to
    * this page. The name is what gets matched against the cook's pantry, and
    * the aisle is the supermarket section the list groups by. Both were
    * already arriving in this reply and being dropped.
    */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExtendedIngredient(String name, String original, String aisle,
            double amount, String unit, Measures measures) {

        /** The shape this record had before RB-291, for the call sites that
         *  don't need a scalable amount. */
        public ExtendedIngredient(String name, String original, String aisle) {
            this(name, original, aisle, 0, null, null);
        }

        /** The shape before the US/metric switch, for the call sites that
         *  don't need either conversion. */
        public ExtendedIngredient(String name, String original, String aisle,
                double amount, String unit) {
            this(name, original, aisle, amount, unit, null);
        }
    }

    /** Their own conversion of one ingredient's amount into each system. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Measures(Measure us, Measure metric) {
    }

    /** unitShort rather than unitLong: "tsp" and "g", not "teaspoon" and "grams". */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Measure(double amount, String unitShort) {
    }

    /**
     * The structured instructions. Spoonacular also sends a plain
     * `instructions` string, but that one is HTML; this is the only form we
     * read.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AnalyzedInstruction(List<Step> steps) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Step(int number, String step) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Nutrition(List<Nutrient> nutrients) {
    }

    /**
     * RB-277: percentOfDailyNeeds was in every reply all along and was being
     * dropped. A Double, not a double, so "they did not send one" stays null.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Nutrient(String name, double amount, String unit, Double percentOfDailyNeeds) {

        /** The old three-value form, kept so no existing call site breaks. */
        public Nutrient(String name, double amount, String unit) {
            this(name, amount, unit, null);
        }
    }
}
