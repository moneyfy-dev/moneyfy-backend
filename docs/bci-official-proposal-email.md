# BCI official proposal email

BCI proposal submission accepts the QA1 response envelope: outer bool_Estado is authoritative, while resultado contains str_Propuesta and str_LinkPago. Flat responses remain compatible. A malformed or rejected response cannot be completed by mixing fields from another level. Existing PDF/base64 and HTTPS BCI-host validation still applies.

For new successful BCI transactions, MoneyFy stores the remote response before creating the pending transaction. After local persistence, the buyer email attaches the exact decoded BCI PDF as propuesta-oficial-bci.pdf (application/pdf) and uses the exact BCI payment URL in the existing purchaser template. PDF bytes are not regenerated or downloaded again. HTML fallback to plain text retains both the attachment and the official link. The broker notification and other insurers retain their existing email behavior.

Quote, transaction and commissions remain Pendiente; neither the PDF nor the email confirms payment or an approved policy. SMTP failure does not alter that state or trigger another BCI call. A repeated transaction request returns its existing result without sending another proposal/email. Existing UNKNOWN reservations remain blocked and require reconciliation; this release does not migrate or reissue historical cases.

Validation includes MIME serialization with byte-for-byte PDF comparison, real Thymeleaf HTML with the full URL including query parameters, plain-text fallback, SMTP failure, invalid responses, non-BCI isolation, QA1-envelope integration to Pendiente and duplicate prevention. Synthetic fixtures contain no customer data. An additional offline replay of the private captured QA1 response verifies the real PDF and URL using a local HTTP stub and mocked SMTP; private fixtures and .eml/.html previews remain outside Git. No BCI proposal is emitted by these tests and no real email is sent.

Publication uses the existing backend QA workflow after the local suite, with a private WAR/config/Mongo backup and public health verification. QA1 credentials and activation settings are preserved.

Local validation: 145 selected tests, 144 passed and one existing skip; WAR built. Private captured-response replay: one additional passing test with unchanged real PDF bytes and official URL. No external issuance or SMTP delivery.
