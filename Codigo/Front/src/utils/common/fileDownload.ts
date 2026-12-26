import { InvalidResponseError } from "@/utils/common/httpError";

/**
 * Download e impressão de arquivos gerados pelo backend (PDF, XML, Excel, ZIP, CSV).
 *
 * Só as responsabilidades COMUNS ficam aqui: validar o conteúdo, nomear o arquivo, criar e revogar
 * a Object URL. Quem decide NOME e FORMATO de cada documento (DANFE, XML fiscal, boleto…) continua
 * sendo o chamador; o conteúdo do arquivo nunca é alterado.
 */

export const MIME_TYPES = {
  pdf: "application/pdf",
  xml: "application/xml",
  csv: "text/csv",
  zip: "application/zip",
  xlsx: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
} as const;

/**
 * Tempo até revogar a Object URL de um download. Revogar logo após o `click()` pode cancelar o
 * download de arquivos grandes em alguns navegadores (a leitura do blob começa de forma
 * assíncrona); o atraso libera a memória sem esse risco.
 */
export const OBJECT_URL_REVOKE_DELAY_MS = 30_000;

const FALLBACK_FILENAME = "arquivo";

/** Remove separadores de caminho e caracteres inválidos em nomes de arquivo (`/ \ : * ? " < > |`). */
export function sanitizeFilename(name: string): string {
  const cleaned = name
    // biome-ignore lint/suspicious/noControlCharactersInRegex: remove caracteres de controle de nomes de arquivo
    .replace(/[\\/:*?"<>|\u0000-\u001f]/g, "_")
    .replace(/\s+/g, " ")
    .trim();
  return cleaned && cleaned !== "." && cleaned !== ".."
    ? cleaned
    : FALLBACK_FILENAME;
}

/**
 * Dispara o download de `blob` como `filename`.
 * - Blob vazio -> `InvalidResponseError` (baixar 0 bytes como se fosse o documento engana o usuário).
 * - `mimeType` informado e diferente do `blob.type` -> reempacota SEM alterar os bytes.
 * - A Object URL é sempre revogada (após `OBJECT_URL_REVOKE_DELAY_MS`), inclusive se o clique falhar.
 */
export function downloadBlob(
  blob: Blob,
  filename: string,
  options: { mimeType?: string } = {},
): void {
  if (!blob || blob.size === 0) {
    throw new InvalidResponseError("O arquivo recebido está vazio.");
  }

  const content =
    options.mimeType && blob.type !== options.mimeType
      ? new Blob([blob], { type: options.mimeType })
      : blob;

  const url = URL.createObjectURL(content);
  const link = document.createElement("a");
  try {
    link.href = url;
    link.download = sanitizeFilename(filename);
    document.body.appendChild(link);
    link.click();
  } finally {
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), OBJECT_URL_REVOKE_DELAY_MS);
  }
}

/**
 * Abre `url` (Object URL de um PDF) em outra aba e chama a impressão quando carregar. Devolve
 * `false` se o navegador bloqueou o pop-up — o chamador deve avisar o usuário.
 */
export function printInNewWindow(url: string): boolean {
  const printWindow = window.open(url, "_blank");
  if (!printWindow) return false;
  printWindow.onload = () => {
    printWindow.print();
  };
  return true;
}
