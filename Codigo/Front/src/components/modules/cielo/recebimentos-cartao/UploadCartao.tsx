"use client";

import { UploadCloud, X } from "lucide-react";
import { useRef, useState } from "react";
import Button from "@/components/ui/Button";
import { cieloService } from "@/services/cielo/cieloService";
import {
  type CieloAviso,
  type CieloCarga,
  CieloEnvioError,
  type CieloImportacaoResponse,
} from "@/types/cielo/cieloType";
import {
  atualizadoEm,
  diaMes,
  maiorData,
  menorData,
} from "@/utils/cielo/cieloFormat";
import CartaoBase from "./CartaoBase";

interface UploadCartaoProps {
  carga: CieloCarga | null;
  hoje: string | null;
  onAtualizado: () => void;
}

type Resultado =
  | { tipo: "sucesso"; resposta: CieloImportacaoResponse }
  | { tipo: "erro"; mensagem: string; erros: string[] };

function tamanho(bytes: number): string {
  return bytes < 1024 * 1024
    ? `${Math.max(1, Math.round(bytes / 1024))} KB`
    : `${(bytes / (1024 * 1024)).toFixed(1).replace(".", ",")} MB`;
}

function linhaDeEstado(carga: CieloCarga | null, hoje: string | null): string {
  if (!carga) {
    return "Nenhum arquivo enviado ainda.";
  }
  const inicio = menorData(carga.historicoInicio, carga.hojeData);
  const fim = maiorData(carga.historicoFim, carga.hojeData);
  const periodo =
    inicio && fim ? `Dados de ${diaMes(inicio)} a ${diaMes(fim)}` : "Dados";
  return `${periodo} · ${atualizadoEm(carga.atualizadoEm, hoje ?? "")}`;
}

