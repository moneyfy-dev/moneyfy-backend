# Complete profiles and insurer isolation

Implemented mandatory structured registered-user profiles, strict 19-89 completed-year age checks and FID Territory catalog validation. Added profile persistence tests, API authorization tests and independent provider failures. Contract, validation and coordinated deployment constraints: docs/profile-and-provider-quotes.md.

The user's request authorizes committing, publishing and QA deployment. Backend work remains on eliu. Public deployment must wait for compatible web activation because the old editor cannot supply the new required fields. BCI QA1 and existing proposal/payment/Pendiente behavior are preserved. No new insurer proposal has been emitted by these tests.
