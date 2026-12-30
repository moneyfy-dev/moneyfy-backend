# BCI: propuesta al generar la transaccion

Integracion publicada, basada en la guia de integracion BCI v1.2 suministrada por el usuario (paginas 5-9, 17-18 y 28-33). El PDF es una referencia privada local en el clon principal y no se incorpora a Git.

## Secuencia

1. Cotizar por BCI con RUT real de comprador, RUT real de propietario y edad informada del asegurado. Se conservan las alternativas recibidas en `users.quoters.bciQuoteContext`: producto, ID real del deducible, cuotas, importes UF, forma de pago, vigencia y datos de identidad. Este objeto es interno y no aparece en las respuestas JSON de usuario.
2. Seleccionar un plan mediante el endpoint existente. El backend contrasta los datos seleccionados con la evidencia de BCI antes de emitir; no convierte la descripcion de deducible en un ID ni confia en un producto arbitrario enviado por el cliente.
3. `PUT /quoter/generate/transaction`, con JWT ROLE_USER o sesion web existente, aplica el paso nuevo exclusivamente a `aseguradora4`. Obtiene un token fresco con `BCIAuthClient`, valida region/comuna con `POST GetRegion` y `POST GetComuna?IdRegion=...`, reserva el intento y consume `POST {bci.qa.base-url}/Emitir/Propuesta` con `Authorization: Bearer ...`.
4. Solo una respuesta con booleano `bool_Estado=true`, PDF Base64 con cabecera PDF y enlace HTTPS de BCI se acepta. Se persiste el resultado externo antes de modificar wallets. A continuacion se crean la transaccion y comisiones Pendiente, y se envia el correo despues del guardado.
5. La respuesta de MoneyFy conserva su envoltorio existente (`data.user` y `data.data`) e incluye `data.data.bciProposal` con `bool_Estado`, `str_Propuesta` y `str_LinkPago`. Un segundo llamado con transaccion existente devuelve el resultado guardado para el mismo usuario/cotizacion sin emitir nuevamente.

La propuesta no acredita pago ni emision de poliza. La consulta de poliza, el proceso de pago del cliente y la aprobacion administrativa siguen siendo etapas posteriores y no se ejecutan automaticamente en este cambio. FDI conserva el flujo anterior y no llama al cliente BCI de propuestas.

## Contrato del cliente MoneyFy

En el request existente de `/quoter/search/plan`, agregar solo para BCI:

```json
{
  "bciTariff": {
    "ownerRut": "<RUT real del asegurado, opcional si ya esta registrado>",
    "ownerAge": 42
  }
}
```

`ownerAge` es un ejemplo, nunca un valor por defecto. Se requiere la edad real (1..120). Se elimino el RUT/edad ficticios de la tarificacion. Si el comprador es propietario (`ownerRelationOption=0`), se usa su RUT. Si es distinto, se utiliza el propietario recuperado al buscar patente o `bciTariff.ownerRut`; si ambos existen deben coincidir. Las peticiones FDI no requieren `bciTariff`.

Para generar la transaccion BCI:

```json
{
  "quoterId": "<cotizacion propia en Recopilando>",
  "bciProposal": {
    "regionId": 13,
    "communeId": 103,
    "contractorAddress": "<direccion real del responsable de pago>",
    "insuredPhone": "<celular real del asegurado>",
    "insuredEmail": "<correo real del asegurado>"
  }
}
```

Los IDs de este ejemplo deben reemplazarse por los de los catalogos BCI; no son codigos INE ni indices del catalogo de MoneyFy. La direccion del contratante se solicita expresamente, sin asumir que es la de inspeccion. Si asegurado y contratante tienen el mismo RUT, se pueden omitir `insuredPhone` e `insuredEmail` y se utilizan los contactos del comprador. Si son distintos, se requieren contactos propios del asegurado. Nombre/apellidos del asegurado provienen del propietario del plan seleccionado; contratante y RUT/DV provienen del comprador. Patente, chasis, motor y color se obtienen del vehiculo guardado. Datos faltantes o longitudes fuera de la guia se rechazan sin truncar ni completar con datos del ejemplo.

Las cuotas y forma de pago se conservan de la tarifa. La tarificacion existente utiliza PAT (`2`) y 11 cuotas: el ejemplo recibido con contado (`3`) no sustituye esos valores. La guia limita contado a una cuota (error 27). Este cambio no agrega un selector de nuevas formas de pago a la tarificacion.

Para FDI se mantiene `{ "quoterId": "..." }`. Las colecciones dev/prod muestran las variables BCI necesarias; sustituirlas por datos autorizados y usar solo el cuerpo minimo para FDI.

## Configuracion

- `bci.qa.base-url`: misma base de autenticacion/tarificacion, sin concatenar nuevamente ApiCotizadores. Se conserva la URL y el puerto configurados por ambiente; no se cambia el servidor existente a partir del ejemplo de la guia.
- `bci.qa.user` / `bci.qa.password`: credenciales privadas existentes, no incluirlas en colecciones ni documentos.
- `bci.proposal.enabled=false`: requiere activacion explicita para usar la emision real.
- `bci.proposal.branch=G`: valor del ejemplo indicado por el usuario, configurable; confirmar la sucursal asignada por BCI antes de habilitar.
- `bci.proposal.connect-timeout-ms=5000` y `bci.proposal.read-timeout-ms=30000`.

