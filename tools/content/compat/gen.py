"""Generator of the "compat" module: recipes that join Beach Craft with other mods.

Run:  cd tools && python3 -m content.compat.gen
Writes into src/main/modules/compat/.

Whatever can go by a common tag does so in the module that owns the item (c:foods/cooked_rice, c:crops/rice,
c:crops/coconut in food; c:starfish in world). What is left are recipes where the other mod names one item of its own,
or gives one of its own items. They live in data/raft/recipe/compat/<mod>/ and load only when every mod they need is
installed and still has the items they name (fabric:load_conditions), so Beach Craft alone never sees them.
"""
import os
import re
import shutil
import sys

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..')))

from bclib import assets as A  # noqa: E402
from bclib.paths import module_dir  # noqa: E402

M = 'compat'
FD = 'farmersdelight'
RICE = 'raft:cooked_rice'
ANY_RICE = '#c:foods/cooked_rice'
COCONUT = '#c:crops/coconut'
COUNT = {}


def strings(o):
    if isinstance(o, str):
        yield o
    elif isinstance(o, dict):
        for v in o.values():
            yield from strings(v)
    elif isinstance(o, list):
        for v in o:
            yield from strings(v)


def conditions(mods, *data):
    """Loads only with these mods, and only if they (still) have every item the recipe names."""
    ids = sorted({s for d in data for s in strings(d) if re.fullmatch(rf"(?:{'|'.join(mods)}):[a-z0-9_/]+", s)})
    c = [{'condition': 'fabric:all_mods_loaded', 'values': list(mods)}]
    if ids:
        c.append({'condition': 'fabric:registry_contains', 'registry': 'minecraft:item', 'values': ids})
    return c


def recipe(mods, name, data, unlock=None):
    """data/raft/recipe/compat/<first mod>/<name>.json, plus the recipe-book unlock when the player gets `unlock`."""
    mods = [mods] if isinstance(mods, str) else mods
    path = f'compat/{mods[0]}/{name}'
    # 'type' of the mod's own recipe kinds is no item
    cond = conditions(mods, {k: v for k, v in data.items() if k != 'type'})
    A.write_json(M, f'data/raft/recipe/{path}.json', {'fabric:load_conditions': cond, **data})
    COUNT[mods[0]] = COUNT.get(mods[0], 0) + 1
    if unlock is None:
        return
    rid = f'raft:{path}'
    A.write_json(M, f'data/raft/advancement/recipes/misc/{path}.json', {
        'fabric:load_conditions': cond,
        'parent': 'minecraft:recipes/root',
        'criteria': {
            'has_ingredient': {'conditions': {'items': [{'items': unlock}]}, 'trigger': 'minecraft:inventory_changed'},
            'has_the_recipe': {'conditions': {'recipes': rid}, 'trigger': 'minecraft:recipe_unlocked'}},
        'requirements': [['has_the_recipe', 'has_ingredient']],
        'rewards': {'recipes': [rid]}})


def shapeless(ingredients, result, count=1, category='misc', group=None):
    d = {'type': 'minecraft:crafting_shapeless', 'category': category}
    if group:
        d['group'] = group
    return {**d, 'ingredients': ingredients, 'result': {'count': count, 'id': result}}


def shaped(pattern, key, result, count=1, category='misc'):
    return {'type': 'minecraft:crafting_shaped', 'category': category, 'key': key, 'pattern': pattern,
            'result': {'count': count, 'id': result}}


def smelting(ingredient, result):
    return {'type': 'minecraft:smelting', 'category': 'misc', 'cookingtime': 200, 'experience': 0.1,
            'ingredient': ingredient, 'result': {'id': result}}


