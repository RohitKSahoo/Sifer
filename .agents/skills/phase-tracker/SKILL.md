---
name: phase-tracker
description: >
  Tracks, manages, and executes multi-phase tasks using persistent disk-backed phase tracking files.
  Ensures every complex or multi-step task adheres to strict phased execution: Discovery & Context ->
  Planning -> Implementation -> Verification & Testing -> Delivery. Prevents context drift and ensures
  checkpoints and progress states are saved to disk.
---

# Phase Tracker Skill

The **phase-tracker** coordinates structured execution by breaking tasks into clear, sequential phases backed by disk persistence.

## Core Phased Workflow

Every task runs through sequential phases:
1. **Phase 1: Discovery & Requirements**
   - Understand the user's intent, constraints, and current code state.
   - Inspect files, callers, dependencies before making any changes.
   - Record key facts and architecture findings.

2. **Phase 2: Planning & Phase Formulation**
   - Define concrete, testable phases for the change.
   - For non-trivial tasks (3+ steps or architectural changes), create or update `task_plan.md` in the project root.
   - Establish explicit verification gates before implementing.

3. **Phase 3: Execution / Implementation**
   - Execute strictly phase-by-phase. Do not skip ahead without completing prerequisite phases.
   - Follow root-cause fixes, minimal working diffs, and codebase consistency.
   - Update phase status: `pending` -> `in_progress` -> `complete`.

4. **Phase 4: Verification & Gate Checking**
   - Verify changes against acceptance criteria and edge cases.
   - Run builds, linters, or tests (e.g. `./gradlew assembleDebug` or relevant test suite).
   - Resolve any errors before marking the phase complete.

5. **Phase 5: Delivery & Summary**
   - Summarize completed phases concisely.
   - Report what was accomplished, what checks passed, and next steps if any.

## State Persistence
- For non-trivial or multi-turn tasks, maintain `task_plan.md` in the workspace root.
- Re-read current phase before making significant modifications.
- Record any errors encountered and the resolution adopted to prevent cyclic mistakes.
