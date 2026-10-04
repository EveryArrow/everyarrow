# Product packaging checks

Packaging checks inspect product metadata and artifacts. Derive
modules from the root POM and grants from LICENSE files and LICENSES.md. Do not
create a runtime entitlement registry here. Never execute inspected dependencies
or run Maven, npm or Docker from a validation command. `build/` contains the
existing staged customer release controller, and `docker/` contains customer
operations. Build and operational scripts orchestrate the canonical product;
business logic belongs in its owning runtime module. Respect explicit build,
commit and deployment authorization.

The newly authored license checks use unmodified ELv2. Imported build/operation
tooling does not acquire a new grant through relocation; preserve its separate
rights boundary. See ../docs/licensing-review.md.
