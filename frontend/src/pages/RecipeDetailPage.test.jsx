import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import RecipeDetailPage from './RecipeDetailPage'
import { addFavorite, getFavorites, getRecipe, getRecipeCost, saveNote } from '../api/recipes'
import { getCollections } from '../api/collections'

vi.mock('../api/recipes')
vi.mock('../api/collections')

/** A recipe in OUR shape, as docs/recipe-detail-contract.md fixes it. */
const RECIPE = {
  id: 660101,
  title: 'Simple Garlic Pasta',
  imageUrl: 'https://img.spoonacular.com/recipes/660101-556x370.jpg',
  servings: 1,
  readyInMinutes: 45,
  costPerServing: 1.96,
  costTotal: 1.96,
  ingredients: [
    '2 whole dried chili pepper',
    '3 cloves of garlic (minced)',
    '3 tablespoons olive oil',
  ],
  steps: [
    'Start with boiling water in a large pot.',
    'While you are boiling, mince the garlic',
  ],
  diets: { vegetarian: true, vegan: true, glutenFree: false, dairyFree: true },
  allIngredients: [
    { name: 'dried chili pepper', line: '2 whole dried chili pepper', aisle: 'Produce' },
    { name: 'garlic', line: '3 cloves of garlic (minced)', aisle: 'Produce' },
    { name: 'olive oil', line: '3 tablespoons olive oil', aisle: 'Oil, Vinegar, Salad Dressing' },
  ],
  // RB-291: the same three lines as numbers, for the servings stepper.
  ingredientAmounts: [
    { name: 'dried chili pepper', amount: 2, unit: 'whole' },
    { name: 'garlic', amount: 3, unit: 'cloves' },
    { name: 'olive oil', amount: 3, unit: 'tablespoons' },
  ],
  // RB-277: calories on their own, then the label's rows in printed order.
  nutrition: {
    calories: 591,
    rows: [
      { label: 'Total Fat', amount: 13.42, unit: 'g', percentDailyValue: 20.65, indent: 0 },
      { label: 'Saturated Fat', amount: 5.23, unit: 'g', percentDailyValue: 32.71, indent: 1 },
      { label: 'Total Carbohydrate', amount: 69.02, unit: 'g', percentDailyValue: 23.01, indent: 0 },
      { label: 'Total Sugars', amount: 2.54, unit: 'g', percentDailyValue: null, indent: 1 },
      { label: 'Protein', amount: 18.1, unit: 'g', percentDailyValue: null, indent: 0 },
    ],
  },
}

/** Stands in for the results page, and reports what the address still holds. */
function ResultsProbe() {
  const { search } = useLocation()
  return <p>results for {new URLSearchParams(search).get('ingredients')}</p>
}

