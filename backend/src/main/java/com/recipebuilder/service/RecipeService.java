package com.recipebuilder.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import com.recipebuilder.client.SpoonacularClient;
import com.recipebuilder.client.dto.SpoonacularPriceBreakdown;
import com.recipebuilder.client.dto.SpoonacularRecipeInformation;
import com.recipebuilder.client.dto.SpoonacularSearchResult;
import com.recipebuilder.dto.DietaryRestrictions;
import com.recipebuilder.dto.RecipeCostDto;
import com.recipebuilder.dto.RecipeDetailDto;
import com.recipebuilder.dto.RecipeSummaryDto;
import com.recipebuilder.dto.IngredientAmountDto;
import com.recipebuilder.dto.ShoppingItemDto;
import com.recipebuilder.exception.InvalidInputException;
import com.recipebuilder.repository.FavoriteRepository;

/**
 * Turns Spoonacular's data into ours.
 *
 * Knows nothing about HTTP - no requests, no responses, no status codes. It
 * takes an ingredient name and gives back recipes in our own shape, which is
 * what lets it be tested with the client mocked out entirely.
 */
@Service
public class RecipeService {

    /** How many recipes to ask Spoonacular for. One search costs one point. */
    private static final int HOW_MANY_RECIPES = 10;

    /** The agreed wording from docs/error-shape.md. Change it there first. */
    private static final String NOT_SUPPORTED = "That dietary filter is not one we support.";

    private final SpoonacularClient client;

    private final FavoriteRepository favorites;
    
    public RecipeService(SpoonacularClient client, FavoriteRepository favorites) {
    this.client = client;
    this.favorites = favorites;
}

    /**
     * Finds recipes using one or more ingredients, optionally narrowed by diet
     * and intolerances.
     *
     * The result is cached for an hour, so searching the same thing twice costs
     * one Spoonacular point rather than two. 150 points a day is shared across
     * the whole team.
     *
     * The cache key comes from IngredientsCacheKeyGenerator, which cleans and
     * SORTS the ingredients and the filters first - so "eggs,milk" and
     * "milk,eggs" are one entry rather than two.
     *
     * Note: @Cacheable works through a Spring proxy, so this only takes effect
     * when the method is called from OUTSIDE the class.
     *
     * @param ingredients what the user typed, e.g. "eggs, milk, flour"
     * @param choices     the cook's diet and intolerances, "none" meaning no filter
     * @param sort        the sort order from the web address; blank or null means the the default
     * @return recipes in our shape, or an empty list if nothing matched
     */
    @Cacheable(cacheNames = "recipeSearches", keyGenerator = "ingredientsCacheKey")
    public List<RecipeSummaryDto> searchByIngredients(String ingredients, DietaryRestrictions choices, String sort) {

        // STEP 0: clean the text up before doing anything with it, and refuse
        // an empty search before spending one of our 150 daily points on it.
        String cleaned = IngredientList.normalise(ingredients);

        if (cleaned.isEmpty()) {
            throw new InvalidInputException("Please enter at least one ingredient.");
        }

        // Clean the filters, then refuse any value we do not offer. Spoonacular
        // would quietly ignore it, and a silently ignored peanut filter is a
        // safety problem.
        DietaryRestrictions checked = RestrictionsCleaner.clean(choices);
        refuseUnsupported(checked);

        // RB-224: same idea for the sort. Spoonacular quieltly ignores a sort it
        // does not recongise. so refuse it here before spending a point.

        String chosenSort = SortOrderCleaner.clean(sort);
        if (!SortOrderCleaner.isSupported(chosenSort)) {
            throw new InvalidInputException("That sort order is not one we support.");
        }

        // STEP 1: ask Spoonacular. What comes back is in THEIR shape.
        //
        // We send the cleaned list, not the raw text, so the thing we searched
        // for is exactly the thing the cache key was built from.
        List<SpoonacularSearchResult> theirResults =
                client.searchByIngredients(cleaned, HOW_MANY_RECIPES, checked, chosenSort);

        // STEP 2: copy each one into OUR shape, one at a time.
        List<RecipeSummaryDto> ourResults = new ArrayList<>();

        for (SpoonacularSearchResult theirRecipe : theirResults) {
            int have = theirRecipe.usedIngredientCount();
            int need = theirRecipe.missedIngredientCount();

            RecipeSummaryDto ourRecipe = new RecipeSummaryDto(
                    theirRecipe.id(),
                    theirRecipe.title(),
                    theirRecipe.image(),                      // their "image" is our "imageUrl"
                    have,                                     // -> "ingredientsYouHave"
                    need,                                     // -> "ingredientsYouNeed"
                    MatchPercentageCalculator.calculate(have, need));

            ourResults.add(ourRecipe);
        }

        // Closest match first, so the cook reads the best option rather than
        // whatever order Spoonacular happened to return. Only for the default:
        // any other sort was chosen on purpose, and re-sorting would throw it away
        if (chosenSort.equals(SortOrderCleaner.MOST_USED)) {
            ourResults.sort(Comparator.comparingInt(RecipeSummaryDto::matchPercent).reversed());
        }

        // STEP 3: always a list, never null.
        return ourResults;
    }