# ================================================================================================= cooked rice
def cooked_rice():
    """Farmer's Delight and its add-ons name farmersdelight:cooked_rice itself in these recipes, so each gets a twin with
    our cooked rice. Where a recipe takes several, one is ours and the rest either kind: every mix works, and the twin
    never doubles the original. (Raw rice needs nothing: they take the tag c:crops/rice.)"""
    f = lambda x: f'{FD}:{x}'  # noqa: E731
    # the way out for everything else that wants theirs: put ours in a bowl
    recipe(FD, 'cooked_rice', shapeless([RICE, 'minecraft:bowl'], f('cooked_rice')), RICE)
    for fish in ('cod', 'salmon'):
        recipe(FD, f'{fish}_roll', shapeless([f(f'{fish}_slice')] * 2 + [RICE], f(f'{fish}_roll'), 2), RICE)
    recipe(FD, 'kelp_roll', shaped(['RXR', '###'], {'#': 'minecraft:dried_kelp', 'R': ANY_RICE, 'X': '#c:foods/vegetable'},
                                   f('kelp_roll')), RICE)
    recipe(FD, 'roasted_mutton_chops', shapeless([f('cooked_mutton_chops'), '#c:crops/beetroot', 'minecraft:bowl', RICE,
                                                  '#c:crops/tomato'], f('roasted_mutton_chops')), RICE)
    recipe(FD, 'steak_and_potatoes', shapeless(['minecraft:baked_potato', 'minecraft:cooked_beef', 'minecraft:bowl',
                                                '#c:crops/onion', RICE], f('steak_and_potatoes')), RICE)
    recipe(FD, 'honey_glazed_ham_block', shapeless(
        ['minecraft:sweet_berries', 'minecraft:honey_bottle', 'minecraft:sweet_berries', 'minecraft:sweet_berries',
         f('smoked_ham'), 'minecraft:sweet_berries', RICE, 'minecraft:bowl', ANY_RICE], f('honey_glazed_ham_block')), RICE)

    r = 'rusticdelight'
    for colour in ('black', 'blue', 'green', 'orange', 'pink', 'purple', 'red', 'white', 'yellow'):
        recipe([r, FD], f'bell_pepper_roll_{colour}', shapeless([f'{r}:bell_pepper_slice_{colour}'] * 2 + [RICE],
                                                                f'{r}:bell_pepper_roll_{colour}', 2), RICE)
    recipe([r, FD], 'calamari_roll', shapeless([f'#{r}:calamari_roll_ingredients'] * 2 + [RICE], f'{r}:calamari_roll', 2), RICE)
    recipe([r, FD], 'cherry_blossom_roll', shapeless([f'#{r}:cherry_blossom_ingredients'] * 2 + [RICE],
                                                     f'{r}:cherry_blossom_roll', 2), RICE)

    # Rustic Delight replaces Farmer's Delight's fried rice with one that names farmersdelight:rice instead of the tag
    recipe([r, FD], 'cooking/fried_rice', {
        'type': f'{FD}:cooking', 'container': {'count': 1, 'id': 'minecraft:bowl'}, 'experience': 1.0,
        'ingredients': ['raft:rice', f'#{r}:fried_rice_ingredients', '#c:foods/carrot', '#c:foods/onion'],
        'recipe_book_tab': 'meals', 'result': {'count': 1, 'id': f('fried_rice')}}, 'raft:rice')

    u = 'ubesdelight'
    key = {'A': ANY_RICE, 'B': '#minecraft:leaves'}
    recipe([u, FD], 'leaf_feast_cooked_rice', shaped(['AAA', 'AAA', 'BBB'], key, f'{u}:leaf_feast_cooked_rice'), RICE)
    recipe([u, FD], 'leaf_feast_cooked_rice_half', shaped(['AAA', 'BBB'], key, f'{u}:leaf_feast_cooked_rice_half'), RICE)
    recipe([u, FD], 'leaf_feast_cooked_rice_from_leaf_feast',
           shapeless([RICE] + [ANY_RICE] * 5 + [f'{u}:leaf_feast'], f'{u}:leaf_feast_cooked_rice'), RICE)
    recipe([u, FD], 'leaf_feast_cooked_rice_half_from_leaf_feast',
           shapeless([RICE] + [ANY_RICE] * 2 + [f'{u}:leaf_feast'], f'{u}:leaf_feast_cooked_rice_half'), RICE)


# ================================================================================================= coconuts
def coconuts():
    """Any whole coconut into Ecologics' slices. By hand 2, as many as Ecologics gives for breaking its coconut with an
    axe; with a knife on the cutting board 3: their food value (3 x 2) is that of our whole coconut (6)."""
    e = 'ecologics'
    recipe(e, 'coconut_slice', shapeless([COCONUT], f'{e}:coconut_slice', 2), COCONUT)
    recipe([FD, e], 'cutting/coconut_slice', {
        'type': f'{FD}:cutting', 'ingredients': [COCONUT],
        'result': [{'item': {'count': 3, 'id': f'{e}:coconut_slice'}}], 'tool': '#c:tools/knife'})


# ================================================================================================= starfish
def starfish():
    """The colours only other mods have, and This Rocks, whose one starfish item keeps its colour in a component. The
    recipes for our own three colours take the c:starfish/<colour> tags (content/world), Naturalist's included."""
    def uses(mod, colour, ingredient, unlock):
        dye = f'minecraft:{colour}_dye'
        recipe(mod, f'{colour}_dye_from_starfish', shapeless([ingredient], dye, group=f'{colour}_dye'), unlock)
        recipe(mod, f'{colour}_dye_from_smelting_starfish', smelting(ingredient, dye), unlock)
        recipe(mod, f'glowing_starfish_{colour}', shapeless([ingredient, '#raft:glow_materials'], f'raft:glowing_starfish_{colour}',
                                                            category='building', group='glowing_starfish'), unlock)

    uses('naturalist', 'blue', 'naturalist:blue_starfish', 'naturalist:blue_starfish')

    def variation(value):
        return {'fabric:type': 'fabric:components', 'base': 'rocks:starfish', 'components': value}
    for colour in ('red', 'pink', 'orange'):
        i = variation({'minecraft:block_state': {'variation': colour}})
        if colour == 'red':
            # one without a stored colour (creative inventory, /give): the block's own default is red
            i = {'fabric:type': 'fabric:any', 'ingredients': [i, variation({'!minecraft:block_state': {}})]}
        uses('rocks', colour, i, 'rocks:starfish')

    # Beach Craft's own pot dish, for the cooking pot of Farmer's Delight as well
    recipe(FD, 'cooking/starfish_stew', {
        'type': f'{FD}:cooking', 'container': {'count': 1, 'id': 'minecraft:bowl'}, 'cookingtime': 200, 'experience': 1.0,
        'ingredients': ['#c:starfish', COCONUT, 'raft:chili_pepper', ['minecraft:kelp', 'minecraft:dried_kelp']],
        'recipe_book_tab': 'meals', 'result': {'count': 1, 'id': 'raft:starfish_stew'}}, '#c:starfish')


def main():
    out = module_dir(M)
    if os.path.isdir(out):
        shutil.rmtree(out)
    os.makedirs(out)
    cooked_rice()
    coconuts()
    starfish()
    A.flush(M)
    print('compat:', ', '.join(f'{k} {v}' for k, v in COUNT.items()), 'recipes')


if __name__ == '__main__':
    main()
