# Captura temporal BCI para informe de flujo hasta Pendiente

El usuario autoriza instrumentacion y despliegue temporales para capturar los
requests/responses externos reales y sus tiempos en una sola prueba BCI.

- Captura limitada por configuracion, usuario autenticado ROLE_USER, run en
  cabecera y archivo marcador ENABLED. Deshabilitada por defecto.
- Redaccion de credenciales/tokens antes de persistir; archivos privados.
- Duracion HTTP desde el servidor hasta cuerpo completo, separada del tiempo
  MoneyFy medido por el cliente. No altera JSON de negocio.
- Retirar marcador desactiva inmediatamente; variables persistidas se limpian
  despues de la prueba. El codigo de captura queda inerte por defecto.
- No incluye el prototipo BCI pausado ni emision de propuesta/poliza.
- Ver docs/bci-http-evidence.md para limites y operaciones de seguridad.
