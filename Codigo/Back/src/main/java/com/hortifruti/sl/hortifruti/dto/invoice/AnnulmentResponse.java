package com.hortifruti.sl.hortifruti.dto.invoice;

import com.hortifruti.sl.hortifruti.model.invoice.AnnulmentStatus;
import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteAnnulment;

public record AnnulmentResponse(
    String annulmentRef,
    String originalRef,
    String originalNumber,
    String originalAccessKey,
    AnnulmentStatus status,
    String annulmentNumber,
    String annulmentAccessKey,
    String sefazStatus,
    String sefazMessage) {

  public static AnnulmentResponse from(FiscalNoteAnnulment a) {
    return new AnnulmentResponse(
        a.getAnnulmentRef(),
        a.getOriginalRef(),
        a.getOriginalNumber(),
        a.getOriginalAccessKey(),
        a.getStatus(),
        a.getAnnulmentNumber(),
        a.getAnnulmentAccessKey(),
        a.getSefazStatus(),
        a.getSefazMessage());
  }
}
