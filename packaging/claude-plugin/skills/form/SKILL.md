---
name: form
description: "Making new parts read as real masses: close faces into volumes, drop the faces that end up inside, give masses a profile, and let every member land on something that carries it. (Advisory heuristic for building with Autosketch: suggestions to weigh, not rules.)"
---
<!-- Generated from library/knowledge/heuristics/form.md by `npm run package:plugin`; edit that file instead. -->
# Form and load paths

Suggestions to consider. They suit frames, wireframes and large structures most, but the ideas carry over to solid builds. Break them on purpose when the design calls for it.

## Volumes, not planes
- **Close every face into a volume.** A tilted plane of beams hanging between two supports reads as paper. Posts down to the level below and a tie across the foot turn it into a wedge that reads as mass.
- **Drop interior faces.** When two volumes stack or meet, the face they share ends up inside the combined mass and adds tangle without describing the form. Remove it, keeping only the members that carry load.
- **Lines describe outsides.** In a frame, each line should trace an edge of some mass. A line that traces nothing reads as clutter.
- **Think in depth.** A portal can be a pyramid instead of a wall. A flight can rise through space instead of lying in one plane.

## Profile, not boxes
New masses that are plain rectangles often read as filler. Consider giving them a profile:
- stepped setbacks or corbels;
- slopes that match a slope the build already uses (a 1-in-3 ramp, a chamfer);
- arches and vaults, or arches carrying smaller arches;
- telescoping forms, with smaller copies nested in larger ones and their feet kept level;
- sheared volumes that follow an existing slope;
- cantilevers that are deep at the support and thin at the tip.

Stay within the build's own vocabulary. A profile it doesn't already use can look as foreign as a box.

## Load paths
- **Every foot lands on a member.** A foot resting on the bare face of a mass, with no line under it, reads as hanging in the air.
- **Supports land on the surface of what's below.** A support that pierces the volume under it reads wrong. Let it stop at that volume's surface, with a bearing line across it.
- **An arch already works as a column.** Give it one support per foot, not a box of four posts around it.
- **Size supports to their load.** Long thin posts under a heavy mass look precarious. Short spans and many light posts look fussy.
- **Horizontals earn their place.** A ring or beam that neither carries nor ties anything reads as decoration. Some builds want that, but many frame styles don't.
- **Clear leftovers after rework.** Stubs, doubled posts and the old supports of a moved part make the structure look unfinished.

## Detail and hierarchy
- **Show hierarchy through member size or a second material**, not through more lines. In a frame built from one material, a new 1-block line looks the same as the main structure, so extra lines read as tangle.
- **Broken or ruined members with clean square ends read as unfinished work.** Ruin reads as deliberate only when something tells the eye so: debris, weathering, a different block.
