"use client";

import { Camera } from "lucide-react";
import RoleGuard from "@/components/auth/RoleGuard";
import CapturaNotaCamera from "@/components/modules/purchase/CapturaNotaCamera";
import { capturaNotaService } from "@/services/purchase/capturaNotaService";

/**
 * Captura rápida pra quem já está logado normalmente no celular (sem passar pelo pareamento de
 * dispositivo em /acesso) — autentica por cookie, igual o resto do sistema. Cada foto enviada cai
 * na mesma fila em tempo real que aparece em Gerenciamento de Compras.
 */
export default function CapturarNotaPage() {
  return (
    <RoleGuard roles={["MANAGER", "EMPLOYEE"]}>
      <div className="page-container min-h-full">
        <div className="max-w-md mx-auto space-y-4">
          <div>
            <h1 className="page-title flex items-center gap-2">
              <Camera className="text-primary" size={26} />
              Capturar Nota
            </h1>
            <p className="text-gray-600 text-sm mt-1">
              Tire a foto da nota de compra (pode ter mais de uma nota na mesma
              foto) — cada uma cai separada na fila de{" "}
              <span className="font-medium">Gerenciamento de Compras</span> pra
              revisão em tempo real.
            </p>
          </div>

          <div className="bg-white rounded-lg shadow-sm p-6">
            <CapturaNotaCamera
              enviar={capturaNotaService.enviarFoto}
              mensagemSucesso="Foto enviada! Já aparece na fila de Gerenciamento de Compras."
            />
          </div>
        </div>
      </div>
    </RoleGuard>
  );
}
