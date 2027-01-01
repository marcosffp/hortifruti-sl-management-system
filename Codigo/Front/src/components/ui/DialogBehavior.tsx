"use client";

import { useEffect } from "react";
import { installDialogBehavior } from "@/utils/common/dialogBehavior";

/** Liga, uma vez por aplicação, o comportamento acessível dos modais (ver utils/dialogBehavior). */
export default function DialogBehavior() {
  useEffect(() => installDialogBehavior(), []);
  return null;
}
