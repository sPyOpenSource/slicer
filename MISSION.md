# Mission: Understanding BooleanGrid for Performance Optimization

## Why

I am learning about the `BooleanGrid` class in the Slicer project to understand its performance characteristics and identify optimization opportunities. The performance analysis identified this class as the primary bottleneck.

## Goals

1. Understand how BooleanGrid represents 2D geometry using bitsets
2. Learn the algorithms used for Boolean operations (union, intersection, difference)
3. Identify performance bottlenecks in the current implementation
4. Learn optimization techniques for bitmap-based geometry processing
5. Apply this knowledge to improve the slicer's performance

## Context

The Slicer project is a Java-based 3D printing host controller. The `BooleanGrid` class (2,897 lines) is the core geometry engine that performs 2D boolean operations on layer slices. It uses `java.util.BitSet` to represent solid/air pixels at machine resolution.
