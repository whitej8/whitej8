# Dosed

Android app that reminds someone to take their medicines and checks the handful is right.

## Read these, in this order

1. **`BUILD.md`** is the work order: what to build, in what sequence, what is blocking, and what
   has to be seen on a phone before a piece counts as done.
2. **`SPEC.md`** is **the single source of truth for behaviour**. Every decision and the reasoning
   behind it is there.

`BUILD.md` deliberately states no requirements, only pointers into `SPEC.md`. If the two ever
disagree, `SPEC.md` wins and `BUILD.md` has a defect to fix.

## Do not take behaviour from these

`README.md`, `HANDOFF.md` and `SPEC-MODIFICATIONS.md` are **superseded** and each says so at the
top. They describe a previous design, and three simultaneously authoritative documents is the
reason this project was restarted. Read them for history only.

## State of the repo

**Nothing has been built from `SPEC.md`.** The tree is the previous implementation, which is
**reference, not foundation**: read it for what was tried, take no decisions from it. `BUILD.md`
names the two files worth carrying over and nothing else.

## Rules that must survive a context reset

The full set is in `BUILD.md`. These three cause real damage if forgotten:

- **Never build, install, or bump the build tag without an explicit go-ahead.** Compile the issues,
  discuss the solution, then build.
- **Build tags are `bc`, starting at `bc001`. A number is never reused and `versionCode` never goes
  backwards.** A lower version code needs an uninstall, which deletes the database and every
  reference photograph.
- **Never `fallbackToDestructiveMigration`.** After the first real install, a schema change gets a
  real migration, verified by staging the old version and confirming the rows survived.

## Open questions

`SPEC.md` section 20 lists what is undecided. `BUILD.md` lists what is blocking work and which work
each thing blocks. Both are short. Read them before asking, and raise anything missing rather than
choosing for the user.
