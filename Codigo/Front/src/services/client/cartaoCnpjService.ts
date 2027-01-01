import {
  type CartaoCnpjResultado,
  type OcrWord,
  parseCartaoCnpj,
} from "@/utils/client/cartaoCnpjParser";

/** Tamanho máximo aceito: um Cartão CNPJ real tem ~100 KB. */
export const CARTAO_CNPJ_MAX_BYTES = 5 * 1024 * 1024;

/** Escala de renderização do PDF (72 dpi * 4 ≈ 288 dpi): abaixo disso o OCR erra dígitos. */
const RENDER_SCALE = 4;

/** Arquivos do OCR são servidos pelo próprio app (public/ocr): nada sai do navegador. */
const OCR_PATH = "/ocr";

export class CartaoCnpjArquivoInvalidoError extends Error {}

export function validarArquivoCartaoCnpj(file: File): void {
  const isPdf =
    file.type === "application/pdf" || file.name.toLowerCase().endsWith(".pdf");
  if (!isPdf) {
    throw new CartaoCnpjArquivoInvalidoError(
      "Formato não suportado. Envie o Cartão CNPJ em PDF.",
    );
  }
  if (file.size > CARTAO_CNPJ_MAX_BYTES) {
    throw new CartaoCnpjArquivoInvalidoError(
      "O arquivo é grande demais para ser um Cartão CNPJ (máximo de 5 MB).",
    );
  }
}

async function renderizarPrimeiraPagina(
  file: File,
): Promise<HTMLCanvasElement> {
  const pdfjs = await import("pdfjs-dist");
  pdfjs.GlobalWorkerOptions.workerSrc = `${OCR_PATH}/pdf.worker.min.mjs`;

  // pdf.js 6: `PDFDocumentProxy.destroy()` foi removido; quem libera o documento e o worker é a
  // loadingTask.
  const loadingTask = pdfjs.getDocument({ data: await file.arrayBuffer() });
  const pdf = await loadingTask.promise;
  try {
    const page = await pdf.getPage(1);
    const viewport = page.getViewport({ scale: RENDER_SCALE });
    const canvas = document.createElement("canvas");
    canvas.width = Math.ceil(viewport.width);
    canvas.height = Math.ceil(viewport.height);
    const canvasContext = canvas.getContext("2d");
    if (!canvasContext) throw new Error("Canvas indisponível");
    await page.render({ canvasContext, canvas, viewport }).promise;
    return canvas;
  } finally {
    await loadingTask.destroy();
  }
}

async function lerPalavras(canvas: HTMLCanvasElement): Promise<OcrWord[]> {
  const { createWorker } = await import("tesseract.js");
  // Modelo "eng": o "por" lê o "@" do e-mail como "GQ". Os rótulos acentuados são comparados
  // sem acento pelo parser.
  const worker = await createWorker("eng", 1, {
    workerPath: `${OCR_PATH}/worker.min.js`,
    corePath: OCR_PATH,
    langPath: OCR_PATH,
    gzip: true,
    workerBlobURL: false,
  });
  try {
    const { data } = await worker.recognize(canvas, {}, { blocks: true });
    return (data.blocks ?? []).flatMap((block) =>
      block.paragraphs.flatMap((paragraph) =>
        paragraph.lines.flatMap((line) =>
          line.words.map((word) => ({
            text: word.text,
            x0: word.bbox.x0,
            y0: word.bbox.y0,
            x1: word.bbox.x1,
            y1: word.bbox.y1,
            conf: word.confidence,
          })),
        ),
      ),
    );
  } finally {
    await worker.terminate();
  }
}

export const cartaoCnpjService = {
  /**
   * Lê o PDF inteiramente no navegador (renderiza a página e aplica OCR) e devolve os dados do
   * cadastro. O arquivo não é enviado ao servidor nem guardado em lugar nenhum.
   */
  async extrair(file: File): Promise<CartaoCnpjResultado> {
    validarArquivoCartaoCnpj(file);
    const canvas = await renderizarPrimeiraPagina(file);
    try {
      return parseCartaoCnpj(await lerPalavras(canvas));
    } finally {
      canvas.width = 0;
      canvas.height = 0;
    }
  },
};
