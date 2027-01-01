"use client";

import { Save } from "lucide-react";
import BackLink from "@/components/ui/BackLink";
import Button from "@/components/ui/Button";
import ButtonLink from "@/components/ui/ButtonLink";
import AdditionalInfoSection from "./client-form/AdditionalInfoSection";
import AddressSection from "./client-form/AddressSection";
import CnpjImportSection from "./client-form/CnpjImportSection";
import FiscalDataSection from "./client-form/FiscalDataSection";
import PersonalDataSection from "./client-form/PersonalDataSection";
import type { ClientFormData } from "./client-form/types";
import { useClientForm } from "./client-form/useClientForm";

export type { ClientFormData } from "./client-form/types";

interface ClientFormProps {
  initialData?: Partial<ClientFormData>;
  onSubmit: (data: ClientFormData) => Promise<void>;
  isSubmitting: boolean;
  title: string;
  subtitle: string;
  submitButtonText: string;
  /** Mostra a importação de Cartão CNPJ (só faz sentido no cadastro de cliente novo). */
  enableCnpjImport?: boolean;
}

export default function ClientForm({
  initialData,
  onSubmit,
  isSubmitting,
  title,
  subtitle,
  submitButtonText,
  enableCnpjImport = false,
}: ClientFormProps) {
  const {
    formData,
    formErrors,
    isCNPJ,
    handleChange,
    handleFieldBlur,
    handleCepBlur,
    buscarEnderecoPorCEP,
    handleNumeroSemNumeroToggle,
    applyImportedData,
    handleSubmit,
  } = useClientForm({ initialData, onSubmit });

  return (
    <div className="page-container">
      <div className="mb-6 flex items-center">
        <BackLink href="/comercio/clientes" label="Voltar para clientes" />
        <div>
          <h1 className="page-title">{title}</h1>
          <p className="text-gray-600">{subtitle}</p>
        </div>
      </div>

      <div className="bg-white rounded-lg shadow-sm border p-6">
        <form onSubmit={handleSubmit} className="space-y-6">
          {enableCnpjImport && (
            <CnpjImportSection onImport={applyImportedData} />
          )}

          <PersonalDataSection
            formData={formData}
            formErrors={formErrors}
            onChange={handleChange}
            onFieldBlur={handleFieldBlur}
          />

          {isCNPJ && (
            <FiscalDataSection
              formData={formData}
              formErrors={formErrors}
              onChange={handleChange}
              onFieldBlur={handleFieldBlur}
            />
          )}

          <AddressSection
            formData={formData}
            formErrors={formErrors}
            onChange={handleChange}
            onFieldBlur={handleFieldBlur}
            onCepBlur={handleCepBlur}
            onBuscarCep={() => buscarEnderecoPorCEP(formData.cep)}
            onNumeroSemNumeroToggle={handleNumeroSemNumeroToggle}
          />

          <AdditionalInfoSection formData={formData} onChange={handleChange} />

          <div className="flex justify-end space-x-3 pt-6 border-t">
            <ButtonLink
              href="/comercio/clientes"
              variant="outline"
              disabled={isSubmitting}
            >
              Cancelar
            </ButtonLink>
            <Button
              variant="primary"
              type="submit"
              icon={<Save size={18} />}
              disabled={isSubmitting}
            >
              {isSubmitting ? "Salvando..." : submitButtonText}
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}
