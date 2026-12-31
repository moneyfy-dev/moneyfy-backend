# Recover a persisted BCI proposal after a gateway timeout

The browser can lose the HTTP response while BCI and MoneyFy finish successfully. The observed QA case returned a web gateway 504 at 01:07:03 UTC; the backend completed with HTTP 200 at 01:07:10 UTC and persisted the transaction as Pendiente. Its official PDF and buyer email were verified. A lost browser response must not trigger another issuance.

`GET /quoter/bci/proposal?quoterId=<owned quote>` requires the existing USER authentication, including the web cookie contract. The service checks ownership of the quote and attempt separately. It only reads MongoDB; it does not call BCI, submit, change reservations, write commissions or send email.

The response uses the ordinary `data` envelope and returns `quoterId`, `quoteStatus` and `state`:

- `NOT_SUBMITTED`: there is no persisted attempt for that quote context. This does not authorize an automatic retry.
- `PROCESSING`: SUBMITTING or FINALIZING without a matching completed local transaction.
- `READY`: FINALIZING, valid official PDF/payment URL, matching owner/quote and the exact persisted transaction. Includes `transactionId` and `bciProposal`.
- `REVIEW_REQUIRED`: uncertain/rejected attempt or mismatched ownership. Never includes the document.

The web checks this endpoint when opening payment review, after a submission error and when the user requests a status refresh. PROCESSING permits bounded polling of GET only. READY displays the original PDF/payment URL and restores the success screen after reload. UNKNOWN reservations remain blocked. The quote and transaction keep their actual financial status; this change does not approve a policy or payment.

Transport exceptions during issuance now log the quote ID, elapsed milliseconds and exception/cause class names. Messages, stack traces, credentials, request payloads and insurer response bodies are excluded. The BCI read timeout remains unchanged at 30 seconds; the read recovery does not claim to reconcile an UNKNOWN result remotely or eliminate upstream gateway timeouts.

Deploy backend before the compatible webapp. Tests use isolated repositories and local HTTP fixtures; they do not perform insurer issuance.
