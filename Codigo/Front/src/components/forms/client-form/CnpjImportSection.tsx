"use client";

import { FileUp, Loader2 } from "lucide-react";
import { type ChangeEvent, type DragEvent, useRef, useState } from "react";
import {
  CartaoCnpjArquivoInvalidoError,
  cartaoCnpjService,
} from "@/services/client/cartaoCnpjService";
import { CartaoCnpjNaoReconhecidoError } from "@/utils/client/cartaoCnpjParser";
import { logError } from "@/utils/common/logger";
import { showSuccess } from "@/utils/common/toastUtils";
import type { ClientFormData } from "./types";

interface CnpjImportSectionProps {
  onImport: (data: Partial<ClientFormData>) => void;
}

/**
 * Importa um Cartão CNPJ (PDF) só para preencher o formulário: o arquivo é lido no navegador e
 * descartado, nunca é enviado, guardado nem anexado ao cliente. Salvar continua sendo no botão
 * "Salvar Cliente".
 */
export default function CnpjImportSection({
  onImport,
}: CnpjImportSectionProps) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [isDragging, setIsDragging] = useState(false);
  const [isReading, setIsReading] = useState(false);
  const [error, setError] = useState("");
  const [warnings, setWarnings] = useState<string[]>([]);

  const importFile = async (file: File) => {
    setError("");
    setWarnings([]);
    setIsReading(true);
    try {
      const { dados, avisos } = await cartaoCnpjService.extrair(file);
      onImport(dados);
      setWarnings(avisos);
      showSuccess("Dados do Cartão CNPJ preenchidos. Confira antes de salvar.");
    } catch (err) {
      if (
        err instanceof CartaoCnpjArquivoInvalidoError ||
        err instanceof CartaoCnpjNaoReconhecidoError
      ) {
        setError(err.message);
      } else {
        logError("Erro ao ler Cartão CNPJ:", err);
        setError(
          "Não foi possível ler o documento. Verifique se o PDF não está protegido ou corrompido e tente novamente.",
        );
      }
    } finally {
      setIsReading(false);
    }
  };

  const handleChange = (e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    // Permite escolher o mesmo arquivo de novo depois de corrigir o problema.
    e.target.value = "";
    if (file) void importFile(file);
  };

  const handleDrop = (e: DragEvent) => {
    e.preventDefault();
    setIsDragging(false);
    const file = e.dataTransfer.files[0];
    if (file && !isReading) void importFile(file);
  };

  return (
    <section
      aria-label="Importar Cartão CNPJ"
      className={`border-2 border-dashed rounded-lg p-4 flex flex-col sm:flex-row sm:items-center gap-4 transition-colors ${
        isDragging ? "border-primary bg-primary-bg" : "border-gray-300"
      }`}
      onDragOver={(e) => {
        e.preventDefault();
        setIsDragging(true);
      }}
      onDragLeave={(e) => {
        e.preventDefault();
        setIsDragging(false);
      }}
      onDrop={handleDrop}
    >
      <div className="flex-1">
        <h2 className="text-lg font-medium text-primary">
          Importar Cartão CNPJ
        </h2>
        <p className="text-sm text-gray-600">
          Arraste o PDF do Cartão CNPJ aqui ou selecione o arquivo para
          preencher o cadastro automaticamente. O documento é lido no seu
          navegador e não é enviado nem salvo; você confere os dados antes de
          salvar.
        </p>
      </div>
      <button
        type="button"
        onClick={() => inputRef.current?.click()}
        disabled={isReading}
        className="btn-outline inline-flex items-center justify-center gap-2 whitespace-nowrap disabled:opacity-50"
      >
        {isReading ? (
          <>
            <Loader2 size={18} className="animate-spin" />
            Lendo documento...
          </>
        ) : (
          <>
            <FileUp size={18} />
            Importar Cartão CNPJ
          </>
        )}
      </button>
      <input
        ref={inputRef}
        type="file"
        accept="application/pdf,.pdf"
        className="hidden"
        aria-label="Arquivo do Cartão CNPJ"
        onChange={handleChange}
      />
      <div className="sm:basis-full empty:hidden" aria-live="polite">
        {error && (
          <p role="alert" className="text-red-600 text-sm">
            {error}
          </p>
        )}
        {warnings.length > 0 && (
          <ul className="text-amber-700 text-sm list-disc pl-5">
            {warnings.map((warning) => (
              <li key={warning}>{warning}</li>
            ))}
          </ul>
        )}
      </div>
    </section>
  );
}
