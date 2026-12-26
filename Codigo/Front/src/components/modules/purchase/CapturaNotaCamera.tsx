"use client";

import { Camera, ImageUp } from "lucide-react";
import { useCallback, useEffect, useId, useRef, useState } from "react";
import { showError, showSuccess } from "@/utils/common/toastUtils";

interface CapturaNotaCameraProps {
  /** Envia o arquivo pro backend — lança erro em caso de falha (mensagem já tratada). */
  enviar: (file: File) => Promise<void>;
  mensagemSucesso: string;
}

/**
 * Câmera + preview + envio de foto de nota, compartilhado entre a captura autenticada por cookie
 * (`/comercio/capturar-nota`, usuário logado normalmente) e a captura por dispositivo vinculado
 * (`/dispositivo/vincular`, token no localStorage) — só muda quem chama e como autentica o upload.
 * O botão usa um `<label>` ligado a um input escondido porque o texto do botão nativo de um
 * `<input type="file">` é controlado pelo navegador (ex.: "Escolher arquivo") e não dá pra
 * customizar.
 */
export default function CapturaNotaCamera({
  enviar,
  mensagemSucesso,
}: CapturaNotaCameraProps) {
  const cameraInputId = useId();
  const galeriaInputId = useId();
  const [file, setFile] = useState<File | null>(null);
  const [previewUrl, setPreviewUrl] = useState<string | null>(null);
  const [enviando, setEnviando] = useState(false);

  const previewUrlRef = useRef<string | null>(null);

  const selecionarArquivo = useCallback((selected: File | null) => {
    if (previewUrlRef.current) URL.revokeObjectURL(previewUrlRef.current);
    const url = selected ? URL.createObjectURL(selected) : null;
    previewUrlRef.current = url;
    setFile(selected);
    setPreviewUrl(url);
  }, []);

  const handleFileChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    selecionarArquivo(e.target.files?.[0] ?? null);
  };

  /** Trata colagem (Ctrl+V ou menu de contexto): aceita só imagem, senão avisa o usuário. */
  const handlePaste = useCallback(
    (e: ClipboardEvent | React.ClipboardEvent) => {
      const items = Array.from(e.clipboardData?.items ?? []);
      if (items.length === 0) return;
      const imagem = items
        .find((item) => item.kind === "file" && item.type.startsWith("image/"))
        ?.getAsFile();
      e.preventDefault();
      if (!imagem) {
        showError("O conteúdo copiado não é uma imagem.");
        return;
      }
      const ext = imagem.type.split("/")[1] || "png";
      selecionarArquivo(
        imagem.name
          ? imagem
          : new File([imagem], `nota-colada.${ext}`, { type: imagem.type }),
      );
    },
    [selecionarArquivo],
  );

  useEffect(() => {
    document.addEventListener("paste", handlePaste);
    return () => document.removeEventListener("paste", handlePaste);
  }, [handlePaste]);

  const limparSelecao = () => selecionarArquivo(null);

  const handleEnviar = async () => {
    if (!file) return;
    setEnviando(true);
    try {
      await enviar(file);
      showSuccess(mensagemSucesso);
      limparSelecao();
    } catch (error) {
      showError(
        error instanceof Error ? error.message : "Falha ao enviar a foto.",
      );
    } finally {
      setEnviando(false);
    }
  };

  return (
    <div className="space-y-4">
      <input
        id={cameraInputId}
        type="file"
        accept="image/*"
        capture="environment"
        onChange={handleFileChange}
        className="hidden"
      />

      <input
        id={galeriaInputId}
        type="file"
        accept="image/*"
        onChange={handleFileChange}
        className="hidden"
      />

      {previewUrl && (
        // biome-ignore lint: preview da foto selecionada, não é asset do next/image
        <img
          src={previewUrl}
          alt="Preview da nota"
          className="max-h-64 mx-auto rounded-lg border border-gray-200"
        />
      )}

      <p className="text-xs text-gray-500 text-center">
        Dá pra fotografar várias notas juntas na mesma foto (ex.: várias
        notinhas lado a lado na mesa) — cada uma cai como um item separado na
        fila de revisão. Só capriche na legibilidade e evite sobrepor as notas.
      </p>

      <div className="grid grid-cols-2 gap-3">
        <label
          htmlFor={cameraInputId}
          className="flex items-center justify-center gap-2 w-full py-3 rounded-lg bg-white border-2 border-green-600 text-green-700 font-semibold hover:bg-green-50 transition-colors cursor-pointer"
        >
          <Camera className="w-5 h-5" />
          Tirar foto
        </label>

        <label
          htmlFor={galeriaInputId}
          className="flex items-center justify-center gap-2 w-full py-3 rounded-lg bg-white border-2 border-green-600 text-green-700 font-semibold hover:bg-green-50 transition-colors cursor-pointer"
        >
          <ImageUp className="w-5 h-5" />
          Anexar foto
        </label>
      </div>

      <button
        type="button"
        disabled={!file || enviando}
        onClick={handleEnviar}
        className="w-full py-3 rounded-lg bg-[var(--primary)] text-white font-semibold hover:bg-[var(--primary-dark)] transition-colors disabled:bg-gray-300 disabled:cursor-not-allowed"
      >
        {enviando ? "Enviando..." : "Enviar foto"}
      </button>
    </div>
  );
}
