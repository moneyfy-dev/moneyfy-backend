# Recover accepted BCI proposals after a lost gateway response

User reported Cloudflare origin_gateway_timeout for web.moneyfy.cl at 2026-12-31T01:07:03Z. Read-only inspection found the new owned quote had a complete accepted BCI result, official PDF, a Pendiente transaction and backend HTTP200 at01:07:10Z. Buyer mail arrived with the identical-size official PDF. No proposal was reissued during diagnosis.

Implement an authenticated read-only status endpoint that checks both quote/attempt ownership and the exact persisted transaction before exposing the official document. Web recovery uses bounded GET polling after a lost response, on reload and manual status checks; it never retries issuance. Existing UNKNOWN attempts stay blocked. Add transport exception class/timing diagnostics without messages or payloads. No insurer settings, timeouts or financial data are changed.

Contract and deployment ordering: docs/bci-proposal-recovery.md. Existing user authorization to fix the flow and publish QA continues. Validation and actual deployment status are recorded separately in consolidated memory; local tests are not live insurer tests.
