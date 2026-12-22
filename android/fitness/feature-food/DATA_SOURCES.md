# Data bundled in `:feature-food`

## USDA FoodData Central, SR Legacy (everyday foods)

- **File:** `src/main/assets/usda/everyday_foods.tsv` (4,379 foods, 443 KB).
- **Source:** U.S. Department of Agriculture, Agricultural Research Service. FoodData Central, SR Legacy
  (April 2018): <https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_csv_2018-04.zip>,
  listed at <https://fdc.nal.usda.gov/download-datasets>.
- **Downloaded zip SHA-256:** `b80817294b8850530aaedf2e515c02593b1824f763a0ff356e5c2081643e6fd0`.
- **Bundled file SHA-256:** `22a525fd40917a461f5e5226969c6496d5f7c7c78b3c0876e56e67c658fab9df` (checked by
  `UsdaFoodsTest`).
- **License:** public domain, CC0 1.0. FoodData Central asks to be cited as the source, so the app names
  "USDA FoodData Central" wherever these foods are shown.
- **What was kept:** `tools/make_usda_foods.py` picks everyday foods and keeps USDA's values untouched:
  energy, protein, carbohydrate and fat per 100 g, and up to six household portions with their gram
  weights. It drops baby food, spices, brand-name items (except fast food), raw cuts of meat and fish
  (the cooked entry is what gets eaten), salted and unenriched twins, and niche entries. See
  docs/DECISIONS.md, D-036.
- **Hand portions** (palm, fist, cupped hand, thumb, small handful) are not in the file: the app adds
  them on import from each food's own cup and tablespoon weights (`HandPortions`).

### Regenerating the file

1. Download and unzip the zip above into its own empty folder.
2. From any other folder: `python -I tools/make_usda_foods.py UNZIPPED_FOLDER OUT.tsv --report`
   (Python 3.9+, standard library only).
3. Copy `OUT.tsv` over the bundled file. With the zip above, the output is byte-identical to it.
4. If the content changed, update the SHA-256 and count here and in `UsdaFoodsTest`, and bump
   `UsdaFoods.VERSION`: a new version makes the app re-import the foods on next launch, keeping what the
   user hid or edited.
