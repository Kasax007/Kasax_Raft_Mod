## Beach Craft (Raft) 3.4.14 for Minecraft 26.3

Clean-up.

- The two fixes for other mods moved to Quest Icons 1.3.9, where a modpack switches them on in `config/questsicons/pack_options.json`:
  - BetterEnd: a tree next to an already generated chunk could stop End world generation (since 3.4.7), now `betterend_tree_fur`.
  - Farming for Blockheads with Not Enough Recipe Book: the Market opened empty (since 3.4.9), now `farming_market_displays`.
- Beach Craft itself does not change. Packs with BetterEnd, or with Farming for Blockheads and Not Enough Recipe Book,
  should add Quest Icons 1.3.9 or later and switch the fix on:

  ```json
  "pack_fixes": {"betterend_tree_fur": true, "farming_market_displays": true}
  ```

Worlds from 3.4 load as they are.
