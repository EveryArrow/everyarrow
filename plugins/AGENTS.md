# Customer product plugins

These six source modules belong to the canonical product repository. The surface
manifest in `../builds/event-manager-surfaces/everyarrow-public.json` selects
their runtime IDs; do not create a second plugin catalog. Plugin JARs run inside
Event Manager, except the separately packaged DITTOE worker.

Keep callable entrypoints in processors, business behavior in domain code, and
registry resources in `src/main/resources/META-INF/everyarrow/`. Preserve the
existing handler, Security and Perch boundaries. Source resources and generated
staging are distinct; never check in target output or staged JARs.

Read the nearest plugin guidance before edits. Product docs belong under
`../docs/`. Imported-code distribution remains subject to the rights review in
`../docs/licensing-review.md`; source relocation grants no additional rights.
