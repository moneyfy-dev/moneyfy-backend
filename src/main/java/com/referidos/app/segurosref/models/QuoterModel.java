package com.referidos.app.segurosref.models;

import java.time.LocalDateTime;

import org.bson.types.ObjectId;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class QuoterModel {

    private ObjectId quoterId;
    private String quoterStatus;
    private QuoterOwnerModel quoterOwnerData;
    private QuoterCarModel quoterCarData;
    private QuoterPurchaserModel quoterPurchaserData;
    private QuoterPlanModel quoterPlanData;
    private QuoterAddressModel quoterAddressData;
    private QuoterPaymentModel quoterPayment;
    private LocalDateTime createdDate;
    private LocalDateTime updatedDate;

    @com.fasterxml.jackson.annotation.JsonIgnore
    private com.referidos.app.segurosref.integrations.bci.dtos.BciQuoteContext bciQuoteContext;

    @com.fasterxml.jackson.annotation.JsonIgnore
    private BciCompletionData bciCompletionData;

    // Getter personalizado, para obtener el id sin la estructura de objeto.
    public String getQuoterId() {
        return quoterId.toString();
    }

}
