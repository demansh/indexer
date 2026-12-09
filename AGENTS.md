# Agent instructions

## Skill: task tracking with `tt`

Work items are tracked with `tt`, a file-based kanban tracker (source and full docs: `~/dev/pet/task-tracker`,
`README.md`). Use the CLI for every structural change; edit files by hand only to write descriptions.

### Layout
- `tasks/.tracker.yml` — config: `nextId` counter and board columns `todo`, `doing`, `done`.
- `tasks/NNN-<slug>/readme.md` — a user story; every other `.md` in that folder is a task of the story.
- `tasks/NNN-<slug>.md` — a task without a story.
- Ids are shared by stories and tasks. The `id` in front-matter is the source of truth; file names are cosmetic.

### Commands
- Create a story: `tt story <title> -t <tag>`
- Create a task in a story: `tt new <title> --story <storyId> -t <tag>`
- Change status: `tt start <id>` (→ `doing`), `tt done <id>` (→ `done`), `tt mv <id> <status>`
- Move a task between stories: `tt assign <id> [storyId]`
- Rename a task or story: `tt rename <id> <new title>` (updates `title` and renames the file or story folder)
- Inspect: `tt ls`, `tt show <id>`, `tt path <id>`
- Validate: `tt check`

### Rules
- Never pick ids or edit `nextId` by hand; always create stories and tasks through `tt`.
- Change titles only via `tt rename`, not by editing front-matter or renaming files by hand.
- After creating a task, write its description in the file body below the front-matter.
- A story `readme.md` contains: Goal, Definition of Done, list of tasks with dependencies.
- A task contains: Scope (with dependencies), Versions, Requirements, Acceptance criteria; Decision if one was made.
- Write task descriptions in English.
- Change statuses only via `tt start` / `tt done` / `tt mv`, not by editing front-matter.
- Mark a task `doing` when work on it starts and `done` only when all acceptance criteria are met.
- Run `tt check` after any change in `tasks/`.
- Commit changes in `tasks/` together with the code they describe.

## Code conventions
- Packages: shared data access in `com.dem.indexer.db.repo` (models in `db.repo.model`); a feature module such as
  `com.dem.indexer.discovery` splits into `config`, `service` and `model`. `service` has two sub-packages:
  `service.interfaces` for service and strategy interfaces, `service.impl` for their implementations
  and package-private helpers; tests mirror this layout. Do not put handwritten code into
  `com.dem.indexer.db` itself: it is the jOOQ codegen package.
- Services and repositories are an interface plus an implementation. Name the implementation `Default<Interface>`
  unless it is something specific. Service names contain `Service` (`IndexPlanLoadService`).
- No comments in production code, except short Javadoc on service interfaces.
