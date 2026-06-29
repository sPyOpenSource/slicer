# Learning Record 0001: Understanding BooleanGrid

## What I Learned

- BooleanGrid represents a 2D layer slice as a rectangular grid of bits using `java.util.BitSet`
- The grid resolution matches the 3D printer's finest resolution (typically 0.1mm or finer)
- Each pixel is either "solid" (true) or "air" (false)
- Boolean operators (union, intersection, difference, complement) operate on whole BitSets at once
- Internal helper classes (`iPoint`, `iRectangle`, `iPolygon`) work in integer grid coordinates
- Lazy evaluation is claimed but most operations are eager

## Key Insights

- Memory usage scales with O(width × height) of the bounding rectangle
- BitSet operations are fast for simple shapes but wasteful for sparse geometry
- The `offset()` operation (grow/shrink by distance) is the most computationally expensive
- Object allocation (new Point2D, new BitSet) is a major source of GC pressure

## Questions to Explore Next

- How does the hatch generation algorithm work?
- Why is offset() so expensive?
- Can we use spatial partitioning to skip empty regions?