    /**
     * Everything about one recipe, in our shape.
     *
     * Cached for an hour on the id alone. Unlike a search, every view of a
     * recipe costs its own point, so browsing five recipes and going back to
     * the first is six points without this and five with it.
     *
     * A plain key rather than the search's key generator: an id is one value
     * with nothing to clean, sort or combine.
     *
     * Note: @Cacheable works through a Spring proxy, so this only takes effect
     * when the method is called from OUTSIDE the class.
     *
     * @param id Spoonacular's recipe id, the same one search returned
     * @return the recipe the detail page shows
     */
    @Cacheable(cacheNames = "recipeDetails", key = "#id")
    public RecipeDetailDto getRecipe(long id) {

        // STEP 0: refuse a nonsense id before spending one of our 150 daily
        // points on it. The wording is the same "bad link" sentence the
        // handler uses for an id that is not a number at all.
        if (id <= 0) {
            throw new InvalidInputException("That recipe link is not valid.");
        }

        // STEP 1: ask Spoonacular. What comes back is in THEIR shape.
        SpoonacularRecipeInformation theirs = client.getRecipe(id);

        // STEP 2: copy the ingredient lines across, one at a time.
        List<String> ingredients = new ArrayList<>();
        List<IngredientAmountDto> ingredientAmounts = new ArrayList<>();
        List<ShoppingItemDto> allIngredients = new ArrayList<>();

        if (theirs.extendedIngredients() != null) {
            for (SpoonacularRecipeInformation.ExtendedIngredient one : theirs.extendedIngredients()) {
                ingredients.add(one.original());

                // RB-203: the same line again, carrying its aisle, so the
                // shopping list can group without re-reading the strings.
                String line = one.original();
                if (line == null || line.isBlank()) {
                    line = one.name();
                }
            
                String aisle = one.aisle();
                if (aisle == null || aisle.isBlank()) {
                    aisle = "Other";
                }
                allIngredients.add(new ShoppingItemDto(one.name(), line, aisle));

                // RB-291: the number the shopping-list line above was baked
                // from, kept separately so the servings stepper has something
                // to multiply.
                IngredientAmountDto.Measure us = null;
                IngredientAmountDto.Measure metric = null;
                if (one.measures() != null) {
                    us = toMeasure(one.measures().us());
                    metric = toMeasure(one.measures().metric());
                }
                ingredientAmounts.add(new IngredientAmountDto(
                        one.name(), one.amount(), one.unit(), us, metric));

            }
        }

        // STEP 3: copy the steps across.
        //
        // Spoonacular can send no instruction blocks at all, so read the first
        // one only if there is one. Going straight to position zero is the
        // mistake here, and it throws on a perfectly ordinary recipe.
        List<String> steps = new ArrayList<>();

        if (theirs.analyzedInstructions() != null && !theirs.analyzedInstructions().isEmpty()) {
            SpoonacularRecipeInformation.AnalyzedInstruction block =
                    theirs.analyzedInstructions().get(0);

            if (block.steps() != null) {
                for (SpoonacularRecipeInformation.Step one : block.steps()) {
                    steps.add(one.step());
                }
            }
        }
            try {
             favorites.fillInIngredients(theirs.id(), allIngredients);
            } catch (RuntimeException couldNotStore) {
                // Nothing to do about it and nothing worth telling the cook. The
                // next fetch will try again.
            }
        // STEP 4: hand back our own shape.
        RecipeDetailDto.Diets diets = new RecipeDetailDto.Diets(
                theirs.vegetarian(),
                theirs.vegan(),
                theirs.glutenFree(),
                theirs.dairyFree());

        double costPerServing = round2(theirs.pricePerServing() / 100.0);

        return new RecipeDetailDto(
                theirs.id(),
                theirs.title(),
                theirs.image(),                   // their "image" is our "imageUrl"
                theirs.servings(),
                theirs.readyInMinutes(),
                ingredients,
                steps,
                diets,
                // RB-193: cents to dollars, here and nowhere else, so every
                // screen receives dollars. docs/cost-contract.md.
                costPerServing,
                round2(costPerServing * theirs.servings()),
                toNutrition(theirs.nutrition()),
                allIngredients,
                ingredientAmounts);
    }

