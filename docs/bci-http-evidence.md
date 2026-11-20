# Captura temporal y sanitizada BCI

Captura opt-in para una prueba autorizada. No modifica payloads, respuestas
de negocio, autenticacion o estados de la cotizacion.

Se requieren simultaneamente:

- MONEYFY_BCI_EVIDENCE_ENABLED=true.
- MONEYFY_BCI_EVIDENCE_RUN_ID con identificador alfanumerico/guiones.
- MONEYFY_BCI_EVIDENCE_ALLOWED_EMAIL igual al usuario autenticado ROLE_USER.
- Cabecera X-Moneyfy-Diagnostic-Run igual al run configurado.
- MONEYFY_BCI_EVIDENCE_DIRECTORY: directorio privado precreado para Tomcat.
- Archivo marcador ENABLED presente en ese directorio.

Solo se capturan GenerarToken, DatosVehiculo y Tarificar desde los clientes
BCI. Otras cuentas, peticiones anonimas, otros runs y otros proveedores no
se capturan. Sin habilitacion se usa RestTemplate original, sin buffering.

La redaccion precede a cualquier escritura: todos los valores del request
GenerarToken se omiten y su respuesta completa se sustituye por un marcador.
Se omiten campos de tokens/password/clave/secret/cookies y valores con formato
JWT. Solo se conservan encabezados Content-Type/Accept/Content-Length y un
marcador Authorization omitido; no se guardan headers de cookies ni claves.
Cuerpos no JSON se omiten por seguridad. No hay fallback de payload a logs.

Los cuerpos JSON de negocio se conservan completos, salvo redaccion explicita
de secretos. Pueden contener datos personales/vehiculares de la prueba:
proteger tanto los archivos como el informe derivado.

Cada JSON registra inicio UTC, metodo, URL segura, status, cuerpos y elapsedMs.
El tiempo se mide en el servidor desde el envio HTTP hasta leer todo el cuerpo
de respuesta; incluye red, TLS y procesamiento remoto, no equivale al tiempo
interno de BCI. Excluye redaccion y escritura de la evidencia. Se preserva el
cuerpo original para el parser de negocio usando buffering solo en el run.

Crear archivos con CREATE_NEW y permisos POSIX 0600 en Linux. Un error de
almacenamiento no altera la respuesta de cotizacion. Retirar ENABLED detiene
la captura inmediatamente, sin reinicio. Al finalizar tambien quitar/desactivar
las variables persistidas para el siguiente arranque y proteger los archivos.

El prototipo BCI previo de confirmacion de transaccion no forma parte de este
cambio: no hay emision de propuesta/poliza ni cambio de comisiones.
