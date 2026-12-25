import { describe, expect, it, vi } from 'vitest';
import {
  ApiError,
  apiFetchPdf,
  apiRequest,
  apiRequestEnvelope,
  apiRequestRaw,
  extractApiError,
} from '../../api/client';
import { wrapEnvelope } from '../fixtures';

describe('API client', () => {
  it('unwraps standard ApiResponse<T> envelopes', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(JSON.stringify(wrapEnvelope({ projectId: 'p1' }, 201, 'Created')), {
        status: 201,
        headers: { 'Content-Type': 'application/json' },
      }),
    );

    const env = await apiRequestEnvelope<{ projectId: string }>('/projects/analyze', {
      method: 'POST',
      body: { repositoryUrl: 'https://github.com/a/b' },
    });

    expect(env.status).toBe(201);
    expect(env.message).toBe('Created');
    expect(env.data).toEqual({ projectId: 'p1' });
  });

  it('preserves diagnostics and field errors on HTTP 400 ApiResponse failure', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          success: false,
          status: 400,
          message: 'Validation failed',
          data: null,
          diagnostics: [{ sourceFile: 'pom.xml', severity: 'ERROR', message: 'Bad XML' }],
          errors: { groupId: 'groupId is required' },
          timestamp: '2026-12-25T07:00:00Z',
        }),
        { status: 400, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    await expect(apiRequest('/projects/p1/analysis/upgrade', { method: 'POST', body: {} })).rejects.toMatchObject({
      name: 'ApiError',
      status: 400,
      message: 'Validation failed',
      errors: { groupId: 'groupId is required' },
      diagnostics: [{ sourceFile: 'pom.xml', severity: 'ERROR', message: 'Bad XML' }],
    });
  });

  it('extracts ProblemDetail errors from legacy ProjectNotFoundException', () => {
    const err = extractApiError(
      404,
      { title: 'Project Not Found', status: 404, detail: 'Missing project xyz' },
      'Fallback',
    );
    expect(err).toBeInstanceOf(ApiError);
    expect(err.status).toBe(404);
    expect(err.message).toBe('Missing project xyz');
  });

  it('supports raw payloads for legacy endpoints', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(JSON.stringify([{ id: '1', name: 'Legacy', description: null }]), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    );

    const rows = await apiRequestRaw<Array<{ id: string; name: string }>>('/projects');
    expect(rows).toEqual([{ id: '1', name: 'Legacy', description: null }]);
  });

  it('wraps network failures in ApiError with isNetworkError=true', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new TypeError('Failed to fetch'));

    await expect(apiRequest('/projects/p1/discovery')).rejects.toMatchObject({
      isNetworkError: true,
      status: 0,
    });
  });

  it('downloads PDF binaries and parses Content-Disposition filename', async () => {
    const pdfBytes = new Uint8Array([0x25, 0x50, 0x44, 0x46]); // %PDF
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(pdfBytes, {
        status: 200,
        headers: {
          'Content-Type': 'application/pdf',
          'Content-Disposition': 'attachment; filename="UpgradeGuard_Analysis_abc.pdf"',
        },
      }),
    );

    const res = await apiFetchPdf('/analysis/abc/report/pdf', 'fallback.pdf');
    expect(res.filename).toBe('UpgradeGuard_Analysis_abc.pdf');
    expect(res.blob.size).toBe(4);
  });

  it('rejects non-PDF content type from PDF endpoint', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response('<html>error</html>', {
        status: 200,
        headers: { 'Content-Type': 'text/html' },
      }),
    );

    await expect(apiFetchPdf('/analysis/abc/report/pdf', 'fallback.pdf')).rejects.toThrow(/Expected a PDF/);
  });
});
