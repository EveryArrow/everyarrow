# EveryArrow Console

The customer React Console lives here in the canonical product repository.
It uses TypeScript and Vite. The public website and homepage processing are
outside this repository's customer distribution.

Event Manager metadata owns navigation, zones and toolbar composition. API and
authentication helpers consume that backend contract; UI restrictions do not
replace backend authorization. The installer generates runtime configuration
from the chosen installation. Checked-in `public/config.js` does not select EA's
private development backend.

See [the product guide](../docs/product-guide.md),
[source map](../docs/product-source-map.md) and
[project code boundary](docs/project-code-boundary.md).
Installation/credit UX remains unfinished under product issue #34.

When development validation is authorized, the package exposes `typecheck`,
`test`, `lint`, `build` and `dev` scripts. These require the project's dependencies;
none is a release or deployment command. Customer builds use the existing staged
Docker flow described in [scripts/build](../scripts/build/README.md).
Source grants, npm dependency/asset inventories and built Console legal evidence
remain release requirements; do not infer an ELv2 grant from the repository root.