    /** Refuses a diet or intolerance that is not "none" and not on the approved lists. */
    private static void refuseUnsupported(DietaryRestrictions choices) {
        if (!choices.diet().equals(RestrictionsCleaner.NONE)
                && !DietaryRestrictions.APPROVED_DIETS.contains(choices.diet())) {
            throw new InvalidInputException(NOT_SUPPORTED);
        }

        if (!choices.intolerances().equals(RestrictionsCleaner.NONE)) {
            for (String one : choices.intolerances().split(",")) {
                if (!DietaryRestrictions.APPROVED_INTOLERANCES.contains(one)) {
                    throw new InvalidInputException(NOT_SUPPORTED);
                }
            }
        }
    }

    /**
     * RB-277: one line of a printed nutrition label.
     *
     * theirName is Spoonacular's wording, label is the label's wording - they
     * differ on four rows (docs/nutrition-daily-value-contract.md).
     */
    private record LabelLine(String theirName, String label, int indent, boolean showsPercent) {
    }

    /** The label's rows, in the order a printed label prints them. */
    private static final List<LabelLine> LABEL_LINES = List.of(
            new LabelLine("Fat",           "Total Fat",             0, true),
            new LabelLine("Saturated Fat", "Saturated Fat",         1, true),
            new LabelLine("Trans Fat",     "Trans Fat",             1, false),
            new LabelLine("Cholesterol",   "Cholesterol",           0, true),
            new LabelLine("Sodium",        "Sodium",                0, true),
            new LabelLine("Carbohydrates", "Total Carbohydrate",    0, true),
            new LabelLine("Fiber",         "Dietary Fiber",         1, true),
            new LabelLine("Sugar",         "Total Sugars",          1, false),
            new LabelLine("Added Sugars",  "Includes Added Sugars", 2, true),
            new LabelLine("Protein",       "Protein",               0, false));

    /** Converts Spoonacular's nutrient list into calories plus the label's rows. */
    private static RecipeDetailDto.Nutrition toNutrition(
            SpoonacularRecipeInformation.Nutrition theirs) {

        if (theirs == null || theirs.nutrients() == null) {
            return null;
        }

        List<RecipeDetailDto.NutritionRow> rows = new ArrayList<>();

        for (LabelLine line : LABEL_LINES) {
            SpoonacularRecipeInformation.Nutrient nutrient = nutrientNamed(theirs, line.theirName());

            if (nutrient == null) {
                continue;   // they did not send it: leave the row off, not a zero
            }

            Double percent = null;
            if (line.showsPercent() && nutrient.percentOfDailyNeeds() != null) {
                percent = round2(nutrient.percentOfDailyNeeds());
            }

            rows.add(new RecipeDetailDto.NutritionRow(
                    line.label(),
                    round2(nutrient.amount()),
                    nutrient.unit(),
                    percent,
                    line.indent()));
        }

        return new RecipeDetailDto.Nutrition(amountOf(theirs, "Calories"), rows);
    }

    /** Finds a nutrient by its exact name and rounds its amount. */
    private static double amountOf(
            SpoonacularRecipeInformation.Nutrition theirs, String name) {

        SpoonacularRecipeInformation.Nutrient nutrient = nutrientNamed(theirs, name);
        return nutrient == null ? 0 : round2(nutrient.amount());
    }

