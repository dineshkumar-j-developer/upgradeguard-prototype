import type { ApiResponse, DiscoveryDiagnostic, ProblemDetail } from '../types/api';

const DEFAULT_API_BASE_URL = 'http://localhost:8080/api';

export function getApiBaseUrl(): string {
  const configured = import.meta.env.VITE_API_BASE_URL as string | undefined;
  const raw = configured && configured.trim().length > 0 ? configured.trim() : DEFAULT_API_BASE_URL;
  return raw.replace(/\/+$/, '');
}

export class ApiError extends Error {
  readonly status: number;
  readonly diagnostics: DiscoveryDiagnostic[];
  readonly errors: Record<string, string>;
  readonly isNetworkError: boolean;
  readonly timestamp?: string;

  constructor(options: {
    message: string;
    status: number;
    diagnostics?: DiscoveryDiagnostic[];
    errors?: Record<string, string>;
    isNetworkError?: boolean;
    timestamp?: string;
  }) {
    super(options.message);
    this.name = 'ApiError';
    this.status = options.status;
    this.diagnostics = options.diagnostics ?? [];
    this.errors = options.errors ?? {};
    this.isNetworkError = options.isNetworkError ?? false;
    this.timestamp = options.timestamp;
  }
}

export interface NormalizedEnvelope<T> {
  data: T;
  message: string;
  status: number;
  diagnostics: DiscoveryDiagnostic[];
  errors: Record<string, string>;
  timestamp?: string;
}

function isApiEnvelope(value: unknown): value is ApiResponse<unknown> {
  if (!value || typeof value !== 'object') return false;
  const record = value as Record<string, unknown>;
  return (
    typeof record.success === 'boolean' &&
    typeof record.status === 'number' &&
    'data' in record
  );
}

function isProblemDetail(value: unknown): value is ProblemDetail {
  if (!value || typeof value !== 'object') return false;
  const record = value as Record<string, unknown>;
  return typeof record.detail === 'string' || typeof record.title === 'string';
}

export function extractApiError(status: number, body: unknown, fallbackMessage: string): ApiError {
  if (isApiEnvelope(body)) {
    return new ApiError({
      message: body.message || fallbackMessage,
      status: body.status || status,
      diagnostics: Array.isArray(body.diagnostics) ? body.diagnostics : [],
      errors: body.errors && typeof body.errors === 'object' ? body.errors : {},
      timestamp: body.timestamp,
    });
  }

  if (isProblemDetail(body)) {
    return new ApiError({
      message: body.detail || body.title || fallbackMessage,
      status: body.status || status,
    });
  }

  if (body && typeof body === 'object' && 'message' in body && typeof (body as { message?: unknown }).message === 'string') {
    return new ApiError({
      message: (body as { message: string }).message || fallbackMessage,
      status,
    });
  }

  return new ApiError({
    message: fallbackMessage,
    status,
  });
}

function buildUrl(path: string): string {
  const normalizedPath = path.startsWith('/') ? path : `/${path}`;
  return `${getApiBaseUrl()}${normalizedPath}`;
}

async function parseJsonSafely(response: Response): Promise<unknown> {
  const contentType = response.headers.get('content-type') ?? '';
  if (response.status === 204) {
    return null;
  }
  const text = await response.text();
  if (!text) return null;
  if (contentType.includes('json') || text.trim().startsWith('{') || text.trim().startsWith('[')) {
    try {
      return JSON.parse(text);
    } catch {
      return { message: text };
    }
  }
  return { message: text };
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  body?: unknown;
  headers?: Record<string, string>;
  signal?: AbortSignal;
}

/**
 * Sends a request to an endpoint that returns the standard ApiResponse<T> envelope.
 * Preserves diagnostics, field errors, HTTP status codes, and handles network failures cleanly.
 */
