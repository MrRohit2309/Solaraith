// API configuration — no credentials or secrets here.
// All values are non-sensitive base URLs only.

export const API_BASE_URL =
  import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8081/api";

export const TOKEN_KEY = "solaraith_token";
