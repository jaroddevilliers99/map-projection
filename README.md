# Table Map 3D (Minecraft 1.20.1, Forge 47+)

Put a filled map in an item frame on top of a block and it becomes a 3D model of that area,
never more than 0.7 of a block tall. Maps on walls are unchanged.

- **Sneak + right-click** any map on the table: Scale slider, Start height slider, style button.
- Maps touching each other form one table. The first one placed sets the scale, area and orientation.
- Install on both the server and every player's game (single player: just drop it in `mods`).

## Get the .jar
**GitHub:** push this folder to a repository, open the *Actions* tab, open the latest run and
download `tablemap3d-mod`.

**On your PC:** install JDK 17, open a terminal in this folder and run `gradlew build`
(`./gradlew build` on Mac/Linux). The jar appears in `build/libs`.

## Notes
- Areas never generated in your world stay blank; the mod does not create new terrain.
- Large zoomed-out maps fill in gradually.
- Flowers, torches and other walk-through details are left out.
- Hologram light is real but white (vanilla has no coloured block light); the blue glow is drawn.
