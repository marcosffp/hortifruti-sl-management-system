export interface InvoiceResponse {
  ref: string;
  status: string;
}

/**
 * Resposta do cancelamento de NF-e. `status` é `"CANCELADO"` quando a Focus NFe/SEFAZ já
 * confirmou o cancelamento na hora, ou `"PROCESSANDO"` quando foi aceito mas ainda depende de
 * confirmação assíncrona da SEFAZ — nesse caso a nota ainda não está de fato cancelada.
 */
export interface InvoiceCancelResponse {
  ref: string;
  status: "CANCELADO" | "PROCESSANDO";
  message: string;
}

export interface InvoiceResponseGet {
  name: string;
  totalValue: number;
  status: string;
  date: string;
  number: string;
  reference: string;
}

export interface InvoiceWithBilletResponse {
  invoiceRef: string;
  invoiceNumber: string;
  billetNumber: string;
  danfeBase64: string;
  xmlBase64: string;
  billetBase64: string;
}

export interface InvoiceWithBilletResult {
  invoiceRef: string;
  invoiceNumber: string;
  billetNumber: string;
  danfeBlob: Blob;
  xmlBlob: Blob;
  billetBlob: Blob;
}

export interface OpenInvoiceResponse {
  combinedScoreId: number;
  clientId: number;
  clientName: string;
  totalValue: number;
  confirmedAt: string | null;
  dueDate: string | null;
  invoiceRef: string | null;
}

/**
 * NF-e de ENTRADA emitida para anular os efeitos de uma NF-e de venda emitida com destinatário
 * incorreto. `PROCESSING` = aguardando a Sefaz; `REJECTED` libera uma nova tentativa para a mesma
 * nota original.
 */
export type AnnulmentStatus =
  | "PROCESSING"
  | "AUTHORIZED"
  | "REJECTED"
  | "CANCELLED";

export interface AnnulmentResponse {
  annulmentRef: string;
  originalRef: string;
  originalNumber: string;
  originalAccessKey: string;
  status: AnnulmentStatus;
  annulmentNumber: string | null;
  annulmentAccessKey: string | null;
  sefazStatus: string | null;
  sefazMessage: string | null;
}
