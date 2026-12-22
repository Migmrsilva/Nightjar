"""Builds the everyday-food list bundled in :feature-food from USDA FoodData Central SR Legacy.

Usage (Python 3.9+, standard library only):

    python -I make_usda_foods.py SR_LEGACY_CSV_DIR OUT_TSV [--report]

SR_LEGACY_CSV_DIR is the extracted folder of FoodData_Central_sr_legacy_food_csv_2018-04.zip from
https://fdc.nal.usda.gov/download-datasets (public domain, CC0 1.0). See ../DATA_SOURCES.md and
docs/DECISIONS.md, D-036, for why foods are trimmed the way they are. The script never edits a value:
it only chooses which foods and portions to keep and tidies portion names.

Output, one food per line, tab-separated, after one header comment line:
    fdc_id, name, category_id, kcal, protein_g, carbs_g, fat_g, liquid (0/1), portions
Values are per 100 g. Portions are "name=grams" pairs separated by ";", grams for ONE of that unit.
"""
import csv
import os
import re
import sys
from collections import Counter, defaultdict

ENERGY_KCAL, PROTEIN, FAT, CARBS = "1008", "1003", "1004", "1005"

# Categories left out entirely: not everyday adult food, or negligible calories.
DROP_CATEGORIES = {
    "Baby Foods",
    "American Indian/Alaska Native Foods",
    "Spices and Herbs",
}

# Meat and fish are kept only as eaten: cooked, canned, smoked or cured. Raw cuts are weighed before
# cooking, which is what this list exists to avoid.
AS_EATEN_CATEGORIES = {
    "Beef Products",
    "Pork Products",
    "Lamb, Veal, and Game Products",
    "Poultry Products",
    "Finfish and Shellfish Products",
}
AS_EATEN_WORDS = re.compile(
    r"\b(cooked|roasted|broiled|braised|grilled|fried|baked|stewed|simmered|canned|smoked|cured|"
    r"rotisserie|steamed|boiled|poached|microwaved)\b",
    re.I,
)
# Retail grades split one cut into four near-identical rows; "all grades" stays.
GRADE_WORDS = re.compile(r",\s*(choice|select|prime)\b", re.I)
SEPARABLE_FAT = re.compile(r"separable fat", re.I)
GAME = re.compile(r"^Game meat", re.I)
# Organ meats, country-specific duplicates of a cut, the older fattier trims, and dry mixes.
NICHE = re.compile(
    r"variety meats and by-products|New Zealand|Australian|imported|trimmed to 1/4\"|trimmed to 1/2\"|"
    r"unprepared",
    re.I,
)
# Meat and fish get a palm-sized portion in the app, so they stay even without a USDA portion.
PALM_CATEGORIES = AS_EATEN_CATEGORIES | {"Sausages and Luncheon Meats"}

# Display tidying only, never a value: chicken in SR Legacy is "broilers or fryers" throughout, and with
# salted twins dropped "without salt" says nothing.
NAME_TIDY = [
    (re.compile(r", broilers or fryers,"), ","),
    (re.compile(r", without (added )?salt"), ""),
]

# Upper-case words of three letters or more mark a brand name in SR Legacy ("KELLOGG'S", "McDONALD'S").
BRAND_TOKEN = re.compile(r"\b(?:Mc)?[A-Z][A-Z'&.]{2,}\b")
BRAND_TOKEN_ALLOWED = {"USDA", "NFS", "NS", "DHA", "EPA", "UHT", "BBQ", "BLT", "B.L.T"}
# Chain fast food is kept with its brand: it is eaten the same way everywhere, and a named meal is the
# easiest thing to estimate. Other brands (US cereals, candy, packaged goods) are left out.
KEEP_BRANDS_IN = {"Fast Foods"}
# Mixed-case brand names that open a description in SR Legacy's later additions.
BRAND_PREFIXES = re.compile(
    r"^(Pillsbury|Kraft|Kellogg|General Mills|Nabisco|Keebler|Quaker|Post|Archway|Martha White|"
    r"Mission|Bimbo|Interstate Brands|George Weston|Hormel|Oscar Mayer|Campbell|Heinz|Hunt's|"
    r"Kroger|Nestle|Hershey|Mars|Snickers|Reese's|Kit Kat|Sara Lee|Arby's|Burger King|"
    r"Wendy's|Taco Bell|Subway|Domino's|Pizza Hut|Papa John's|Little Caesars|KFC|Popeyes|"
    r"Chick-fil-A|Denny's|Applebee's|Olive Garden|T\.G\.I\.|Carrabba's|On The Border|Cracker Barrel)\b",
    re.I,
)

INCLUDES_NOTE = re.compile(r"\s*\(Includes foods for USDA's Food Distribution Program\)", re.I)

# Portion names that are weights or volumes the app already covers (grams, ml), or yields from a raw
# weight, which are not a portion anyone eats.
SKIP_UNIT_FIRST_WORD = {"oz", "lb", "fl", "quart", "pint", "gallon", "g", "kg", "ml", "l", "liter", "cubic"}
SKIP_UNIT_PHRASES = re.compile(r"yield from|\bper\b|^package|^jar\b|^container\b \(|^lb\b", re.I)
MAX_PORTIONS = 6

LIQUID_NOT = re.compile(r"\b(powder|dry|mix|crystals|granules|instant|concentrate|undiluted|frozen)\b", re.I)
# A powder or a concentrate made up into a drink is a drink again.
LIQUID_MADE_UP = re.compile(r"\b(prepared with|diluted with|reconstituted|ready-to-drink)\b", re.I)
MILK_NOT_POURED = re.compile(r"\b(condensed|evaporated|dry|dried|powder|dessert|shakes?)\b", re.I)


