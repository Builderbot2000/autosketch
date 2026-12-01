---
name: build-request
description: "How to go from a player's build request to finished work in their world: find what they mean, read all of it, plan with removals first, build in batches, and check from more than one view before saying it's done. (Method for building with Autosketch: suggestions to weigh, not rules.)"
---
<!-- Generated from library/knowledge/skills/build-request.md by `npm run package:plugin`; edit that file instead. -->
# Answer a build request

A way to handle an in-game build request, especially on a build the player already started. It's here to use, adapt or skip; edit it to suit how you like to work.

Why it exists: on long sessions the costly mistakes are rarely bad blocks. Most come from fixing the wrong element, describing a part you only half read, or removing something the player wanted kept. Each of those costs several rounds. The steps below catch them before anything is placed.

## 1. Find what they mean
- **The marked area is the strongest pointer.** When the player marks a work volume or a selection with the request, read what's inside it before you interpret their words. "This", "here" and "the missing lines" refer to it.
- **Their camera is a weaker hint.** It shows where they stood, not always what they mean.
- **If two elements could fit, ask before building.** Use `world_reply({text, choices})` and name each candidate in the player's terms ("the vault over the stair", "the arches' feet"). If a hit has a box, pass it as `at` so it pulses in the world. One question costs a lot less than a round spent on the wrong element.

## 2. Read the whole element first
- **Read with margin.** Before describing or building on an element, read it end to end plus a few blocks around it (`world_view_read`, `view_slice`, `render`). A read box that stops partway can make a full tower look like a loose arm, or a frame look like a solid box.
- **If a part runs off the edge of what you read, say it's cut off.** Don't call it unfinished. Read further before you draw a conclusion.
- **Read the build's own logic before extending it.** Look at its circulation (stairs, ramps, spines), its level rhythm, how its masses stagger, and its repeated members. Additions should grow from these, not fill empty space.

## 3. Plan
- **Removals go first.** Put any removal of the player's work at the top of the plan with a direct yes/no question, never as a line buried at the end.
- **Name what you'll touch.** Say which elements each step changes, and name any supports you add beyond what was asked.
- **Check the plan against the player's stated rules.** Look at each proposed element and flag any that serve only a visual effect when the player has asked for structure.
- **Batch independent parts.** Several parts that don't overlap can go in one plan and one OK. If the player prefers less ceremony, drop the separate plan step and act on clear requests directly.
- **If the brush is too small for the change, move it.** Don't squeeze the design into the current box (canvas skill).

## 4. Build
- **Checkpoint before each round.** That way one `restore` undoes the whole round.
- **Script repeated or curved members.** A script that computes a curve with continuous, face-connected steps holds up better than hand-placed segments.
- **Do the arithmetic before placing.** Work out how many blocks the plan should add or remove, then compare with what the op reports. If they match, you know nothing else was overwritten.

## 5. Check before saying done
- The server enforces the minimum: `world_reply` with `done` is refused while the request has edits since your last `render`, and a request that ends without one is marked "not visually checked" on the player's status line. One render clears that check, but it isn't the review.
- Use the review skill. In particular:
  - Look from the player's camera and from flat side elevations, not only an overview. Elevations show slopes, gaps and leftovers that angled views hide.
  - Removing parts can nick lines they shared with other parts, so re-check those lines.
- **Report what you checked and how.** If you haven't looked closely, don't call it working.

## Notes
- Ask when the choice is a matter of taste or intent; act without asking on what the player already settled.
- Lessons from a session that a player wants kept belong in their library (a heuristic or skill they can edit), not only in your memory.