    /**
     * Finds a nutrient by its EXACT name, or null when they did not send it.
     * .equals(), never startsWith or contains: "Fat" must not land on "Saturated Fat".
     */
    private static SpoonacularRecipeInformation.Nutrient nutrientNamed(
            SpoonacularRecipeInformation.Nutrition theirs, String name) {

        for (SpoonacularRecipeInformation.Nutrient nutrient : theirs.nutrients()) {
            if (name.equals(nutrient.name())) {
                return nutrient;
            }
        }

        return null;
    }

    /** One system's amount in our shape, or null when they sent none. */
    private static IngredientAmountDto.Measure toMeasure(SpoonacularRecipeInformation.Measure theirs) {
        if (theirs == null) {
            return null;
        }
        return new IngredientAmountDto.Measure(theirs.amount(), theirs.unitShort());
    }

    /** Rounds an amount to two decimal places. */
    private static double round2(double amount) {
        return Math.round(amount * 100.0) / 100.0;
    }


    /**
     * RB-193: what this recipe costs, and how much of it the cook still needs.
     *
     * The arithmetic is a SUBTRACTION: start from their total, take off the
     * ingredients the cook already has. The other direction - adding up what
     * they lack - looks equivalent and is not, because their price list gives
     * names and no ids, and their names differ between endpoints ("basil" in
     * the search is "dried basil" here). An ingredient whose name fails to
     * match would then be dropped from the total and the shopping would look
     * CHEAPER than it is. Subtracting makes the same failure read slightly
     * expensive instead, which is the safe direction to be wrong in.
     * docs/cost-contract.md, Mistake 1.
     *
     * @param id     Spoonacular's recipe id
     * @param pantry the cook's list from the web address, comma separated
     */
    public RecipeCostDto getRecipeCost(long id, String pantry) {
        SpoonacularPriceBreakdown theirs = cachedPriceBreakdown(id);

        List<String> have = pantryWords(pantry);
        List<RecipeCostDto.CostItem> items = new ArrayList<>();
        double haveCost = 0;

        for (SpoonacularPriceBreakdown.PricedIngredient priced : theirs.ingredients()) {
            boolean inPantry = isInPantry(priced.name(), have);
            double price = round2(priced.price() / 100.0);

            if (inPantry) {
                haveCost += price;
            }
            items.add(new RecipeCostDto.CostItem(priced.name(), price, inPantry));
        }

        double total = round2(theirs.totalCost() / 100.0);
        double youHave = round2(haveCost);

        return new RecipeCostDto(total, youHave, round2(total - youHave), List.copyOf(items));
    }

    /**
     * Their price list for one recipe, remembered so a second look is free.
     *
     * The key carries the id and NOTHING about the cook. What is cached is
     * Spoonacular's price list, which is a fact about the recipe; the
     * subtraction above happens afterwards. Putting the pantry in the key
     * would make two cooks with different pantries each spend a point to
     * receive the same answer. docs/cost-contract.md, Mistake 2.
     *
     * The "price-" prefix shares the recipeDetails cache without clashing
     * with the recipe itself, which is stored under the plain id.
     */
    @Cacheable(cacheNames = "recipeDetails", key = "'price-' + #id")
    public SpoonacularPriceBreakdown cachedPriceBreakdown(long id) {
        return client.getPriceBreakdown(id);
    }

    /** The cook's typed list, lowercased and trimmed. Blank entries dropped. */
    private static List<String> pantryWords(String pantry) {
        List<String> words = new ArrayList<>();

        if (pantry == null) {
            return words;
        }

        for (String one : pantry.split(",")) {
            String word = one.trim().toLowerCase();
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words;
    }

    /**
     * Whether one priced ingredient is covered by something the cook has.
     *
     * Containment both ways: the cook types "oil" and their list says "olive
     * oil", or the cook types "olive oil" and their list says "oil".
     */
    private static boolean isInPantry(String ingredientName, List<String> have) {
        String name = ingredientName.toLowerCase();

        for (String word : have) {
            if (name.contains(word) || word.contains(name)) {
                return true;
            }
        }
        return false;
    }

}