export default function UploadCartao({
  carga,
  hoje,
  onAtualizado,
}: UploadCartaoProps) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [arquivos, setArquivos] = useState<File[]>([]);
  const [enviando, setEnviando] = useState(false);
  const [confirmar, setConfirmar] = useState<string | null>(null);
  const [resultado, setResultado] = useState<Resultado | null>(null);

  function escolher(e: React.ChangeEvent<HTMLInputElement>) {
    const novos = Array.from(e.target.files ?? []);
    setArquivos((atuais) => {
      const nomes = new Set(atuais.map((a) => `${a.name}:${a.size}`));
      return [
        ...atuais,
        ...novos.filter((n) => !nomes.has(`${n.name}:${n.size}`)),
      ];
    });
    setResultado(null);
    setConfirmar(null);
    e.target.value = "";
  }

  function remover(indice: number) {
    setArquivos((atuais) => atuais.filter((_, i) => i !== indice));
    setConfirmar(null);
  }

  async function enviar(confirmarSubstituicao: boolean) {
    setEnviando(true);
    setResultado(null);
    try {
      const resposta = await cieloService.importar(
        arquivos,
        confirmarSubstituicao,
      );
      if ("precisaConfirmar" in resposta) {
        setConfirmar(resposta.mensagem);
        return;
      }
      setConfirmar(null);
      setArquivos([]);
      setResultado({ tipo: "sucesso", resposta });
      onAtualizado();
    } catch (e) {
      setConfirmar(null);
      if (e instanceof CieloEnvioError) {
        setResultado({ tipo: "erro", mensagem: e.message, erros: e.erros });
      } else {
        setResultado({
          tipo: "erro",
          mensagem: "Algo deu errado e nada foi alterado. Tente de novo.",
          erros: [],
        });
      }
    } finally {
      setEnviando(false);
    }
  }

  return (
    <CartaoBase
      titulo={
        <>
          <UploadCloud className="w-5 h-5 text-green-700" aria-hidden="true" />
          Atualizar dados da Cielo
        </>
      }
      apoio="Envie o relatório do histórico e o de hoje. Os dados anteriores são substituídos."
    >
      <input
        ref={inputRef}
        type="file"
        accept=".csv,text/csv"
        multiple
        className="hidden"
        onChange={escolher}
        aria-label="Escolher arquivos CSV da Cielo"
      />
      <div className="flex flex-wrap items-center gap-3">
        <Button
          variant="outline"
          disabled={enviando}
          onClick={() => inputRef.current?.click()}
        >
          Escolher arquivos
        </Button>
        <Button
          disabled={arquivos.length === 0 || enviando}
          onClick={() => enviar(false)}
        >
          {enviando ? "Enviando..." : "Enviar e calcular"}
        </Button>
        {enviando && (
          <span
            className="inline-block w-5 h-5 border-2 border-green-600 border-t-transparent rounded-full animate-spin"
            role="status"
            aria-label="Enviando"
          />
        )}
      </div>

      {arquivos.length > 0 && (
        <ul className="mt-3 space-y-1">
          {arquivos.map((a, i) => (
            <li
              key={`${a.name}:${a.size}`}
              className="flex items-center justify-between gap-2 text-sm bg-gray-50 rounded px-3 py-1"
            >
              <span className="truncate">
                {a.name}{" "}
                <span className="text-gray-500">({tamanho(a.size)})</span>
              </span>
              <button
                type="button"
                onClick={() => remover(i)}
                disabled={enviando}
                className="text-gray-500 hover:text-red-600"
                aria-label={`Remover ${a.name}`}
              >
                <X className="w-4 h-4" aria-hidden="true" />
              </button>
            </li>
          ))}
        </ul>
      )}

      <p className="text-sm text-gray-600 mt-3">{linhaDeEstado(carga, hoje)}</p>

      {confirmar && (
        <div
          role="alert"
          className="mt-4 rounded-md border border-yellow-400 bg-yellow-50 p-3 text-sm text-yellow-900"
        >
          <p>{confirmar}</p>
          <div className="mt-3 flex gap-3">
            <Button
              variant="outline"
              size="sm"
              disabled={enviando}
              onClick={() => setConfirmar(null)}
            >
              Cancelar
            </Button>
            <Button size="sm" disabled={enviando} onClick={() => enviar(true)}>
              Continuar
            </Button>
          </div>
        </div>
      )}

      {resultado?.tipo === "erro" && (
        <div
          role="alert"
          className="mt-4 rounded-md border border-red-300 bg-red-50 p-3 text-sm text-red-800"
        >
          <p className="font-medium">
            Não foi possível atualizar. Nada foi alterado.
          </p>
          {resultado.erros.length > 0 ? (
            <ul className="list-disc ml-5 mt-1">
              {resultado.erros.map((erro) => (
                <li key={erro}>{erro}</li>
              ))}
            </ul>
          ) : (
            resultado.mensagem !==
              "Não foi possível atualizar. Nada foi alterado." && (
              <p className="mt-1">{resultado.mensagem}</p>
            )
          )}
        </div>
      )}

      {resultado?.tipo === "sucesso" && (
        <div
          role="status"
          className="mt-4 rounded-md border border-green-300 bg-green-50 p-3 text-sm text-green-900"
        >
          <p className="font-medium">Dados atualizados.</p>
          <p className="mt-1">
            {resultado.resposta.arquivos}{" "}
            {resultado.resposta.arquivos === 1 ? "arquivo" : "arquivos"} ·{" "}
            {resultado.resposta.vendasAprovadas} vendas aprovadas ·{" "}
            {resultado.resposta.vendasRecusadas} recusadas
            {resultado.resposta.periodoInicio && resultado.resposta.periodoFim
              ? ` · de ${diaMes(resultado.resposta.periodoInicio)} a ${diaMes(
                  resultado.resposta.periodoFim,
                )}`
              : ""}
          </p>
          <Avisos avisos={resultado.resposta.avisos} />
        </div>
      )}
    </CartaoBase>
  );
}

function Avisos({ avisos }: { avisos: CieloAviso[] }) {
  const visiveis = avisos.filter((a) => a.codigo !== "INFO");
  if (visiveis.length === 0) {
    return null;
  }
  return (
    <div className="mt-3 rounded-md border border-yellow-400 bg-yellow-50 p-3 text-yellow-900">
      {visiveis.map((a) => (
        <p key={`${a.codigo}:${a.mensagem}`}>{a.mensagem}</p>
      ))}
    </div>
  );
}
