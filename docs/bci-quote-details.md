# Completar datos de cotizacion BCI

## Endpoints

- `GET /quoter/bci/details?quoterId=<id>` consulta campos y pendientes de una cotizacion propia.
- `PUT /quoter/bci/details` guarda datos parciales. JWT ROLE_USER o sesion web/CSRF existentes; ADMIN no tiene acceso a este contrato de usuario.

```json
{
  "quoterId": "<id propio>",
  "bciTariff": { "ownerAge": 42 },
  "bciProposal": {
    "regionId": 13,
    "communeId": 103,
    "contractorAddress": "<domicilio real del contratante>"
  }
}
```

Edad e IDs son ilustrativos: usar edad real y catalogos BCI. Se puede llamar antes de tarificar (despues de buscar vehiculo), durante Cotizando o despues de seleccionar plan en Recopilando. Un cuerpo con solo quoterId consulta/guarda sin completar faltantes. Campos omitidos/null conservan valores; cadenas vacias, formatos invalidos y edades fuera de 1..120 se rechazan (428), sin escrituras.

## Obligatoriedad condicional

| Campo | Regla |
|---|---|
| bciTariff.ownerRut | Se reutiliza propietario guardado; si comprador es propietario, su RUT. Solicitar solo si no existe. Nunca aceptar otro RUT contradictorio. |
| bciTariff.ownerAge | Edad real al tarificar, obligatoria si no esta guardada o en la evidencia de tarifa. No inferirla del corredor: el perfil actual no guarda RUT que permita certificar esa identidad. |
| bciProposal.regionId / communeId | IDs BCI obligatorios; no convertir automaticamente IDs MoneyFy. La pertenencia al catalogo se valida contra BCI al emitir, no durante el guardado local. |
| bciProposal.contractorAddress | Domicilio real obligatorio; no reutilizar direccion de inspeccion sin confirmacion. |
| bciProposal.insuredPhone / insuredEmail | Obligatorios para asegurado distinto del comprador. Si son la misma persona, reutiliza contactos validos del comprador/contratante. |
| bciProposal.contractorPhone / contractorEmail | Opcionales si los contactos guardados del comprador son validos; obligatorios si faltan o son invalidos. Permiten completarlos para esta propuesta sin modificar el perfil. |

Los nombres, apellidos y datos del vehiculo se recuperan de los pasos anteriores y se validan al preparar la propuesta. Si son incompletos, pendingSteps informa el bloqueo; deben corregirse en su flujo de origen. No se inventan ni truncan datos.

## Respuesta y pasos siguientes

El envoltorio GeneralResponse contiene data con quoterId, saved (solo los datos BCI de esa cotizacion), fields (requiresInput y regla), missingRequiredFields, dataComplete, pendingSteps, readyToSubmit y editable.

- PUT devuelve 200 aun si quedan campos pendientes: es guardado parcial, no emision.
- dataComplete solo indica que estan los datos de este formulario. readyToSubmit indica preparacion **local** valida, no aprobacion BCI, pago ni poliza. Catalogos, credenciales y activacion se comprueban al emitir.
- Sin evidencia BCI: SEARCH_BCI_PLAN_REQUIRED. Sin plan en Recopilando: SELECT_BCI_PLAN_REQUIRED. Tarifas vencidas, de otro ambiente o antecedentes anteriores incompletos impiden preparar la propuesta.
- Luego de guardar edad/RUT, POST /quoter/search/plan reutiliza bciCompletionData si el request no trae bciTariff. Despues de seleccionar plan, PUT /quoter/generate/transaction acepta solo quoterId y reutiliza bciProposal guardado. El cuerpo bciProposal anterior sigue disponible como alternativa completa.
- La edad/identidad utilizada en una tarifa no se cambia desde este endpoint; volver a tarificar si es necesario. No reutilizar datos de otra persona cuando cambie comprador/asegurado.
- 404: cotizacion ausente o ajena; 423: estado final/propuesta reservada; 428: datos invalidos o aseguradora distinta; 409: cotizacion modificada concurrentemente, consultar y reintentar el guardado.

## Persistencia, ambiente y limites

bciCompletionData se guarda internamente en users.quoters y se oculta de los JSON generales del usuario. El endpoint solo modifica ese objeto y updatedDate mediante update posicional con propietario/estado/fecha esperados; no guarda el agregado completo, cambia wallets, envia correo ni llama a emision. Preserva otras cotizaciones/cuentas/saldos. Las rutas historicas que guardan usuarios completos conservan su deuda de concurrencia.

QA1 = https://apigw.qa.bciseguros.cl/ApiCotizadores; QA2 = https://apigwp.bciseguros.cl/ApiCotizadores. Solo BCI cambia; cada uno con su par de credenciales privado. La evidencia de tarifa incluye sourceBaseUrl y edad real. Cotizaciones historicas sin origen o de otro destino deben recotizarse antes de emitir.

La emision conserva bci.proposal.enabled=false por defecto. Publicar este endpoint no ejecuta propuestas ni activa por si solo la emision. Confirmar sucursal BCI asignada y completar aceptacion real antes de habilitar. La propuesta aceptada no equivale a pago/poliza; resultados inciertos siguen bloqueados para conciliacion.

## Validacion

Suites aisladas de contrato HTTP BCI, persistencia Mongo (converter), datos condicionales/propiedad/concurrencia, consumo de datos guardados, seguridad real USER/ADMIN/anonimo y CSRF, CORS, recorder y comisiones. Mongo del servidor y emision externa no se ejercitan con fixtures. Consultar el log de entrega para resultado de build y despliegue.

## Activacion QA1 y cierre del flujo (2026-12-29)

El usuario autorizo completar y activar la emision en QA1. La configuracion privada del despliegue establece bci.proposal.enabled=true y sucursal G (valor proporcionado previamente), manteniendo URL/credenciales QA1. El ejemplo de propiedades conserva false para otros ambientes. La asignacion comercial de sucursal por BCI no se acredita mediante esta configuracion.

La respuesta de GET/PUT agrega proposalEnabled y bciEnvironment. readyToSubmit exige emision habilitada ademas de datos/plan localmente validos; BCI_PROPOSAL_DISABLED aparece si esta desactivada. El control externo de catalogos se realiza antes de reservar/enviar la propuesta. QA1 devuelve regiones/comunas dentro de resultado, formato comprobado con llamadas reales sin emision.

Una vez readyToSubmit=true, llamar PUT /quoter/generate/transaction con {"quoterId":"<propia>"}. Se combinan datos guardados y cualquier bciProposal parcial del request; los valores suministrados se vuelven a validar antes del envio. La respuesta contiene data.data.bciProposal con bool_Estado, str_Propuesta (PDF Base64) y str_LinkPago. Solo despues de aceptar y persistir ese resultado se generan transaccion/comisiones Pendiente. Un segundo llamado devuelve el resultado guardado si la transaccion ya existe; resultados rechazados/inciertos no se reemiten automaticamente.

Prueba HTTP local integrada: completar datos, tarificar con clientes BCI reales contra servidor de prueba, emitir/validar PDF y enlace, crear Pendiente y recuperar respuesta sin reemision. Incluye rechazo/503 sin comisiones. Esto no acredita una propuesta emitida externamente. En la lectura Mongo previa a esta entrega no habia cotizaciones nuevas QA1 ni bciCompletionData guardado: el lote historico no se usa para emitir por inferencia.
