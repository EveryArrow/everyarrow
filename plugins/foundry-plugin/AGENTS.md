# Foundry plugin

Preserve the existing processors/domain/model boundaries and Event Manager
handler contracts. Checked-in bootstrap and demo registry resources remain
separate from generated per-project `service_registry_db.json` artifacts owned
by `foundry.project_artifact`. Change canonical schema/generators rather than
hand-editing generated output. Document customer flows under `../../docs/`.
