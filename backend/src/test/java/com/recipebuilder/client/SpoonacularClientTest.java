package com.recipebuilder.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.RestClientTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.recipebuilder.client.dto.SpoonacularRecipeInformation;
import com.recipebuilder.client.dto.SpoonacularSearchResult;
import com.recipebuilder.dto.DietaryRestrictions;

/**
 * Specifies SpoonacularClient against a stubbed HTTP response.
 *
 * MockRestServiceServer replaces the RestTemplate's request factory, so no socket
 * is ever opened: the response comes from a file on the classpath, an
 * unexpected call fails the test, and the suite needs no API key and burns no
 * quota. The deliberately fake base-url below means a real network call would
 * fail loudly rather than quietly succeed.
 *
 * The stub in src/test/resources/stubs/ is a REAL response captured from
 * Spoonacular, not a hand-written guess. Recapture it with:
 *
 *   curl -s "https://api.spoonacular.com/recipes/complexSearch\
 *     ?includeIngredients=apple&number=2&fillIngredients=true\
 *     &sort=max-used-ingredients&apiKey=$KEY" | python3 -m json.tool \
 *     > src/test/resources/stubs/complex-search.json
 *
 * Both of those last two parameters are load-bearing: without fillIngredients
 * the counts this test asserts are absent, and without sort a multi-ingredient
 * search returns an empty results array.
 *
 * Doing so changes the ids and titles below, which is the point: the
 * assertions are tied to data we actually received.
 */
@RestClientTest(
        value = SpoonacularClient.class,
        properties = {
                "spoonacular.base-url=https://api.spoonacular.invalid",
                "spoonacular.api-key=test-key-not-a-real-key"
        })
class SpoonacularClientTest {

    @Autowired
    private SpoonacularClient client;

    @Autowired
    private MockRestServiceServer server;

