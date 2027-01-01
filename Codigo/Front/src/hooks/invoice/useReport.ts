import { useCallback, useState } from "react";
import { reportService } from "@/services/invoice/reportService";
import { getErrorMessage } from "@/types/common/errorType";
import { downloadBlob, MIME_TYPES } from "@/utils/common/fileDownload";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useReport() {
  const { isLoading: isGenerating, track } = useOperationTracker();
  const [error, setError] = useState<string | null>(null);

  const generateReport = useCallback(
    async (startDate: string, endDate: string) => {
      setError(null);
      try {
        await track(async () => {
          if (!startDate || !endDate || startDate === endDate)
            throw new Error("Informe um intervalo de datas válido");
          const start = startDate.split("T")[0];
          const end = endDate.split("T")[0];
          const result = await reportService.fetchMonthlyReport(start, end);
          downloadBlob(result, `RELATORIO_FISCAL_${start}_A_${end}.zip`, {
            mimeType: MIME_TYPES.zip,
          });
        });
      } catch (e) {
        setError(getErrorMessage(e));
      }
    },
    [track],
  );

  return {
    isGenerating,
    error,
    generateReport,
  };
}
