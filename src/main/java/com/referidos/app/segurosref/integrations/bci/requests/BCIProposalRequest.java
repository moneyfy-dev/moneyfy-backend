package com.referidos.app.segurosref.integrations.bci.requests;

/** Wire contract from BCI integration guide v1.2. Never log this payload. */
public record BCIProposalRequest(
        String str_NroCotizacion, Integer int_codigo_Producto,
        Integer int_IdDeducibleSeleccionado, Integer int_CantidadCuotas,
        Integer int_IdFormaPago, String sucursalAs400,
        Insured asegurado, Contractor contratante, Vehicle vehiculo) {
    public record Insured(String str_Nombre, String str_Apellidos, Integer int_Celular, String str_Correo) { }
    public record Contractor(String str_Nombre, String str_Apellidos, Integer int_Celular,
            String str_Correo, Integer int_Rut, String str_Dv, Integer int_ComunaID, String str_Direccion) { }
    public record Vehicle(String str_Patente, String str_NumeroChasis, String str_NumeroMotor, String str_Color) { }
}
