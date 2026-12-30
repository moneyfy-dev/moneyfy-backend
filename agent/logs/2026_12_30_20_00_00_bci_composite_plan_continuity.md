# Preserve BCI product identity across the web completion flow

The live QA completion endpoint reported dataComplete=true and rejected the selected tariff because the web row key (product plus deductible UF) had been stored as the insurer product ID. The client then displayed a misleading generic request to quote again.

BciProposalService now accepts a composite legacy row key only when it exactly matches the product and deductible description in the server-owned tariff option. Product, deductible ID, installments, premiums, expiry, insurer environment, identities, reservation and uncertain-result protections remain enforced. No quote, transaction or historical attempt is rewritten. The companion web change preserves providerPlanId separately for future selections and offers explicitly confirmed address reuse using BCI catalog IDs.

Validation: selected Maven clean package suite160 tests,159 passed, one existing integration skip. Regression cases exercise raw/prefixed/composite keys including20UF, changed suffix/product/price rejection and no external calls from request validation. These tests do not establish live insurer acceptance or email delivery. User authorization to publish and test QA continues; new real issuance requires confirmed case contacts and no existing reservation.
