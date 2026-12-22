### METRICS-TESTING-1 — The module is covered by behaviour tests over the scrape text and a structural guard
- **kind:** info
- **depends:** METRICS-ISOLATION-1, METRICS-SCRAPE-1

Behaviour is read back through the scrape text; the isolation rule METRICS-ISOLATION-1 is guarded structurally. The registry is process-global, so tests use unique meter names.
