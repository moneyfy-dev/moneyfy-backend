# Official BCI proposal PDF and payment link

The live QA1 response wraps the official document and payment URL inside resultado. Read that envelope while preserving strict business acceptance and compatibility with flat responses.

New BCI buyer emails attach the unchanged insurer PDF and render the official payment link. A plain-text fallback retains both. Other insurers and the broker tracking notification keep their existing behavior. The transaction, quote and commissions remain Pendiente, with no approval/payment action. UNKNOWN historical reservations are not modified or reissued.

Tests exercise MIME bytes, Thymeleaf HTML, fallback, delivery failures, provider isolation, the QA1 envelope, pending state and duplicate protection. A separate private offline replay also checks the actual captured document without contacting BCI or sending SMTP mail. QA deployment is authorized by the user's request; credentials and the selected QA1 environment are preserved.

Local validation: 145 selected tests, 144 passed and one existing skip; WAR built. Private captured-response replay: one additional passing test with unchanged real PDF bytes and official URL. No external issuance or SMTP delivery.
