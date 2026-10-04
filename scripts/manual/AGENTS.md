# Retained customer migrations

These files are the original customer migration inputs now owned by the
canonical product. Keep historical IDs and bytes stable. Add forward migrations
through `../database-upgrades/everyarrow-docker-manifest.json` for changed behavior.
Do not import private account bindings, job workers, marketing systems or live
credentials. Product database documentation is under `../../docs/`.
