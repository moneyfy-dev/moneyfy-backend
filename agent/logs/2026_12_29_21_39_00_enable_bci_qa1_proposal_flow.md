# Completar y activar emision de propuesta BCI QA1

Solicitud explicita: completar el flujo de emitir propuesta con los datos del endpoint de completitud, usar QA1 y desplegar. Autoriza habilitar el servicio para llamadas autenticadas; no selecciona ninguna cotizacion/persona para emitir por cuenta del usuario.

## Cambios

- Generacion combina bciProposal parcial con los datos guardados de la misma cotizacion; quoterId solo sigue siendo suficiente cuando esta completa.
- GET/PUT de detalles expone proposalEnabled y bciEnvironment; readyToSubmit exige activacion y datos/plan validos, ademas de mantener propiedad, estado y reservas.
- Se detecto mediante consulta real de QA1 que GetRegion/GetComuna devuelve resultado.regiones/resultado.comunas. Cliente corregido y probado; conserva compatibilidad con el formato plano anterior. El PDF v1.2 confirma respuesta de Emitir/Propuesta en la raiz con bool_Estado, str_Propuesta y str_LinkPago.
- Prueba HTTP integrada con clientes reales contra servidor local: datos guardados, tarificacion, catalogos, propuesta, PDF/enlace, comisiones Pendiente y segunda consulta sin reemision. Rechazo/503 no generan comisiones ni permiten reenvio automatico. Servicios financieros/Mongo/mail aislados.
- Configuracion privada mantiene URL y credenciales QA1, activa bci.proposal.enabled=true y sucursal G proporcionada previamente. No acredita asignacion comercial de sucursal por BCI. Ejemplo versionado sigue desactivado por defecto; otros proveedores/propiedades sin cambio.

## Evidencia

- Maven clean package: 133 casos, 132 aprobados, uno omitido (importacion FDI opt-in), WAR generado. Test general de contexto con propiedades privadas no ejecutado.
- QA1 real: autenticacion HTTP 200/formato JWT y catalogos de region/comuna aceptados, sin imprimir secretos. No se invoco emision externa.
- Mongo, solo agregados: 98 cotizaciones, cero con sourceBaseUrl QA1 y cero con bciCompletionData; cero intentos BCI y 36 transacciones. No reconstruir datos ni emitir sobre cotizaciones historicas.
- Respaldo WAR/config/Mongo: /root/moneyfy-backups/pre-bci-issuance-qa1-20261230T003758Z. Hashes y mongorestore --dryRun verificados; sin restauracion real.
- Despliegue/estado final se registra en memorias al verificar Actions y API. Una propuesta no es pago ni poliza. La prueba externa de una propuesta requiere nueva cotizacion propia completa y sesion real; no fue ejecutada con datos de ejemplo.