    @Test
    void parsesRecipesFromAStubbedComplexSearchResponse() throws IOException {
        server.expect(requestTo(startsWith("https://api.spoonacular.invalid/recipes/complexSearch")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("includeIngredients", "apple"))
                .andExpect(queryParam("fillIngredients", "true"))
                .andExpect(queryParam("sort", "max-used-ingredients"))
                .andExpect(queryParam("number", "2"))
                .andExpect(queryParam("apiKey", "test-key-not-a-real-key"))
                .andRespond(withSuccess(stubbedResponse(), MediaType.APPLICATION_JSON));

        List<SpoonacularSearchResult> results = client.searchByIngredients("apple", 2, new DietaryRestrictions("none", "none"), "max-used-ingredients");

        assertThat(results).hasSize(2);

        SpoonacularSearchResult first = results.get(0);
        assertThat(first.id()).isEqualTo(716433L);
        assertThat(first.title()).isEqualTo("Easiest Breakfast Ever: Sunny Fruit Parfait");
        assertThat(first.usedIngredientCount()).isEqualTo(1);
        assertThat(first.missedIngredientCount()).isEqualTo(3);
        assertThat(first.usedIngredients())
                .extracting(SpoonacularSearchResult.Ingredient::name)
                .containsExactly("apple");
        assertThat(first.missedIngredients())
                .extracting(SpoonacularSearchResult.Ingredient::name)
                .containsExactly("raisins", "sunflower seeds", "yogurt");

        assertThat(results.get(1).title()).isEqualTo("Swiss Bircher Muesli");

        // Fails if the expected request was never made.
        server.verify();
    }

    private String stubbedResponse() throws IOException {
        return new ClassPathResource("stubs/complex-search.json")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void dietAndIntolerancesAreSentToSpoonacular() throws IOException {
        server.expect(requestTo(startsWith("https://api.spoonacular.invalid/recipes/complexSearch")))
                .andExpect(queryParam("includeIngredients", "apple"))
                .andExpect(queryParam("diet", "vegetarian"))
                .andExpect(queryParam("intolerances", "peanut"))
                .andExpect(queryParam("apiKey", "test-key-not-a-real-key"))
                .andRespond(withSuccess(stubbedResponse(), MediaType.APPLICATION_JSON));

        client.searchByIngredients("apple", 2, new DietaryRestrictions("vegetarian", "peanut"), "max-used-ingredients");

        server.verify();
    }

    @Test
    void noneMeansNeitherFilterIsSent() throws IOException {
        server.expect(requestTo(startsWith("https://api.spoonacular.invalid/recipes/complexSearch")))
                .andExpect(request -> assertThat(request.getURI().getQuery())
                        .doesNotContain("diet=")
                        .doesNotContain("intolerances="))
                .andRespond(withSuccess(stubbedResponse(), MediaType.APPLICATION_JSON));

        client.searchByIngredients("apple", 2, new DietaryRestrictions("none", "none"), "max-used-ingredients");

        server.verify();
    }

    @Test
    void onlyTheChoiceThatIsSetIsSent() throws IOException {
        server.expect(requestTo(startsWith("https://api.spoonacular.invalid/recipes/complexSearch")))
                .andExpect(queryParam("includeIngredients", "apple"))
                .andExpect(queryParam("diet", "vegetarian"))
                .andExpect(queryParam("apiKey", "test-key-not-a-real-key"))
                .andExpect(request -> assertThat(request.getURI().getQuery())
                        .doesNotContain("intolerances="))
                .andRespond(withSuccess(stubbedResponse(), MediaType.APPLICATION_JSON));

        client.searchByIngredients("apple", 2, new DietaryRestrictions("vegetarian", "none"), "max-used-ingredients");

        server.verify();
    }

    /**
     * RB-175: the detail call, against a real captured response. Recapture with:
     *
     *   curl -s "https://api.spoonacular.com/recipes/660101/information\
     *     ?includeNutrition=false&apiKey=$KEY" | python3 -m json.tool \
     *     > src/test/resources/stubs/recipe-information.json
     *
     * The stub keeps all 37 of their top-level fields, including the `summary`
     * we never read. That is deliberate: if the record ever loses
     * @JsonIgnoreProperties, this is the test that fails.
     */
    @Test
    void parsesOneRecipeFromAStubbedInformationResponse() throws IOException {
        server.expect(requestTo(startsWith("https://api.spoonacular.invalid/recipes/660101/information")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("includeNutrition", "true"))
                .andExpect(queryParam("apiKey", "test-key-not-a-real-key"))
                .andRespond(withSuccess(stubbedRecipe("recipe-information.json"), MediaType.APPLICATION_JSON));

        SpoonacularRecipeInformation recipe = client.getRecipe(660101L);

        assertThat(recipe.id()).isEqualTo(660101L);
        assertThat(recipe.title()).isEqualTo("Simple Garlic Pasta");
        assertThat(recipe.image()).isEqualTo("https://img.spoonacular.com/recipes/660101-556x370.jpg");
        assertThat(recipe.servings()).isEqualTo(1);
        assertThat(recipe.readyInMinutes()).isEqualTo(45);

        assertThat(recipe.vegetarian()).isTrue();
        assertThat(recipe.vegan()).isTrue();
        assertThat(recipe.glutenFree()).isFalse();
        assertThat(recipe.dairyFree()).isTrue();

        assertThat(recipe.extendedIngredients())
                .extracting(SpoonacularRecipeInformation.ExtendedIngredient::original)
                .containsExactly(
                        "2 whole dried chili pepper",
                        "3 cloves of garlic (minced)",
                        "3 tablespoons olive oil",
                        "1 teaspoon Himalayan or sea salt, to taste",
                        "100 grams Spaghettini (thin spaghetti)");

        // Their own US and metric conversions of the same amount.
        SpoonacularRecipeInformation.Measures spaghettini =
                recipe.extendedIngredients().get(4).measures();
        assertThat(spaghettini.us().amount()).isEqualTo(3.527);
        assertThat(spaghettini.us().unitShort()).isEqualTo("oz");
        assertThat(spaghettini.metric().amount()).isEqualTo(100.0);
        assertThat(spaghettini.metric().unitShort()).isEqualTo("g");

        // The structured steps, not their plain `instructions` HTML string.
        assertThat(recipe.analyzedInstructions()).hasSize(1);
        assertThat(recipe.analyzedInstructions().get(0).steps()).hasSize(7);
        assertThat(recipe.analyzedInstructions().get(0).steps().get(1).step())
                .isEqualTo("Start with boiling water in a large pot.");

        server.verify();
    }

    /**
     * Some recipes genuinely list nothing. Empty lists rather than an exception
     * or a null - docs/recipe-detail-contract.md calls this a success, not a
     * failure.
     */
    @Test
    void aRecipeWithNothingListedGivesEmptyLists() throws IOException {
        server.expect(requestTo(startsWith("https://api.spoonacular.invalid/recipes/660101/information")))
                .andRespond(withSuccess(stubbedRecipe("recipe-information-no-steps.json"),
                        MediaType.APPLICATION_JSON));

        SpoonacularRecipeInformation recipe = client.getRecipe(660101L);

        assertThat(recipe.title()).isEqualTo("Simple Garlic Pasta");
        assertThat(recipe.extendedIngredients()).isEmpty();
        assertThat(recipe.analyzedInstructions()).isEmpty();

        server.verify();
    }

    /**
     * RB-193c: the price breakdown is a THIRD endpoint, not part of the
     * recipe reply, and it costs a full quota point - which is why it is
     * fetched only when the cook asks. Prices come back in cents.
     */
    @Test
    void readsThePriceBreakdownForARecipe() throws IOException {
        server.expect(requestTo(startsWith(
                        "https://api.spoonacular.invalid/recipes/660101/priceBreakdownWidget.json")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("apiKey", "test-key-not-a-real-key"))
                .andRespond(withSuccess(
                        stubbedRecipe("price-breakdown.json"), MediaType.APPLICATION_JSON));

        var breakdown = client.getPriceBreakdown(660101L);

        assertThat(breakdown.totalCost()).isEqualTo(392.0);
        assertThat(breakdown.totalCostPerServing()).isEqualTo(196.0);
        assertThat(breakdown.ingredients())
                .extracting(one -> one.name())
                .containsExactly("garlic", "olive oil", "spaghettini");
        assertThat(breakdown.ingredients().get(0).price()).isEqualTo(20.0);
    }

    private String stubbedRecipe(String fileName) throws IOException {
        return new ClassPathResource("stubs/" + fileName)
                .getContentAsString(StandardCharsets.UTF_8);
    }
/*
    server.expect(requestTo(startsWith(
                    "https://api.spoonacular.invalid/recipes/660101/information")))
            .andExpect(method(HttpMethod.GET))
            .andExpect(queryParam("includeNutrition", "true"))
            .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

    SpoonacularRecipeInformation recipe = client.getRecipe(660101L);
*/
    @Test
    void readsNutritionFromARecipeResponse() {
        String response = """
                {
                  "id": 660101,
                  "nutrition": {
                    "nutrients": [
                      {
                        "name": "Fat",
                        "amount": 13.42,
                        "unit": "g",
                        "percentOfDailyNeeds": 20.65
                      }
                    ]
                  }
                }
                """;

        server.expect(requestTo(startsWith(
                        "https://api.spoonacular.invalid/recipes/660101/information")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("includeNutrition", "true"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        SpoonacularRecipeInformation recipe = client.getRecipe(660101L);

        assertThat(recipe.nutrition()).isNotNull();
        assertThat(recipe.nutrition().nutrients()).hasSize(1);

        SpoonacularRecipeInformation.Nutrient nutrient =
                recipe.nutrition().nutrients().get(0);

        assertThat(nutrient.name()).isEqualTo("Fat");
        assertThat(nutrient.amount()).isEqualTo(13.42);
        assertThat(nutrient.unit()).isEqualTo("g");

        server.verify();
    }

    @Test
    void ingredientSuggestionsKeepSpoonacularOrder() throws IOException {
        server.expect(requestTo(startsWith(
                        "https://api.spoonacular.invalid/food/ingredients/autocomplete")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("query", "to"))
                .andExpect(queryParam("number", "10"))
                .andExpect(queryParam("apiKey", "test-key-not-a-real-key"))
                .andRespond(withSuccess(
                        stubbedRecipe("ingredient-autocomplete.json"),
                        MediaType.APPLICATION_JSON));

        var suggestions = client.suggestIngredients("to", 10);

        assertThat(suggestions)
                .extracting(suggestion -> suggestion.name())
                .containsExactly(
                        "tofu",
                        "toast",
                        "tonic water",
                        "tomato",
                        "toffee",
                        "tostadas",
                        "tortilla",
                        "split pigeon peas",
                        "tomatillos",
                        "bean curd sheets");

        server.verify();
    }

    @Test
    void ingredientSuggestionImagesAreFileNames() throws IOException {
        server.expect(requestTo(startsWith(
                        "https://api.spoonacular.invalid/food/ingredients/autocomplete")))
                .andExpect(queryParam("query", "to"))
                .andExpect(queryParam("number", "10"))
                .andRespond(withSuccess(
                        stubbedRecipe("ingredient-autocomplete.json"),
                        MediaType.APPLICATION_JSON));

        var suggestions = client.suggestIngredients("to", 10);

        assertThat(suggestions.get(0).image()).isEqualTo("tofu.png");
        assertThat(suggestions.get(3).image()).isEqualTo("tomato.png");
        assertThat(suggestions).allSatisfy(suggestion ->
                assertThat(suggestion.image())
                        .doesNotContain("://", "/"));

        server.verify();
    }

    @Test
    void emptyIngredientSuggestionsReturnAnEmptyList() {
        server.expect(requestTo(startsWith(
                        "https://api.spoonacular.invalid/food/ingredients/autocomplete")))
                .andExpect(queryParam("query", "zzzzzz"))
                .andExpect(queryParam("number", "10"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        var suggestions = client.suggestIngredients("zzzzzz", 10);

        assertThat(suggestions).isEmpty();

        server.verify();
    }


}
