# Catalogos BCI para completar propuesta desde webapp

Solicitud del usuario: publicar la vista Solo un paso mas entre seleccion de plan y emision en moneyfy-webapp. Dependencia necesaria: catalogos BCI autenticados sin exponer credenciales al navegador.

GET /quoter/bci/regions y /quoter/bci/communes?regionId proyectan solo id/name desde la configuracion BCI activa. ROLE_USER, region validada, errores sanitizados; no emiten ni modifican cotizaciones/comisiones. QA1/QA2 siguen seleccionados en configuracion privada, sin cambios en esta entrega.

Validacion: 137 casos, 136 aprobados y uno omitido, WAR generado. Incluye proyeccion del catalogo y permisos USER/ADMIN/anonimo. No se ejecutaron emisiones ni se altero el intento UNKNOWN de la prueba real anterior. Publicacion se registra en memoria tras verificar Actions.
