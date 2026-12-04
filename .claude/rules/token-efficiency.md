# Token efficiency (always applies)

- CLAUDE.md is already in context: never re-read it or restate it.
- Never read a whole doc. `grep -n` for the heading/path/schema, then Read that range (offset/limit). Above all `docs/api-contract.yaml` (~1300 lines).
- Read only files you will change or directly depend on. No exploratory sweeps, no re-reading after an edit.
- Prefer Edit over Write for existing files; never echo file contents back.
- Quiet commands: `mvn -q`, `npm test --silent`, `| tail -30` on long output; rerun only the failing test.
- Subagents: spawn only when asked or for a whole feature. Brief with exact files + line ranges + acceptance criteria; never "read all docs first". One agent per task, no parallel fan-out for small work.
- Replies and agent reports: changed files, test result, open issues. No recap of the task, no code dumps.
