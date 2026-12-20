import { env } from '../config/env';
import { getFreshToken } from '../auth/keycloak';
import { emitToast } from '../components/ToastContext';
import { ProblemDetail } from './types';

export class ApiError extends Error {
  public readonly status: number;
  public readonly problem: ProblemDetail;

  constructor(status: number, problem: ProblemDetail) {
    super(problem.detail || problem.title || `HTTP ${status}`);
    this.name = 'ApiError';
    this.status = status;
    this.problem = problem;
  }
}

export interface ApiRequestOptions extends Omit<RequestInit, 'body'> {
  body?: unknown;
  /** Suppress automatic error toast (useful when a page handles the error inline). */
  silentError?: boolean;
}

export async function apiRequest<T>(path: string, options: ApiRequestOptions = {}): Promise<T> {
  const { body, headers: customHeaders, silentError = false, ...rest } = options;

  const headers = new Headers(customHeaders);
  if (!headers.has('Accept')) {
    headers.set('Accept', 'application/json, application/problem+json');
  }
  if (body !== undefined && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  const token = await getFreshToken();
  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }

  const url = path.startsWith('http') ? path : `${env.apiBaseUrl}${path}`;

  let response: Response;
  try {
    response = await fetch(url, {
      ...rest,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch (err) {
    const problem: ProblemDetail = {
      status: 0,
      title: 'Lỗi kết nối',
      detail: 'Không thể kết nối đến máy chủ. Vui lòng kiểm tra mạng và thử lại.',
      code: 'NETWORK_ERROR',
    };
    if (!silentError) {
      emitToast({
        variant: 'error',
        title: problem.title!,
        message: problem.detail,
      });
    }
    throw new ApiError(0, problem);
  }

  if (!response.ok) {
    let problem: ProblemDetail = {
      status: response.status,
      title: response.statusText || `Lỗi ${response.status}`,
      detail: 'Đã xảy ra lỗi khi xử lý yêu cầu.',
    };

    const contentType = response.headers.get('Content-Type') ?? '';
    if (contentType.includes('json')) {
      try {
        const parsed = (await response.json()) as ProblemDetail;
        problem = { ...problem, ...parsed, status: parsed.status ?? response.status };
      } catch {
        // Keep fallback ProblemDetail
      }
    }

    const corrId = problem.correlationId ?? response.headers.get('X-Correlation-Id') ?? undefined;
    if (corrId) {
      problem.correlationId = corrId;
    }

    if (!silentError) {
      const validationSummary = problem.errors
        ? Object.entries(problem.errors)
            .map(([k, v]) => `${k}: ${v}`)
            .join('; ')
        : undefined;

      emitToast({
        variant: 'error',
        title: problem.title || `Lỗi ${response.status}`,
        message: validationSummary || problem.detail,
        meta: [problem.code, corrId ? `ID: ${corrId.slice(0, 8)}` : null].filter(Boolean).join(' • ') || undefined,
      });
    }

    throw new ApiError(response.status, problem);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  if (!text) {
    return undefined as T;
  }
  return JSON.parse(text) as T;
}
