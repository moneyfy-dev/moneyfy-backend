# BCI endpoint configuration

The configured gateway is `https://apigwp.bciseguros.cl`.
Existing clients append `/GenerarToken`, `/DatosVehiculo`, and `/Tarificar`
to `bci.qa.base-url`, which must therefore include `/ApiCotizadores`.

The legacy property names `bci.qa.base-url`, `bci.qa.user`, and
`bci.qa.password` are retained for compatibility. Their names do not establish
that the remote gateway is a QA environment.

Set all three values in the private external `own-env.properties` on the
target server. Never commit real credentials. Back up the WAR and external
configuration before deployment. The master deployment packages the code;
private credentials remain server-side and require an application restart.

Validate with authentication, an authorized vehicle lookup, and tariff search.
Do not issue policies, approve transactions, or process payments as part of
this connection test. Keep tokens and credentials out of test evidence.
