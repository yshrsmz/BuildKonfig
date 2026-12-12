## Finishing a change

When a change touches code (anything beyond docs or configuration), run both of these Claude Code skills on its diff before reporting the change as done, and before opening or updating a pull request for it:

1. The `simplify` skill (`/simplify`): apply the cleanups it finds.
2. The `code-review` skill (`/code-review`): fix the real problems it finds.

Invoke them yourself through the Skill tool; they do not need the user to type the command. Run `simplify` first, because it edits code; `code-review` then reviews the final diff. After fixing anything either one found, run the affected tests again and report what each review found, what was fixed, and what was skipped with the reason.

Do not pass the `max` or `ultra` level to `code-review` unless the user asks for it. Without a level it reuses the last level the user typed.

A finding on code the change touched, including code only moved to another file or class, is not skipped as "out of scope" (see "Making changes" in `AGENTS.md`).
