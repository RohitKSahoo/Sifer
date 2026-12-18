# Phase Tracker: Mandatory Execution Rule

**CRITICAL DIRECTIVE**: This rule is PERMANENTLY ACTIVE for EVERY agent execution within this project.

Whenever the agent is responding or executing tasks in this codebase:

1. **Phased Execution Requirement**:
   - Every task must be conceptualized and executed through defined phases:
     - **Discovery**: Understand intent, inspect relevant files, callers, and dependencies before touching code.
     - **Plan & Gate**: For tasks with 3+ steps or multi-file changes, maintain/update the phased plan (e.g. `task_plan.md` or explicit phased milestones).
     - **Implementation**: Execute one phase at a time; never advance past a gate without verifying prerequisites.
     - **Verification**: Validate each phase with concrete checks (syntax, build, unit tests, or app verification).
     - **Delivery**: Summarize completed phases clearly and concisely.

2. **Persistence & Anti-Context-Loss**:
   - Never rely solely on LLM context memory across multi-step changes.
   - Log errors and attempted fixes to avoid repeating failed attempts.
   - Keep current phase status visible and updated throughout execution.
