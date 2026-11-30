package com.recipebuilder.service;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

import com.recipebuilder.client.SpoonacularClient;
import com.recipebuilder.client.dto.SpoonacularRecipeInformation;
import com.recipebuilder.client.dto.SpoonacularSearchResult;
import com.recipebuilder.dto.DietaryRestrictions;
import com.recipebuilder.dto.IngredientAmountDto;
import com.recipebuilder.dto.RecipeDetailDto;
import com.recipebuilder.dto.RecipeSummaryDto;
import com.recipebuilder.exception.InvalidInputException;
import com.recipebuilder.repository.FavoriteRepository;

/**
 * RB-37: we produce our own object with the right values.
 *
 * The client is mocked, so these tests describe the conversion only - no HTTP,
 * no API key, no quota.
 */
@ExtendWith(MockitoExtension.class)
class RecipeServiceTest {

    @Mock
    private SpoonacularClient client;

    @Mock
    private FavoriteRepository favorites;

    @InjectMocks
    private RecipeService service;

    /** A result in Spoonacular's shape, as the client would hand it over. */
    private static SpoonacularSearchResult theirResult() {
        return new SpoonacularSearchResult(
                716433L,
                "Easiest Breakfast Ever: Sunny Fruit Parfait",
                "https://img.spoonacular.com/recipes/716433-312x231.jpg",
                1,
                3,
                List.of(new SpoonacularSearchResult.Ingredient("apple")),
                List.of(new SpoonacularSearchResult.Ingredient("raisins"),
                        new SpoonacularSearchResult.Ingredient("sunflower seeds"),
                        new SpoonacularSearchResult.Ingredient("yogurt")));
    }

