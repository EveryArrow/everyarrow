# Customer installer

Use the canonical product checkout and product release repository. Reuse the
existing installer, network, image, database and identity-volume contracts.
Do not include merchant/signing services or generate production authority keys.
Never check in generated projects, live environment files, credentials, downloads
or runtime identity state. Keep docs under `../../docs/`.
