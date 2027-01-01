export const getAuthHeaders = (): HeadersInit => {
  return {
    "Content-Type": "application/json",
  };
};

export const getAuthHeadersForFormData = (): HeadersInit => {
  return {};
};
