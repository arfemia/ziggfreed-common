"""The build kit: what every built place shares, whether a hub district, a dungeon room or a boss arena.

Standard library only; run every tool with `python -I`. Put this repository's tools/ on sys.path, then
`from buildkit import canvas`. A place's own script holds its look and its rules; the kit knows no place, so nothing
here imports from tools/rooms/ or from a consumer. Never shipped.

- prefabio   prefab files read and written, and the engine's turns
- blockinfo  what a block is: its colour, the boxes it fills, the cells it reaches
- gameids    does every id a place names exist in the installed game and the next
- canvas     the grid a place is drawn on, the prefabs it spawns, its marks, the guard on what it overwrites
- shapes     columns, pillars, outlines, scatter, patches, a prefab stood on its own ground
- frame      a piece drawn once from its own front and stood facing any side
- outdoors   a worn way's paving, a tree's crown cut to its room, a line hung between two posts
- masonry    towers on their feet, arches, roofs, round towers, a ring of arches, a bell
- interiors  walls laid in courses, an archway through one, a picture in blocks, a roof truss
- caves      a natural cave's rooms, ice, skin and dressing
- probe      a finished place read back: where a walker, a leaper and a wide creature get to, where one falls out
- light      how bright a finished place is: the server's own light flood, with a command
- noise     the seeded rolls and curves of drawn land
- cliffs     beds of rock, slots, noses, treads and fallen blocks: the shapes of a rock wall
- support    does a block meet its own support, and what falls when a light is used: the server's own test
- iso        pictures from a corner or from above
- persp      pictures from where a player stands
- views      a weather's sky and fog by hour, and many persp views drawn at once
- sheets     one titled sheet of many pictures, each before beside its after
- workspace  the repositories and packs family.properties names
"""
