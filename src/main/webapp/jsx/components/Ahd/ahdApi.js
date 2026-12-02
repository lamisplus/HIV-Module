import axios from "axios";
import { token, url as baseUrl } from "../../../api";

// AHD data lives in the DQR module; the HIV module has no AHD backend and calls DQR's endpoints.
const http = axios.create({
  baseURL: `${baseUrl}dqr/ahd`,
  headers: { Authorization: `Bearer ${token}` },
});

const clean = (params) => {
  const out = {};
  Object.keys(params || {}).forEach((key) => {
    if (params[key] !== undefined && params[key] !== null && params[key] !== "") out[key] = params[key];
  });
  return out;
};

const ahdApi = {
  overview: (params) => http.get("/overview", { params: clean(params) }).then((r) => r.data),
  refresh: () => http.post("/refresh").then((r) => r.data),
  refreshStatus: () => http.get("/refresh/status").then((r) => r.data),
  clients: (params) => http.get("/clients", { params: clean(params) }).then((r) => r.data),
  client: (personUuid) => http.get(`/clients/${personUuid}`).then((r) => r.data),
};

export const errorMessage = (error, fallback = "Something went wrong. Please try again.") => {
  const response = error && error.response;
  if (response && response.status === 404) return "AHD monitoring is not available. Check that the DQR module is installed.";
  if (response && response.status === 403) return "You do not have permission for this action.";
  const body = response && response.data;
  const data = body && body.apierror ? body.apierror : body;
  if (data && data.subErrors && data.subErrors.length > 0 && data.subErrors[0].message) return data.subErrors[0].message;
  if (data && data.message) return data.message;
  return fallback;
};

export default ahdApi;