function renderDetail(id = '660101', query = '') {
  return render(
    <MemoryRouter initialEntries={['/recipe/' + id + query]}>
      <Routes>
        <Route path="/recipe/:id" element={<RecipeDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

/**
 * RB-178: Andrew's detail page shows the recipe in the address.
 *
 * His heading, image, description slot, button group and two sections are
 * unchanged - only their contents come from the backend now.
 */
describe('RecipeDetailPage', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    getRecipe.mockResolvedValue(RECIPE)
    getFavorites.mockResolvedValue([])
    getCollections.mockResolvedValue([])
  })

  it('offers the cook their collections when saving (RB-210)', async () => {
    getCollections.mockResolvedValue([{ id: 3, name: 'Breakfast' }])
    addFavorite.mockResolvedValue(undefined)
    renderDetail()

    await userEvent.click(await screen.findByRole('button',
      { name: 'Save Simple Garlic Pasta to favorites' }))
    await userEvent.click(screen.getByRole('button', { name: 'Breakfast' }))

    expect(addFavorite).toHaveBeenCalledWith(expect.objectContaining({ id: 660101 }), 3)
  })

  it('still saves when the collections cannot be read (RB-210)', async () => {
    getCollections.mockRejectedValue(new Error('Please sign in to save favorites.'))
    addFavorite.mockResolvedValue(undefined)
    renderDetail()

    await userEvent.click(await screen.findByRole('button',
      { name: 'Save Simple Garlic Pasta to favorites' }))

    expect(addFavorite).toHaveBeenCalled()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('asks for the recipe named in the address', async () => {
    renderDetail('660101')

    await screen.findByText('Simple Garlic Pasta')
    expect(getRecipe).toHaveBeenCalledWith('660101')
  })

  it('shows the recipe title and image', async () => {
    renderDetail()

    expect(await screen.findByRole('heading', { name: 'Simple Garlic Pasta' })).toBeInTheDocument()
    expect(screen.getByRole('img', { name: 'Simple Garlic Pasta' })).toHaveAttribute(
      'src',
      RECIPE.imageUrl,
    )
  })

  it('fills the description slot from the numbers in the same response', async () => {
    // Spoonacular has no prose we can use - see the contract's note on why
    // their "summary" is not rendered.
    renderDetail()

    expect(await screen.findByText(/Serves 1/)).toBeInTheDocument()
    expect(screen.getByText(/45 minutes/)).toBeInTheDocument()
  })

  it('lists the real ingredients', async () => {
    renderDetail()

    expect(await screen.findByText('3 cloves of garlic (minced)')).toBeInTheDocument()
    expect(screen.getByText('3 tablespoons olive oil')).toBeInTheDocument()
  })

  it('lists the real steps', async () => {
    renderDetail()

    expect(await screen.findByText('Start with boiling water in a large pot.')).toBeInTheDocument()
    expect(screen.getByText('While you are boiling, mince the garlic')).toBeInTheDocument()
  })

  // ---- RB-295: ingredients and instructions get the page's own list style,
  // not the browser default, so they read as one design with the nutrition
  // and cost panels above them.

  it('gives the ingredients list its own class instead of the browser default bullet', async () => {
    renderDetail()
    await screen.findByText('3 tablespoons olive oil')

    const list = screen.getByText('3 tablespoons olive oil').closest('ul')
    expect(list).toHaveClass('ingredients-list')
  })

  it('gives the instructions list its own class instead of the browser default number', async () => {
    renderDetail()
    await screen.findByText('Start with boiling water in a large pot.')

    const list = screen.getByText('Start with boiling water in a large pot.').closest('ol')
    expect(list).toHaveClass('instructions-list')
  })

  it('still renders every step on a recipe with many of them', async () => {
    const manySteps = Array.from({ length: 12 }, (_, i) => 'Step number ' + (i + 1))
    getRecipe.mockResolvedValue({ ...RECIPE, steps: manySteps })
    renderDetail()

    expect(await screen.findByText('Step number 1')).toBeInTheDocument()
    expect(screen.getByText('Step number 12')).toBeInTheDocument()
  })

  it('still renders every ingredient on a recipe with many of them', async () => {
    const manyIngredients = Array.from({ length: 15 }, (_, i) => 'Ingredient ' + (i + 1))
    getRecipe.mockResolvedValue({ ...RECIPE, ingredients: manyIngredients })
    renderDetail()

    expect(await screen.findByText('Ingredient 1')).toBeInTheDocument()
    expect(screen.getByText('Ingredient 15')).toBeInTheDocument()
  })

  it('no longer shows the hardcoded mockup recipe', async () => {
    renderDetail()
    await screen.findByText('Simple Garlic Pasta')

    expect(screen.queryByText('Swiss Bircher Muesli')).not.toBeInTheDocument()
    expect(screen.queryByText('1 cup rolled oats')).not.toBeInTheDocument()
  })

  it('says so when the recipe has no steps, rather than showing nothing', async () => {
    // A recipe with no steps came back successfully. This is not an error.
    getRecipe.mockResolvedValue({ ...RECIPE, steps: [] })
    renderDetail()

    expect(
      await screen.findByText('No instructions were provided for this recipe.'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('says so when the recipe has no ingredients', async () => {
    getRecipe.mockResolvedValue({ ...RECIPE, ingredients: [] })
    renderDetail()

    expect(
      await screen.findByText('No ingredients were listed for this recipe.'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('shows the sentence the backend sent when the recipe cannot be loaded', async () => {
    getRecipe.mockRejectedValue(new Error('That recipe link is not valid.'))
    renderDetail('0')

    expect(await screen.findByRole('alert')).toHaveTextContent('That recipe link is not valid.')
  })

  it('still has the Save button', async () => {
    renderDetail()

    expect(
      await screen.findByRole('button', { name: 'Save Simple Garlic Pasta to favorites' }),
    ).toBeInTheDocument()
  })

  it('keeps Andrew wide worded Save button, not the cards star', async () => {
    // His design for this page. The star belongs on the result cards, where
    // space is tight; here the control is wide and says what it does.
    renderDetail()

    const save = await screen.findByRole('button', { name: 'Save Simple Garlic Pasta to favorites' })
    expect(save).toHaveTextContent('Save to Favorites')
    expect(save).not.toHaveTextContent('☆')
  })

  it('reads Remove from Favorites once the recipe is saved', async () => {
    getFavorites.mockResolvedValue([{ id: 660101, title: 'Simple Garlic Pasta', imageUrl: 'x' }])
    renderDetail()

    const save = await screen.findByRole('button', { name: 'Remove Simple Garlic Pasta from favorites' })
    expect(save).toHaveTextContent('Remove from Favorites')
  })

  it('opens the Save button already saved when the recipe is a favorite', async () => {
    getFavorites.mockResolvedValue([{ id: 660101, title: 'Simple Garlic Pasta', imageUrl: 'x' }])
    renderDetail()

    expect(
      await screen.findByRole('button', { name: 'Remove Simple Garlic Pasta from favorites' }),
    ).toBeInTheDocument()
  })

  it('renders a repeated ingredient line without a duplicate-key warning', async () => {
    // Spoonacular can list the same phrase twice. Using the line itself as the
    // React key makes those two entries collide.
    const warnings = []
    const realError = console.error
    console.error = (...args) => warnings.push(String(args[0]))

    try {
      getRecipe.mockResolvedValue({
        ...RECIPE,
        ingredients: ['3 tablespoons olive oil', '2 cloves garlic', '3 tablespoons olive oil'],
      })
      renderDetail()

      await screen.findByText('2 cloves garlic')
      expect(screen.getAllByText('3 tablespoons olive oil')).toHaveLength(2)
      expect(warnings.filter((one) => one.includes('same key'))).toEqual([])
    } finally {
      console.error = realError
    }
  })

  it('shows a readable sentence when the failure carries no message', async () => {
    // An empty message must not render an empty alert box - a visible error
    // with no words in it is the silent failure RB-188 was made of.
    getRecipe.mockRejectedValue(new Error(''))
    renderDetail()

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Could not load recipes. Please try again.',
    )
  })

  it('shows a badge for each diet the recipe suits', async () => {
    // The fixture is vegetarian, vegan and dairy free, but not gluten free.
    renderDetail()

    expect(await screen.findByText('Vegetarian')).toBeInTheDocument()
    expect(screen.getByText('Vegan')).toBeInTheDocument()
    expect(screen.getByText('Dairy free')).toBeInTheDocument()
    expect(screen.queryByText('Gluten free')).not.toBeInTheDocument()
  })

  it('shows no badges for a recipe that suits none of them', async () => {
    getRecipe.mockResolvedValue({
      ...RECIPE,
      diets: { vegetarian: false, vegan: false, glutenFree: false, dairyFree: false },
    })
    renderDetail()

    await screen.findByText('Simple Garlic Pasta')
    expect(screen.queryByText('Vegetarian')).not.toBeInTheDocument()
    expect(screen.queryByText('Vegan')).not.toBeInTheDocument()
    expect(screen.queryByText('Gluten free')).not.toBeInTheDocument()
    expect(screen.queryByText('Dairy free')).not.toBeInTheDocument()
  })

  it('Back to Recipes returns to the results with the ingredients intact', async () => {
    // RB-179's Done criterion: pantry -> results -> a recipe -> back, without
    // losing the ingredients or the filter.
    render(
      <MemoryRouter initialEntries={['/results?ingredients=eggs,milk', '/recipe/660101']} initialIndex={1}>
        <Routes>
          <Route path="/results" element={<ResultsProbe />} />
          <Route path="/recipe/:id" element={<RecipeDetailPage />} />
        </Routes>
      </MemoryRouter>,
    )

    await screen.findByText('Simple Garlic Pasta')
    await userEvent.click(screen.getByRole('button', { name: 'Back to Recipes' }))

    expect(await screen.findByText('results for eggs,milk')).toBeInTheDocument()
  })

  it('still shows the recipe when the favorites lookup fails', async () => {
    // A database problem must not stop the recipe appearing.
    getFavorites.mockRejectedValue(new Error('Could not reach the recipe service.'))
    renderDetail()

    expect(await screen.findByText('Simple Garlic Pasta')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
    describe('shopping list', () => {
    // RB-318: checks live in localStorage, so every test starts with none.
    beforeEach(() => {
      localStorage.clear()
    })

    /** The list under one category heading, so a line is checked in its group. */
    function groupUnder(category) {
      return within(screen.getByRole('heading', { name: category }).parentElement)
    }

    const openPanel = async () => {
      await screen.findByText('Simple Garlic Pasta')
      await userEvent.click(screen.getByRole('button', { name: /shopping list/i }))
    }

    // 1. Not on screen until the button is pressed. queryBy, not getBy:
    //    getBy throws when nothing is there, so it cannot assert absence.
    it('keeps the panel off screen until the button is pressed', async () => {
      renderDetail()
      await screen.findByText('Simple Garlic Pasta')

      expect(screen.queryByRole('heading', { name: /shopping list/i })).not.toBeInTheDocument()
      expect(screen.queryByRole('heading', { name: 'Produce' })).not.toBeInTheDocument()
    })

    // 2. Opens, and a line appears under its category heading.
    it('opens the panel and shows an ingredient under its category heading', async () => {
      renderDetail()
      await openPanel()

      expect(screen.getByRole('heading', { name: /shopping list/i })).toBeInTheDocument()
      expect(
        groupUnder('Oil, Vinegar, Salad Dressing').getByText('3 tablespoons olive oil'),
      ).toBeInTheDocument()
    })

    // 3. Ingredients sharing a category share one heading.
    it('puts ingredients with the same category under one heading', async () => {
      renderDetail()
      await openPanel()

      expect(screen.getAllByRole('heading', { name: 'Produce' })).toHaveLength(1)
      const produce = groupUnder('Produce')
      expect(produce.getByText('3 cloves of garlic (minced)')).toBeInTheDocument()
      expect(produce.getByText('2 whole dried chili pepper')).toBeInTheDocument()
      expect(produce.queryByText('3 tablespoons olive oil')).not.toBeInTheDocument()
    })

    // 4. The pantry in the address is ignored: every ingredient is listed.
    it('ignores the pantry in the address and lists every ingredient', async () => {
      getRecipe.mockResolvedValue({
        ...RECIPE,
        ingredients: ['2 eggs', '1 cup milk', '1 cup flour'],
        allIngredients: [
          { name: 'eggs', line: '2 eggs', aisle: 'Milk, Eggs, Other Dairy' },
          { name: 'milk', line: '1 cup milk', aisle: 'Milk, Eggs, Other Dairy' },
          { name: 'flour', line: '1 cup flour', aisle: 'Baking' },
        ],
      })
      renderDetail('660101', '?ingredients=eggs,milk')
      await openPanel()

      const dairy = groupUnder('Milk, Eggs, Other Dairy')
      expect(dairy.getByText('2 eggs')).toBeInTheDocument()
      expect(dairy.getByText('1 cup milk')).toBeInTheDocument()
      expect(groupUnder('Baking').getByText('1 cup flour')).toBeInTheDocument()
    })

    // Sits in the left column with the other cards, not full width below them.
    it('opens in the left column under Ingredients', async () => {
      renderDetail()
      await openPanel()

      const shopping = screen.getByRole('heading', { name: 'Shopping list' }).closest('section')
      const ingredients = screen.getByRole('heading', { name: 'Ingredients' }).closest('section')
      expect(shopping.parentElement).toHaveClass('column-left')
      expect(ingredients.compareDocumentPosition(shopping))
        .toBe(Node.DOCUMENT_POSITION_FOLLOWING)
    })

    // 5. Nothing to open, so no button.
    it('has no Shopping list button when the recipe lists no ingredients', async () => {
      getRecipe.mockResolvedValue({ ...RECIPE, ingredients: [], allIngredients: [] })
      renderDetail()
      await screen.findByText('Simple Garlic Pasta')

      expect(screen.queryByRole('button', { name: /shopping list/i })).not.toBeInTheDocument()
    })

    // 6. Toggles shut again, and tells assistive tech which state it is in.
    it('closes again when the button is pressed a second time', async () => {
      renderDetail()
      await openPanel()
      const button = screen.getByRole('button', { name: /shopping list/i })
      expect(button).toHaveAttribute('aria-expanded', 'true')

      await userEvent.click(button)

      expect(button).toHaveAttribute('aria-expanded', 'false')
      expect(screen.queryByRole('heading', { name: /shopping list/i })).not.toBeInTheDocument()
    })

    // 7. Why it is a Map: a free-text category named "constructor" must work.
    it('groups correctly when a category is named like an inherited property', async () => {
      getRecipe.mockResolvedValue({
        ...RECIPE,
        allIngredients: [
          { name: 'salt', line: '1 pinch of salt', aisle: 'constructor' },
          { name: 'pepper', line: '1 pinch of pepper', aisle: 'constructor' },
        ],
      })
      renderDetail()
      await openPanel()

      const group = groupUnder('constructor')
      expect(group.getByText('1 pinch of salt')).toBeInTheDocument()
      expect(group.getByText('1 pinch of pepper')).toBeInTheDocument()
    })

    // RB-318: checking items off. docs/shopping-checklist-contract.md.

    // 8. A check is still there after the panel is closed and opened again.
    it('keeps a check after the panel is closed and reopened', async () => {
      renderDetail()
      await openPanel()

      await userEvent.click(screen.getByRole('checkbox', { name: '3 cloves of garlic (minced)' }))

      const button = screen.getByRole('button', { name: /shopping list/i })
      await userEvent.click(button)
      await userEvent.click(button)

      expect(screen.getByRole('checkbox', { name: '3 cloves of garlic (minced)' })).toBeChecked()
      expect(screen.getByRole('checkbox', { name: '3 tablespoons olive oil' })).not.toBeChecked()
    })

    // 9. Each recipe keeps its own checks, and they outlive the page.
    it('starts a different recipe from its own checks', async () => {
      const first = renderDetail()
      await openPanel()
      await userEvent.click(screen.getByRole('checkbox', { name: '3 cloves of garlic (minced)' }))
      first.unmount()

      // A different recipe that happens to share the garlic line.
      getRecipe.mockResolvedValue({ ...RECIPE, id: 715538 })
      const second = renderDetail('715538')
      await openPanel()
      expect(screen.getByRole('checkbox', { name: '3 cloves of garlic (minced)' })).not.toBeChecked()
      second.unmount()

      // Back on the first recipe, its check was remembered.
      getRecipe.mockResolvedValue(RECIPE)
      renderDetail()
      await openPanel()
      expect(screen.getByRole('checkbox', { name: '3 cloves of garlic (minced)' })).toBeChecked()
    })
  })

  it('starts with nutrition closed', async () => {
    renderDetail()

    const button = await screen.findByRole('button', {
      name: 'Nutrition Facts',
    })

    expect(button).toHaveAttribute('aria-expanded', 'false')
    expect(button).toHaveAttribute('aria-controls', 'nutrition-facts')
    expect(
      screen.queryByRole('heading', { name: 'Nutrition Facts' }),
    ).not.toBeInTheDocument()
  })

  it('opens nutrition and shows all six values per serving', async () => {
    const user = userEvent.setup()
    renderDetail()

    const button = await screen.findByRole('button', {
      name: 'Nutrition Facts',
    })
    await user.click(button)

    expect(button).toHaveAttribute('aria-expanded', 'true')
    expect(
      screen.getByRole('heading', { name: 'Nutrition Facts' }),
    ).toBeInTheDocument()
    expect(screen.getByText('Per serving')).toBeInTheDocument()
    expect(screen.getByText('591 kcal')).toBeInTheDocument()
    expect(screen.getByText('13.42g')).toBeInTheDocument()
    expect(screen.getByText('5.23g')).toBeInTheDocument()
    expect(screen.getByText('69.02g')).toBeInTheDocument()
    expect(screen.getByText('2.54g')).toBeInTheDocument()
    expect(screen.getByText('18.1g')).toBeInTheDocument()

    expect(getRecipe).toHaveBeenCalledTimes(1)
  })

  it('closes nutrition on a second click', async () => {
    const user = userEvent.setup()
    renderDetail()

    const button = await screen.findByRole('button', {
      name: 'Nutrition Facts',
    })
    await user.click(button)
    await user.click(button)

    expect(button).toHaveAttribute('aria-expanded', 'false')
    expect(
      screen.queryByRole('heading', { name: 'Nutrition Facts' }),
    ).not.toBeInTheDocument()
  })

  it('shows no nutrition button when nutrition is missing', async () => {
    getRecipe.mockResolvedValue({ ...RECIPE, nutrition: null })
    renderDetail()

    await screen.findByRole('heading', { name: 'Simple Garlic Pasta' })

    expect(
      screen.queryByRole('button', { name: 'Nutrition Facts' }),
    ).not.toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  // RB-277: % Daily Value on the nutrition panel.

  /** Opens the nutrition panel and returns the <li> for one label row. */
  async function openNutritionRow(label) {
    const user = userEvent.setup()
    renderDetail()
    await user.click(await screen.findByRole('button', { name: 'Nutrition Facts' }))
    const panel = document.getElementById('nutrition-facts')
    return within(panel).getByText(label).closest('li')
  }

  it('shows a row\'s % Daily Value when it has one', async () => {
    const row = await openNutritionRow('Total Fat')

    expect(within(row).getByText('21%')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: '% Daily Value*' })).toBeInTheDocument()
    expect(
      screen.getByText('* Percent Daily Values are based on a 2,000 calorie diet.'),
    ).toBeInTheDocument()
  })

  it('shows no percentage on a row whose percentDailyValue is null', async () => {
    const row = await openNutritionRow('Protein')

    expect(within(row).getByText('18.1g')).toBeInTheDocument()
    expect(within(row).queryByText(/%/)).not.toBeInTheDocument()
  })

  it('indents each row by its indent level', async () => {
    const parent = await openNutritionRow('Total Fat')
    const panel = document.getElementById('nutrition-facts')
    const child = within(panel).getByText('Saturated Fat').closest('li')

    expect(parent).toHaveClass('nutrition-indent-0')
    expect(child).toHaveClass('nutrition-indent-1')
  })

  // RB-269: the same note on both pages.

  it('starts with the note panel closed', async () => {
    renderDetail()

    const button = await screen.findByRole('button', { name: 'My note' })

    expect(button).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByRole('heading', { name: 'My Note' })).not.toBeInTheDocument()
  })

  it('shows the saved note from the favorites reply (RB-271)', async () => {
    getFavorites.mockResolvedValue([{ ...RECIPE, note: 'Use less chili.' }])
    renderDetail()

    await userEvent.click(await screen.findByRole('button', { name: 'My note' }))

    expect(screen.getByRole('heading', { name: 'My Note' })).toBeInTheDocument()
    expect(screen.getByText('Use less chili.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Edit note' })).toBeInTheDocument()
  })

  it('offers to add a note on a saved recipe with none', async () => {
    getFavorites.mockResolvedValue([{ ...RECIPE, note: null }])
    renderDetail()

    await userEvent.click(await screen.findByRole('button', { name: 'My note' }))

    expect(screen.getByRole('button', { name: 'Add a note' })).toBeInTheDocument()
  })

  it('explains itself on an unsaved recipe', async () => {
    renderDetail()

    await userEvent.click(await screen.findByRole('button', { name: 'My note' }))

    expect(screen.getByText('Save this recipe to add a note.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add a note' })).not.toBeInTheDocument()
  })

  it('closes the note panel on a second click', async () => {
    const user = userEvent.setup()
    renderDetail()

    const button = await screen.findByRole('button', { name: 'My note' })
    await user.click(button)
    await user.click(button)

    expect(button).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByRole('heading', { name: 'My Note' })).not.toBeInTheDocument()
  })

  it('keeps a just-saved note after the panel is closed and reopened', async () => {
    const user = userEvent.setup()
    getFavorites.mockResolvedValue([{ ...RECIPE, note: null }])
    saveNote.mockResolvedValue(undefined)
    renderDetail()

    const button = await screen.findByRole('button', { name: 'My note' })
    await user.click(button)
    await user.click(screen.getByRole('button', { name: 'Add a note' }))
    await user.type(screen.getByLabelText('Your note'), 'Use less chili.')
    await user.click(screen.getByRole('button', { name: 'Save note' }))

    await user.click(button)
    await user.click(button)

    expect(screen.getByText('Use less chili.')).toBeInTheDocument()
  })

  it('makes no extra request when the note panel opens', async () => {
    getFavorites.mockResolvedValue([{ ...RECIPE, note: 'Use less chili.' }])
    renderDetail()

    await userEvent.click(await screen.findByRole('button', { name: 'My note' }))

    expect(getRecipe).toHaveBeenCalledTimes(1)
    expect(getFavorites).toHaveBeenCalledTimes(1)
  })

  it('renders long ingredient and instruction lists', async () => {
    const ingredients = Array.from(
      { length: 40 },
      (_, index) => `Ingredient ${index + 1}: ${'unusually-long-name-'.repeat(4)}`,
    )
    const steps = Array.from(
      { length: 25 },
      (_, index) => `Step ${index + 1}: ${'Prepare and combine ingredients. '.repeat(8)}`,
    )

    getRecipe.mockResolvedValue({ ...RECIPE, ingredients, steps })
    renderDetail()

    expect(await screen.findByText(ingredients[0])).toBeInTheDocument()
    expect(screen.getByText(ingredients[39])).toBeInTheDocument()
    const instructionsPanel = screen.getByRole('heading', {
      name: 'Instructions',
    }).parentElement
    const renderedSteps = within(instructionsPanel).getAllByRole('listitem')

    expect(renderedSteps).toHaveLength(25)
    expect(renderedSteps[0]).toHaveTextContent(/^Step 1:/)
    expect(renderedSteps[24]).toHaveTextContent(/^Step 25:/)
  })

  // ---- RB-295: Nutrition Facts and My Note share one slot under Ingredients

  it('both nutrition and the note can be open together, most recently opened first', async () => {
    renderDetail()

    await userEvent.click(await screen.findByRole('button', { name: 'Nutrition Facts' }))
    await userEvent.click(await screen.findByRole('button', { name: 'My note' }))

    const headings = screen.getAllByRole('heading', { level: 2 })
      .map((h) => h.textContent)
      .filter((text) => text === 'Nutrition Facts' || text === 'My Note')

    expect(headings).toEqual(['My Note', 'Nutrition Facts'])
  })

  it('re-opening nutrition after the note moves it back in front', async () => {
    renderDetail()

    await userEvent.click(await screen.findByRole('button', { name: 'My note' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Nutrition Facts' }))

    const headings = screen.getAllByRole('heading', { level: 2 })
      .map((h) => h.textContent)
      .filter((text) => text === 'Nutrition Facts' || text === 'My Note')

    expect(headings).toEqual(['Nutrition Facts', 'My Note'])
  })

  // ---- RB-299: scroll to and flash whatever was just opened ---------------

  it('scrolls to a panel when it opens', async () => {
    renderDetail()

    await userEvent.click(await screen.findByRole('button', { name: 'Nutrition Facts' }))

    const panel = screen.getByRole('heading', { name: 'Nutrition Facts' }).closest('section')
    expect(panel.scrollIntoView).toHaveBeenCalled()
  })

  it('flashes the panel that was just opened, and only that one', async () => {
    renderDetail()

    await userEvent.click(await screen.findByRole('button', { name: 'My note' }))

    const notePanel = screen.getByRole('heading', { name: 'My Note' }).closest('section')
    const ingredientsPanel = screen.getByRole('heading', { name: 'Ingredients' }).closest('section')

    expect(notePanel).toHaveClass('flash-highlight')
    expect(ingredientsPanel).not.toHaveClass('flash-highlight')
  })

  it('does not scroll or flash anything when a panel closes', async () => {
    renderDetail()

    const button = await screen.findByRole('button', { name: 'My note' })
    await userEvent.click(button)

    const notePanel = screen.getByRole('heading', { name: 'My Note' }).closest('section')
    notePanel.scrollIntoView.mockClear()

    await userEvent.click(button)

    expect(notePanel.scrollIntoView).not.toHaveBeenCalled()
  })

  it('removes the flash after about a second and a half', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime })
      renderDetail()

      await user.click(await screen.findByRole('button', { name: 'My note' }))
      const notePanel = screen.getByRole('heading', { name: 'My Note' }).closest('section')
      expect(notePanel).toHaveClass('flash-highlight')

      vi.advanceTimersByTime(1600)

      expect(notePanel).not.toHaveClass('flash-highlight')
    } finally {
      vi.useRealTimers()
    }
  })

  // ---- RB-193: the cost ---------------------------------------------------

  describe('the recipe cost', () => {
    it('shows the price per serving without being asked', async () => {
      // RB-193b is free - it arrived with the recipe, so it is just shown.
      renderDetail()

      expect(await screen.findByText(/\$1\.96/)).toBeInTheDocument()
    })

    it('does not fetch the shopping cost on page load', async () => {
      // It is a whole quota point. Loading it with the page would double
      // what browsing costs.
      renderDetail()
      await screen.findByText('Simple Garlic Pasta')

      expect(getRecipeCost).not.toHaveBeenCalled()
    })

    it('fetches the shopping cost when the button is pressed', async () => {
      getRecipeCost.mockResolvedValue({
        total: 3.92, youHave: 0.2, youNeed: 3.72,
        items: [
          { name: 'garlic', price: 0.2, inPantry: true },
          { name: 'olive oil', price: 1.1, inPantry: false },
        ],
      })
      const user = userEvent.setup()
      renderDetail()

      await user.click(await screen.findByRole('button', { name: /what i need to buy/i }))

      expect(await screen.findByText(/3\.72/)).toBeInTheDocument()
      expect(screen.getByText('olive oil')).toBeInTheDocument()
      expect(getRecipeCost).toHaveBeenCalledTimes(1)
    })

    it('sends the pantry from the address so it can be subtracted', async () => {
      getRecipeCost.mockResolvedValue({ total: 3.92, youHave: 0.2, youNeed: 3.72, items: [] })
      const user = userEvent.setup()
      renderDetail('660101', '?ingredients=garlic')

      await user.click(await screen.findByRole('button', { name: /what i need to buy/i }))

      expect(getRecipeCost).toHaveBeenCalledWith(660101, 'garlic')
    })

    it('counts a ticked shopping line as already had, and unticking undoes it', async () => {
      localStorage.clear()
      getRecipeCost.mockResolvedValue({
        total: 3.92, youHave: 0, youNeed: 3.92,
        items: [
          { name: 'garlic', price: 0.2, inPantry: false },
          { name: 'olive oil', price: 1.1, inPantry: false },
        ],
      })
      const user = userEvent.setup()
      renderDetail()

      await user.click(await screen.findByRole('button', { name: /what i need to buy/i }))
      await screen.findByText(/3\.92/)
      await user.click(screen.getByRole('button', { name: /shopping list/i }))
      const garlicBox = screen.getByRole('checkbox', { name: '3 cloves of garlic (minced)' })

      await user.click(garlicBox)

      const garlicCost = screen.getByText('garlic', { selector: '.cost-name' }).closest('li')
      expect(garlicCost).toHaveClass('cost-have')
      expect(screen.getByText(/3\.72/)).toBeInTheDocument()
      expect(screen.getByText(/0\.20 already in your kitchen/)).toBeInTheDocument()

      await user.click(garlicBox)

      expect(garlicCost).not.toHaveClass('cost-have')
      expect(screen.getByText(/3\.92/)).toBeInTheDocument()
    })

    it('says the prices are a guide rather than a quote', async () => {
      getRecipeCost.mockResolvedValue({ total: 3.92, youHave: 0, youNeed: 3.92, items: [] })
      const user = userEvent.setup()
      renderDetail()

      await user.click(await screen.findByRole('button', { name: /what i need to buy/i }))

      expect(await screen.findByText(/national averages/i)).toBeInTheDocument()
    })

    it('shows a failure without losing the recipe', async () => {
      getRecipeCost.mockRejectedValue(new Error('Recipe search is unavailable right now.'))
      const user = userEvent.setup()
      renderDetail()

      await user.click(await screen.findByRole('button', { name: /what i need to buy/i }))

      expect(await screen.findByText('Recipe search is unavailable right now.')).toBeInTheDocument()
      expect(screen.getByText('Simple Garlic Pasta')).toBeInTheDocument()
    })
  })

  // ---- RB-291: scaling the recipe's servings -------------------------------

  it('starts the servings stepper at the recipe\'s own serving count', async () => {
    renderDetail()

    expect(await screen.findByText('3 tablespoons olive oil')).toBeInTheDocument()
    expect(screen.getByLabelText('Servings')).toHaveTextContent('1')
  })

  it('scales every ingredient amount when servings are increased', async () => {
    renderDetail()
    await screen.findByText('3 cloves of garlic (minced)')

    await userEvent.click(screen.getByRole('button', { name: 'More servings' }))

    expect(await screen.findByText('6 cloves garlic')).toBeInTheDocument()
    expect(screen.getByText('6 tablespoons olive oil')).toBeInTheDocument()
    expect(screen.queryByText('3 cloves of garlic (minced)')).not.toBeInTheDocument()
  })

  it('restores the original phrase when servings return to the recipe\'s own count', async () => {
    renderDetail()
    await screen.findByText('3 cloves of garlic (minced)')

    await userEvent.click(screen.getByRole('button', { name: 'More servings' }))
    await screen.findByText('6 cloves garlic')
    await userEvent.click(screen.getByRole('button', { name: 'Fewer servings' }))

    expect(await screen.findByText('3 cloves of garlic (minced)')).toBeInTheDocument()
  })

  // ---- Original / US / Metric switch on the Ingredients card ---------------

  const METRIC_RECIPE = {
    ...RECIPE,
    ingredients: ['100 grams Spaghettini (thin spaghetti)', '250 ml milk'],
    ingredientAmounts: [
      {
        name: 'spaghettini', amount: 100, unit: 'grams',
        us: { amount: 3.527, unit: 'oz' }, metric: { amount: 100, unit: 'g' },
      },
      {
        name: 'milk', amount: 250, unit: 'ml',
        us: { amount: 1.057, unit: 'cups' }, metric: { amount: 250, unit: 'ml' },
      },
    ],
  }

  it('starts on Original, showing the recipe\'s own wording', async () => {
    getRecipe.mockResolvedValue(METRIC_RECIPE)
    renderDetail()

    expect(await screen.findByText('250 ml milk')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Original' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('shows every ingredient in US units when US is chosen', async () => {
    getRecipe.mockResolvedValue(METRIC_RECIPE)
    const user = userEvent.setup()
    renderDetail()
    await screen.findByText('250 ml milk')

    await user.click(screen.getByRole('button', { name: 'US' }))

    expect(screen.getByText('3.53 oz spaghettini')).toBeInTheDocument()
    expect(screen.getByText('1.06 cups milk')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'US' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('scales the chosen system with the servings', async () => {
    getRecipe.mockResolvedValue(METRIC_RECIPE)
    const user = userEvent.setup()
    renderDetail()
    await screen.findByText('250 ml milk')

    await user.click(screen.getByRole('button', { name: 'Metric' }))
    await user.click(screen.getByRole('button', { name: 'More servings' }))

    expect(screen.getByText('200 g spaghettini')).toBeInTheDocument()
    expect(screen.getByText('500 ml milk')).toBeInTheDocument()
  })

  it('falls back to the plain amount when a system was not sent', async () => {
    const user = userEvent.setup()
    renderDetail()
    await screen.findByText('3 cloves of garlic (minced)')

    await user.click(screen.getByRole('button', { name: 'US' }))

    expect(screen.getByText('3 cloves garlic')).toBeInTheDocument()
  })

  it('cannot take servings below 1', async () => {
    renderDetail()
    await screen.findByText('3 cloves of garlic (minced)')

    expect(screen.getByRole('button', { name: 'Fewer servings' })).toBeDisabled()
  })

  it('cannot take servings above 20', async () => {
    getRecipe.mockResolvedValue({ ...RECIPE, servings: 20 })
    renderDetail()
    await screen.findByLabelText('Servings')

    expect(screen.getByRole('button', { name: 'More servings' })).toBeDisabled()
  })
})
