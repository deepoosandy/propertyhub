# Project status and work board (always applies)

- After **any** change (code, schema, contract, docs, config, agents, skills), run skill `update-status` before reporting to the user. A task is not finished until `docs/project-status.md` reflects it.
- The orchestrator owns `docs/project-status.md`, `docs/work-board.md` and the roadmap status table. Specialist agents never edit them; they end their report with a **Status update** line.
- Every task given to an agent gets a row on `docs/work-board.md` before the agent starts, and is closed there (with QA and review verdicts) when it ends.
- Test counts recorded anywhere must come from a run you saw; skipped suites are NOT VERIFIED.