def rows(folder, name):
    with open(os.path.join(folder, name), encoding="utf-8", newline="") as f:
        yield from csv.DictReader(f)


def is_brand(name):
    if BRAND_PREFIXES.search(name):
        return True
    return any(t not in BRAND_TOKEN_ALLOWED for t in BRAND_TOKEN.findall(name))


def is_liquid(name, category):
    if LIQUID_NOT.search(name) and not LIQUID_MADE_UP.search(name):
        return False
    if category == "Beverages":
        return True
    low = name.lower()
    if category == "Dairy and Egg Products":
        return (low.startswith("milk") or low.startswith("kefir")) and not MILK_NOT_POURED.search(name)
    if category in ("Fruits and Fruit Juices", "Vegetables and Vegetable Products"):
        return "juice" in low
    return False


def unit_name(modifier):
    name = re.sub(r"\s+", " ", modifier.strip())
    name = re.sub(r"^tablespoons?\b", "tbsp", name, flags=re.I)
    name = re.sub(r"^teaspoons?\b", "tsp", name, flags=re.I)
    name = re.sub(r"^NLEA serving$", "serving", name)
    return name.replace(";", ",").replace("=", "-").replace("\t", " ")


def keep_unit(name):
    if not name:
        return False
    first = name.split(" ")[0].split(",")[0].lower()
    if first in SKIP_UNIT_FIRST_WORD:
        return False
    return not SKIP_UNIT_PHRASES.search(name)


def number(value):
    text = f"{float(value):.2f}".rstrip("0").rstrip(".")
    return text if text not in ("", "-0") else "0"


def build(folder):
    categories = {r["id"]: r["description"] for r in rows(folder, "food_category.csv")}
    foods = {r["fdc_id"]: r for r in rows(folder, "food.csv")}
    nutrients = defaultdict(dict)
    wanted = {ENERGY_KCAL, PROTEIN, FAT, CARBS}
    for r in rows(folder, "food_nutrient.csv"):
        if r["nutrient_id"] in wanted:
            nutrients[r["fdc_id"]][r["nutrient_id"]] = r["amount"]
    portions = defaultdict(list)
    for r in rows(folder, "food_portion.csv"):
        portions[r["fdc_id"]].append(r)

    names = {k: INCLUDES_NOTE.sub("", f["description"]).strip() for k, f in foods.items()}
    all_names = set(names.values())
    dropped = Counter()
    kept = []
    seen_names = set()
    for k, food in sorted(foods.items(), key=lambda kv: int(kv[0])):
        name = names[k]
        category = categories.get(food["food_category_id"], "")
        reason = None
        if category in DROP_CATEGORIES:
            reason = "category"
        elif is_brand(name) and category not in KEEP_BRANDS_IN:
            reason = "brand"
        elif NICHE.search(name):
            reason = "niche"
        elif category in AS_EATEN_CATEGORIES and not AS_EATEN_WORDS.search(name):
            reason = "raw meat or fish"
        elif category in AS_EATEN_CATEGORIES and (GRADE_WORDS.search(name) or SEPARABLE_FAT.search(name)):
            reason = "grade or fat-only cut"
        elif GAME.search(name):
            reason = "game"
        elif ", with salt" in name and name.replace(", with salt", ", without salt") in all_names:
            reason = "salted twin"
        elif "unenriched" in name and name.replace("unenriched", "enriched") in all_names:
            reason = "unenriched twin"
        elif not wanted <= set(nutrients[k]):
            reason = "missing values"
        if reason:
            dropped[reason] += 1
            continue
        for pattern, replacement in NAME_TIDY:
            name = pattern.sub(replacement, name)
        if name in seen_names:
            dropped["duplicate after tidying"] += 1
            continue

        units = []
        seen = set()
        for p in sorted(portions[k], key=lambda p: int(p["seq_num"] or 0)):
            unit = unit_name(p["modifier"])
            try:
                amount = float(p["amount"])
                grams = float(p["gram_weight"])
            except ValueError:
                continue
            if amount <= 0 or grams <= 0 or not keep_unit(unit) or unit.lower() in seen:
                continue
            seen.add(unit.lower())
            units.append(f"{unit}={number(grams / amount)}")
            if len(units) == MAX_PORTIONS:
                break

        if not units and category not in PALM_CATEGORIES:
            dropped["no portion"] += 1
            continue
        seen_names.add(name)
        n = nutrients[k]
        kept.append((
            k, name.replace("\t", " "), food["food_category_id"],
            number(n[ENERGY_KCAL]), number(n[PROTEIN]), number(n[CARBS]), number(n[FAT]),
            "1" if is_liquid(name, category) else "0", ";".join(units),
        ))
    return kept, dropped, categories


def main():
    folder, out = sys.argv[1], sys.argv[2]
    kept, dropped, categories = build(folder)
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write("# USDA FoodData Central, SR Legacy (April 2018), public domain (CC0 1.0). "
                "fdc_id, name, category_id, kcal, protein_g, carbs_g, fat_g per 100 g, liquid, portions\n")
        for row in kept:
            f.write("\t".join(row) + "\n")
    if "--report" in sys.argv:
        print("kept", len(kept), "dropped", sum(dropped.values()), dict(dropped))
        by_cat = Counter(categories[r[2]] for r in kept)
        for c, n in by_cat.most_common():
            print(f"  {n:5d} {c}")
        print("without portions", sum(1 for r in kept if not r[8]))
        print("liquids", sum(1 for r in kept if r[7] == "1"))
        print("bytes", os.path.getsize(out))


if __name__ == "__main__":
    main()
