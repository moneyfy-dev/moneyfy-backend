# Completar datos BCI y preparar prueba QA1

Solicitud del usuario: crear endpoint para agregar datos faltantes de cotizacion BCI con obligatoriedad condicional, subir al repositorio y desplegar para probar. Autoriza publicar esta entrega; BCI QA1 seleccionado previamente, resto de integraciones sin cambio.

## Implementacion

- GET/PUT /quoter/bci/details, exclusivos ROLE_USER; sesion web conserva CSRF. GET devuelve requisitos, PUT acepta guardado parcial. Solo cotizaciones propias, abiertas y sin reserva de propuesta. FDI seleccionado se rechaza.
- RUT/edad del asegurado y datos de propuesta guardados internamente en bciCompletionData; null/omision conserva. Contactos del comprador se reutilizan cuando coincide identidad; para terceros se requieren contactos propios. Contactos del contratante pueden completarse si faltan en comprador.
- Domicilio del contratante explicito e IDs del catalogo BCI; no asumir direccion de inspeccion ni convertir IDs MoneyFy. Edad real sin valores ficticios; perfil actual del corredor sin RUT, por lo que no se infiere identidad para usar su nacimiento.
- Escritura posicional con propietario, estado y updatedDate esperados; 409 si cambio concurrente. No modifica wallets ni otras cotizaciones ni emite/correo al completar.
- Integra dependencias del endpoint de propuesta implementado localmente el 28, excluyendo mock anterior. Tarifa conserva edad/sourceBaseUrl; bloqueo de tarifa de otro ambiente o historica sin origen. Reutiliza datos guardados al tarificar/generar transaccion.
- Emision sigue desactivada por defecto; confirmar sucursal asignada y aceptacion externa antes de activarla. Persisten limites financieros multidocumento del flujo previo y conciliacion de resultados inciertos.
- Contrato docs/bci-quote-details.md y colecciones Postman dev/prod actualizados. No se modifico webapp; prueba inicial por API.

## Verificacion y operacion

- Suite aislada: 126 casos, 125 aprobados, uno omitido (importacion FDI opt-in); WAR generado. Incluye contrato HTTP, persistencia por converter, seguridad real/CSRF/roles, propiedad, parcialidad y concurrencia simulada. El test de contexto que requiere propiedades locales no se ejecuta.
- QA1 autenticacion desde servidor: HTTP 200 y formato JWT valido, sin imprimir token/credenciales. Credenciales QA1 obtenidas del respaldo privado que identifica esa URL. No se emitieron propuestas ni pagos.
- Respaldo previo: /root/moneyfy-backups/pre-bci-details-qa1-20261230T002124Z; WAR/configuracion/Mongo, hashes y mongorestore --dryRun aprobados. Sin restauracion real. WAR anterior SHA256 41136f1fe5c99475cbdfcdc975668ce4834a24538317e156e355b8933bd5f23c.
- Publicacion y comprobaciones finales se registran en memoria de continuidad despues de verificar Actions y servidor. No confundir validacion aislada con guardado autenticado real o emision externa.