Se reutiliza el formato de token/header del cliente BCI existente. La guia informa 20 minutos de vigencia pero no especifica el formato de respuesta de GenerarToken ni el header; por ello no se inventa otro mecanismo. Se solicita un token fresco para cada intento y no se reenvia una propuesta automaticamente ante 401, timeout u otro error.

## Persistencia y conciliacion

La coleccion nueva `bci_proposal_attempts` reserva mediante `insert` con `_id = str_NroCotizacion`, aprovechando el indice unico nativo de Mongo. Contiene usuario, cotizacion MoneyFy, ID de transaccion previsto, fecha, estado y respuesta aceptada; nunca tokens, claves ni el request completo.

- `SUBMITTING`: reserva persistida antes de invocar emision.
- `REJECTED`: BCI respondio explicitamente `bool_Estado=false`.
- `UNKNOWN`: fallo de transporte/HTTP, respuesta no interpretable o aceptacion incompleta.
- `FINALIZING`: propuesta completa aceptada y guardada; comprobar la existencia de la transaccion local para distinguir cierre normal de fallo financiero posterior.

El envio y reserva se ejecutan fuera de una eventual transaccion Mongo envolvente (`NOT_SUPPORTED`), para que un rollback local no borre la proteccion de reintento. Un indice unico local no ofrece idempotencia en el proveedor. La guia dice que en algunos casos se devuelve una propuesta previa, pero exige confirmar esa regla antes de tratarla como contractual.

Cualquier intento existente bloquea un nuevo envio para la misma cotizacion. Tampoco se permite recotizar/cambiar su plan por las rutas normales. Si hubo exito remoto y fallo local, o timeout, conservar el registro y conciliar con BCI y los saldos/transacciones antes de resolver manualmente. No borrar reservas ni reemitir automaticamente. No hay endpoint nuevo de desbloqueo o reparacion de saldos.

El flujo financiero historico usa `saveAll(users)` y `save(transaction)`; no se introduce una garantia de atomicidad multidocumento. Si falla entre esas escrituras, la reserva evita otro envio, pero sigue siendo necesaria la conciliacion financiera. Dos cotizaciones diferentes pueden seguir compitiendo por la escritura del mismo agregado de usuario: esa deuda previa no se resuelve aqui.

## Compatibilidad, pruebas y aceptacion

Cotizaciones historicas sin evidencia BCI requieren una nueva tarificacion; no se reconstruyen ni emiten automaticamente. Los frontends deben enviar `bciTariff` y `bciProposal` y mostrar el enlace/documento devueltos. No fueron modificados en este repositorio.

Pruebas locales: contrato POST/header/payload, catalogos, tipos estrictos, RUT/DV, telefono numerico, identidad y tarifa, fechas, deducible ID frente a UF, rechazo HTTP 200, ausencia de planes/error 98, timeout, concurrencia, persistencia fallida despues de aceptacion, lectura de resultado solo por propietario, serializacion Mongo/JSON, FDI y regresiones de seguridad/reportes. Mongo se prueba con conversion real y repositorios aislados; el indice atomico del servidor, red BCI y atomicidad financiera requieren aceptacion en un ambiente autorizado.

En la implementacion inicial del 2026-12-28 no se efectuaron emisiones, pagos, conexiones a Mongo real ni despliegues. Antes de habilitar, probar propuesta aceptada/rechazada, resultado desconocido, recuperacion de propuesta guardada y la entrega al cliente del enlace/PDF en QA autorizado.

Verificacion 2026-12-28: package exitoso con 106 casos, 105 aprobados y uno omitido (importacion FDI opt-in). Incluye dos casos historicos del mock conservado; no confundirlos con pruebas del endpoint real. CI incluye las regresiones del endpoint y de seguridad/reporting, sin ejecutar emision real ni el test de contexto que requiere configuracion local.

## Actualizacion 2026-12-29: datos guardados y QA1/QA2

Ver [bci-quote-details.md](bci-quote-details.md): GET/PUT /quoter/bci/details permite guardar datos parciales y conocer requisitos condicionales. search/plan reutiliza edad/RUT guardados para el mismo asegurado; generate/transaction reutiliza la propuesta guardada si no se incluye bciProposal. contractorPhone/contractorEmail opcionales completan contactos faltantes del comprador. Las tarifas conservan edad y sourceBaseUrl; tarifas historicas sin origen o de otro ambiente requieren nueva tarificacion. El perfil del corredor no guarda RUT, por lo que no se utiliza su fecha de nacimiento por inferencia. El mock previo permanece fuera de esta entrega. La activacion de emision sigue deshabilitada por defecto.

## Activacion QA1 autorizada 2026-12-29

Flujo habilitado en configuracion privada para QA1, con sucursal G proporcionada previamente. Los catalogos reales tienen resultado.regiones / resultado.comunas; cliente corregido y regresiones agregadas. El resultado local expone proposalEnabled/bciEnvironment y el request de generacion combina datos parciales con lo guardado. Ver contrato bci-quote-details.md. Ningun valor de ejemplo completa automaticamente una cotizacion real; no se seleccionan registros historicos para emitir. El ejemplo de configuracion sigue desactivado por defecto.
