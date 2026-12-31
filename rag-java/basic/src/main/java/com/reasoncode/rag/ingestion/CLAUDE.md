# Ingestion rules
- Five stages in order: load, scrub, split, chunk, store. Do not merge them.
- Each stage is a port (interface) and one adapter, in its own package.
- Each stage has a banner comment and its own unit test.
- Scrub runs before any stage that stores or embeds text.