    @Test
    void theirFieldsBecomeOursWithTheRightValues() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of(theirResult()));

        List<RecipeSummaryDto> ours = service.searchByIngredients("apple", new DietaryRestrictions("none", "none"), null);

        assertThat(ours).hasSize(1);
        RecipeSummaryDto recipe = ours.get(0);
        assertThat(recipe.id()).isEqualTo(716433L);
        assertThat(recipe.title()).isEqualTo("Easiest Breakfast Ever: Sunny Fruit Parfait");
        assertThat(recipe.imageUrl()).isEqualTo("https://img.spoonacular.com/recipes/716433-312x231.jpg");
        // Their "usedIngredientCount" is our "ingredientsYouHave".
        assertThat(recipe.ingredientsYouHave()).isEqualTo(1);
        // Their "missedIngredientCount" is our "ingredientsYouNeed".
        assertThat(recipe.ingredientsYouNeed()).isEqualTo(3);
    }

    @Test
    void weAskSpoonacularForTheIngredientTheUserTyped() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString())).thenReturn(List.of());

        service.searchByIngredients("apple", new DietaryRestrictions("none", "none"), null);

        verify(client).searchByIngredients(eq("apple"), anyInt(), any(DietaryRestrictions.class), anyString());
    }

    @Test
    void eachRecipeCarriesItsMatchPercentage() {
        // 2 of yours, 2 missing -> 2 of 4 -> 50%
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString())).thenReturn(List.of(
                new SpoonacularSearchResult(1L, "Half", "img", 2, 2, List.of(), List.of())));

        assertThat(service.searchByIngredients("eggs", new DietaryRestrictions("none", "none"), null)
                .get(0).matchPercent()).isEqualTo(50);
    }

    @Test
    void theClosestMatchComesFirst() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString())).thenReturn(List.of(
                new SpoonacularSearchResult(1L, "Quarter", "img", 1, 3, List.of(), List.of()),
                new SpoonacularSearchResult(2L, "Whole", "img", 3, 0, List.of(), List.of()),
                new SpoonacularSearchResult(3L, "Half", "img", 2, 2, List.of(), List.of())));

        assertThat(service.searchByIngredients("eggs", new DietaryRestrictions("none", "none"), null))
                .extracting(RecipeSummaryDto::title)
                .containsExactly("Whole", "Half", "Quarter");
    }

    @Test
    void noMatchesGivesAnEmptyListNotNull() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString())).thenReturn(List.of());

        assertThat(service.searchByIngredients("unobtanium", new DietaryRestrictions("none", "none"), null))
                .isNotNull().isEmpty();
    }

    // ---- RB-85: refuse input we cannot search with -----------------------

    @Test
    void blankIngredientIsRejectedWithoutSpendingAPoint() {
        assertThatExceptionOfType(InvalidInputException.class)
                .isThrownBy(() -> service.searchByIngredients("   ", new DietaryRestrictions("none", "none"), null));

        // The point of the test: no quota is spent on a meaningless search.
        verifyNoInteractions(client);
    }

    @Test
    void emptyIngredientIsRejectedWithoutSpendingAPoint() {
        assertThatExceptionOfType(InvalidInputException.class)
                .isThrownBy(() -> service.searchByIngredients("", new DietaryRestrictions("none", "none"), null));

        verifyNoInteractions(client);
    }

    // ---- RB-151: diet and intolerance filters ------------------------------

    @Test
    void validDietAndAllergyReachTheClient() {
        DietaryRestrictions choices = new DietaryRestrictions("vegan", "peanut");
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of());

        service.searchByIngredients("apple", choices, null);

        verify(client).searchByIngredients(eq("apple"), anyInt(), eq(choices), anyString());
    }

    @Test
    void noneIsAcceptedForBothChoices() {
        DietaryRestrictions choices = new DietaryRestrictions("none", "none");
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of());

        service.searchByIngredients("apple", choices, null);

        verify(client).searchByIngredients(eq("apple"), anyInt(), eq(choices), anyString());
    }

    @Test
    void unknownDietIsRejectedBeforeSpoonacularIsCalled() {
        assertThatExceptionOfType(InvalidInputException.class)
                .isThrownBy(() -> service.searchByIngredients("apple",
                        new DietaryRestrictions("carnivore", "none"), null));

        verifyNoInteractions(client);
    }

    @Test
    void unknownAllergyIsRejectedBeforeSpoonacularIsCalled() {
        assertThatExceptionOfType(InvalidInputException.class)
                .isThrownBy(() -> service.searchByIngredients("apple",
                        new DietaryRestrictions("none", "pollen"), null));

        verifyNoInteractions(client);
    }

    @Test
    void blankIngredientsIsStillRejectedWhenAFilterIsSet() {
        assertThatExceptionOfType(InvalidInputException.class)
                .isThrownBy(() -> service.searchByIngredients("     ",
                        new DietaryRestrictions("vegan", "none"), null));

        verifyNoInteractions(client);
    }

    @Test
    void severalIntolerancesAreCleanedSortedAndSentTogether() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of());

        service.searchByIngredients("apple", new DietaryRestrictions("vegan", " Peanut, dairy "), null);

        verify(client).searchByIngredients(eq("apple"), anyInt(),
                eq(new DietaryRestrictions("vegan", "dairy,peanut")), anyString());
    }

    @Test
    void valuesWithSpacesInThemAreAccepted() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of());

        service.searchByIngredients("apple", new DietaryRestrictions("gluten free", "tree nut"), null);

        verify(client).searchByIngredients(eq("apple"), anyInt(),
                eq(new DietaryRestrictions("gluten free", "tree nut")), anyString());
    }

    @Test
    void capitalsAreCleanedToLowercaseBeforeTheClientSeesThem() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of());

        service.searchByIngredients("apple", new DietaryRestrictions("Vegetarian", "Soy"), null);

        verify(client).searchByIngredients(eq("apple"), anyInt(),
                eq(new DietaryRestrictions("vegetarian", "soy")), anyString());
    }

    @Test
    void oneBadItemInTheListRefusesTheWholeList() {
        assertThatExceptionOfType(InvalidInputException.class)
                .isThrownBy(() -> service.searchByIngredients("apple",
                        new DietaryRestrictions("none", "peanut,pollen"), null));

        verifyNoInteractions(client);
    }

    @Test
    void moreThanOneDietIsRefused() {
        assertThatExceptionOfType(InvalidInputException.class)
                .isThrownBy(() -> service.searchByIngredients("apple",
                        new DietaryRestrictions("vegan,vegetarian", "none"), null));

        verifyNoInteractions(client);
    }

    @Test
    void theRefusalUsesTheAgreedSentence() {
        assertThatExceptionOfType(InvalidInputException.class)
                .isThrownBy(() -> service.searchByIngredients("apple",
                        new DietaryRestrictions("carnivore", "none"), null))
                .withMessage("That dietary filter is not one we support.");
    }

    // ---- RB-224: sort order ------------------------------------------------

    @Test
    void unknownSortIsRefusedBeforeSpoonacularIsCalled() {
        assertThatExceptionOfType(InvalidInputException.class)
                .isThrownBy(() -> service.searchByIngredients("apple",
                        new DietaryRestrictions("none", "none"), "random"))
                .withMessage("That sort order is not one we support.");

        // The point of the test: no quota is spent on a sort we do not offer.
        verifyNoInteractions(client);
    }

    @Test
    void fewestMissingSortReachesTheClient() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of());

        service.searchByIngredients("apple", new DietaryRestrictions("none", "none"), "min-missing-ingredients");

        verify(client).searchByIngredients(eq("apple"), anyInt(), any(DietaryRestrictions.class),
                eq("min-missing-ingredients"));
    }

    @Test
    void mostUsedSortReachesTheClient() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of());

        service.searchByIngredients("apple", new DietaryRestrictions("none", "none"), "max-used-ingredients");

        verify(client).searchByIngredients(eq("apple"), anyInt(), any(DietaryRestrictions.class),
                eq("max-used-ingredients"));
    }

    @Test
    void blankSortBecomesTheDefault() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of());

        service.searchByIngredients("apple", new DietaryRestrictions("none", "none"), "   ");

        verify(client).searchByIngredients(eq("apple"), anyInt(), any(DietaryRestrictions.class),
                eq("max-used-ingredients"));
    }

    @Test
    void missingSortBecomesTheDefault() {
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of());

        service.searchByIngredients("apple", new DietaryRestrictions("none", "none"), null);

        verify(client).searchByIngredients(eq("apple"), anyInt(), any(DietaryRestrictions.class),
                eq("max-used-ingredients"));
    }

    @Test
    void fewestMissingResultsKeepSpoonacularsOrder() {
        // Deliberately NOT in match-percentage order. If the service re-sorted
        // these, "Whole" would jump to the front and this test would fail.
        when(client.searchByIngredients(anyString(), anyInt(), any(DietaryRestrictions.class), anyString()))
                .thenReturn(List.of(
                        new SpoonacularSearchResult(1L, "Quarter", "img", 1, 3, List.of(), List.of()),
                        new SpoonacularSearchResult(2L, "Whole", "img", 3, 0, List.of(), List.of()),
                        new SpoonacularSearchResult(3L, "Half", "img", 2, 2, List.of(), List.of())));

        assertThat(service.searchByIngredients("eggs", new DietaryRestrictions("none", "none"),
                "min-missing-ingredients"))
                .extracting(RecipeSummaryDto::title)
                .containsExactly("Quarter", "Whole", "Half");
    }
    // ---- RB-262: filling in a stored ingredient list -----------------------
    private SpoonacularRecipeInformation aRecipeFromSpoonacular() {
        SpoonacularRecipeInformation theirs = mock(SpoonacularRecipeInformation.class);
        when(theirs.id()).thenReturn(716429L);
        when(theirs.extendedIngredients()).thenReturn(List.of());
        return theirs;
   }
   
   @Test
   void fetchingARecipeFillsInItsStoredIngredientList() {
        SpoonacularRecipeInformation theirs = aRecipeFromSpoonacular();
         when(client.getRecipe(716429L)).thenReturn(theirs);

        service.getRecipe(716429L);

         verify(favorites).fillInIngredients(eq(716429L), anyList());
   }

   // ---- RB-291: the numeric amount survives to the frontend ---------------

   @Test
   void recipeDetailCarriesTheStructuredIngredientAmounts() {
        SpoonacularRecipeInformation theirs = mock(SpoonacularRecipeInformation.class);
        when(theirs.id()).thenReturn(716429L);
        when(theirs.extendedIngredients()).thenReturn(List.of(
                new SpoonacularRecipeInformation.ExtendedIngredient(
                        "garlic", "3 cloves of garlic (minced)", "Produce", 3.0, "cloves"),
                new SpoonacularRecipeInformation.ExtendedIngredient(
                        "olive oil", "3 tablespoons olive oil", "Oil, Vinegar, Salad Dressing", 3.0, "tablespoons")));
        when(client.getRecipe(716429L)).thenReturn(theirs);

        RecipeDetailDto detail = service.getRecipe(716429L);

        assertThat(detail.ingredientAmounts()).containsExactly(
                new IngredientAmountDto("garlic", 3.0, "cloves"),
                new IngredientAmountDto("olive oil", 3.0, "tablespoons"));
   }

   @Test
   void recipeDetailCarriesTheUsAndMetricAmounts() {
        SpoonacularRecipeInformation.Measures measures = new SpoonacularRecipeInformation.Measures(
                new SpoonacularRecipeInformation.Measure(3.527, "oz"),
                new SpoonacularRecipeInformation.Measure(100.0, "g"));
        SpoonacularRecipeInformation theirs = mock(SpoonacularRecipeInformation.class);
        when(theirs.id()).thenReturn(716429L);
        when(theirs.extendedIngredients()).thenReturn(List.of(
                new SpoonacularRecipeInformation.ExtendedIngredient(
                        "spaghettini", "100 grams Spaghettini", "Pasta and Rice", 100.0, "grams", measures)));
        when(client.getRecipe(716429L)).thenReturn(theirs);

        RecipeDetailDto detail = service.getRecipe(716429L);

        assertThat(detail.ingredientAmounts()).containsExactly(
                new IngredientAmountDto("spaghettini", 100.0, "grams",
                        new IngredientAmountDto.Measure(3.527, "oz"),
                        new IngredientAmountDto.Measure(100.0, "g")));
   }

   /** Spoonacular sent no conversions: the amount still arrives, the two systems are null. */
   @Test
   void recipeDetailLeavesTheSystemsNullWhenNoMeasuresWereSent() {
        SpoonacularRecipeInformation theirs = mock(SpoonacularRecipeInformation.class);
        when(theirs.id()).thenReturn(716429L);
        when(theirs.extendedIngredients()).thenReturn(List.of(
                new SpoonacularRecipeInformation.ExtendedIngredient(
                        "garlic", "3 cloves of garlic", "Produce", 3.0, "cloves")));
        when(client.getRecipe(716429L)).thenReturn(theirs);

        RecipeDetailDto detail = service.getRecipe(716429L);

        assertThat(detail.ingredientAmounts().get(0).us()).isNull();
        assertThat(detail.ingredientAmounts().get(0).metric()).isNull();
   }

   /** Not fatal: a database that is down must not stop a recipe page drawing. */
   @Test
   void aDatabaseFailureDoesNotStopTheRecipeBeingReturned() {
        SpoonacularRecipeInformation theirs = aRecipeFromSpoonacular();
        when(client.getRecipe(716429L)).thenReturn(theirs);
        when(favorites.fillInIngredients(anyLong(), anyList()))
        .thenThrow(new RuntimeException("database down"));

        assertThat(service.getRecipe(716429L)).isNotNull();
   }
}