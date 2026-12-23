# Table Map 3D (Minecraft 1.20.1, server-side Forge 47+)

Put a filled map in an item frame on top of a block and it becomes a 3D model of that area,
never more than 0.7 of a block tall. Maps on walls are unchanged.

**Install on the server only.** Players join with a normal, unmodded 1.20.1 game.
For single player, put it in your own Forge `mods` folder.

- **Sneak + right-click** any map on the table to open the control panel:
  top row = scale, middle row = start height, bottom row = fine steps and style.
- Maps touching each other form one table. The first one placed sets the scale, area and orientation.

## Get the .jar
Open the repository's **Actions** tab, open the latest green run and download `tablemap3d-mod`.
Unzip it and put the jar in the server's `mods` folder.

## Notes
- The model is made of block display entities. Bigger tables use coarser detail to limit lag.
- Areas never generated in your world stay blank; no new terrain is created.
- Water shows as blue glass, chests as planks; flowers and torches are left out.
- Grass and leaf tint follows the biome where the table stands.
- Hologram light is white (vanilla has no coloured block light); the blue comes from the model and particles.
