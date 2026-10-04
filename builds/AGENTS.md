# Customer packaging

These are maintained source inputs to the existing staged Docker release flow.
Keep deployment support distinct from product logic and generated output. Source
contexts, registry selection, checksums and provenance must agree. Never include
private licensing/payment services, keys, live environments or customer data.

Document customer packaging under `../docs/`. License and database-source review
remain release gates. Building, committing and publishing require authorization.
