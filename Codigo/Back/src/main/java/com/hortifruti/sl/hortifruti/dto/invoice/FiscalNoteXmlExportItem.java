package com.hortifruti.sl.hortifruti.dto.invoice;

/**
 * Nota a incluir na exportação fiscal. {@code cancelled} e {@code annulment} decidem a subpasta:
 * canceladas vão para {@code canceladas/}; NF-e de entrada de anulação, para {@code anulacoes/}.
 */
public record FiscalNoteXmlExportItem(String ref, boolean cancelled, boolean annulment) {}