export async function apiRequestEnvelope<T>(
  path: string,
  options: RequestOptions = {},
): Promise<NormalizedEnvelope<T>> {
  const { method = 'GET', body, headers = {}, signal } = options;

  let response: Response;
  try {
    response = await fetch(buildUrl(path), {
      method,
      headers: {
        Accept: 'application/json',
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...headers,
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal,
    });
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') {
      throw err;
    }
    throw new ApiError({
      message:
        err instanceof Error
          ? `Unable to reach UpgradeGuard backend (${getApiBaseUrl()}): ${err.message}`
          : `Unable to reach UpgradeGuard backend (${getApiBaseUrl()}).`,
      status: 0,
      isNetworkError: true,
    });
  }

  const parsed = await parseJsonSafely(response);

  if (!response.ok) {
    throw extractApiError(response.status, parsed, `Request failed with HTTP ${response.status}`);
  }

  if (isApiEnvelope(parsed)) {
    if (!parsed.success) {
      throw extractApiError(response.status, parsed, parsed.message || 'Backend reported failure.');
    }
    return {
      data: parsed.data as T,
      message: parsed.message ?? '',
      status: parsed.status ?? response.status,
      diagnostics: Array.isArray(parsed.diagnostics) ? parsed.diagnostics : [],
      errors: parsed.errors && typeof parsed.errors === 'object' ? parsed.errors : {},
      timestamp: parsed.timestamp,
    };
  }

  // Fallback if an endpoint ever returns a raw payload
  return {
    data: parsed as T,
    message: '',
    status: response.status,
    diagnostics: [],
    errors: {},
  };
}

/**
 * Convenience wrapper returning just the unwrapped payload `data`.
 */
export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const envelope = await apiRequestEnvelope<T>(path, options);
  return envelope.data;
}

/**
 * Sends a request to legacy endpoints that return raw JSON payloads without ApiResponse<T>.
 */
export async function apiRequestRaw<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', body, headers = {}, signal } = options;

  let response: Response;
  try {
    response = await fetch(buildUrl(path), {
      method,
      headers: {
        Accept: 'application/json',
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...headers,
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal,
    });
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') {
      throw err;
    }
    throw new ApiError({
      message:
        err instanceof Error
          ? `Unable to reach UpgradeGuard backend (${getApiBaseUrl()}): ${err.message}`
          : `Unable to reach UpgradeGuard backend (${getApiBaseUrl()}).`,
      status: 0,
      isNetworkError: true,
    });
  }

  const parsed = await parseJsonSafely(response);
  if (!response.ok) {
    throw extractApiError(response.status, parsed, `Request failed with HTTP ${response.status}`);
  }
  return parsed as T;
}

export interface PdfDownloadResult {
  blob: Blob;
  filename: string;
}

function parseContentDispositionFilename(headerValue: string | null, fallback: string): string {
  if (!headerValue) return fallback;
  const utf8Match = headerValue.match(/filename\*=UTF-8''([^;]+)/i);
  if (utf8Match?.[1]) {
    try {
      return decodeURIComponent(utf8Match[1].trim());
    } catch {
      return utf8Match[1].trim();
    }
  }
  const simpleMatch = headerValue.match(/filename="?([^";]+)"?/i);
  if (simpleMatch?.[1]) {
    return simpleMatch[1].trim();
  }
  return fallback;
}

/**
 * Fetches a binary PDF response from the backend, verifying HTTP status and content type.
 */
export async function apiFetchPdf(
  path: string,
  fallbackFilename: string,
  signal?: AbortSignal,
): Promise<PdfDownloadResult> {
  let response: Response;
  try {
    response = await fetch(buildUrl(path), {
      method: 'GET',
      headers: {
        Accept: 'application/pdf, application/json',
      },
      signal,
    });
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') {
      throw err;
    }
    throw new ApiError({
      message:
        err instanceof Error
          ? `Unable to download PDF from backend (${getApiBaseUrl()}): ${err.message}`
          : `Unable to download PDF from backend (${getApiBaseUrl()}).`,
      status: 0,
      isNetworkError: true,
    });
  }

  if (!response.ok) {
    const parsed = await parseJsonSafely(response);
    throw extractApiError(response.status, parsed, `PDF download failed with HTTP ${response.status}`);
  }

  const contentType = response.headers.get('content-type') ?? '';
  if (contentType && !contentType.includes('pdf') && !contentType.includes('octet-stream')) {
    throw new ApiError({
      message: `Expected a PDF response but received "${contentType}".`,
      status: response.status,
    });
  }

  const blob = await response.blob();
  const filename = parseContentDispositionFilename(
    response.headers.get('content-disposition'),
    fallbackFilename,
  );
  return { blob, filename };
}

/**
 * Triggers a browser file download for a fetched PDF Blob.
 */
export function triggerBlobDownload(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}
