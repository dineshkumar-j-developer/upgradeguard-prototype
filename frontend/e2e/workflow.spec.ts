import { expect, test } from '@playwright/test';
import {
  mockAnalysis,
  mockComparisonResponse,
  mockContexts,
  mockDiscovery,
  mockGraphs,
  mockGroupsResponse,
  mockProfiles,
  mockReport,
  mockSignaturesResponse,
  mockValidationResponse,
  wrapEnvelope,
} from '../src/test/fixtures';

/**
 * Isolated end-to-end UI workflow test using mocked backend API responses.
 * Note: This test verifies frontend routing, forms, rendering, and PDF download
 * wiring independently of live GitHub/Maven Central/Docker availability.
 */
test('complete UpgradeGuard workflow (mocked API responses)', async ({ page }) => {
  await page.route('http://localhost:8080/api/**', async (route) => {
    const url = route.request().url();
    const method = route.request().method();

    if (url.endsWith('/api/projects/analyze') && method === 'POST') {
      return route.fulfill({ status: 201, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockDiscovery, 201)) });
    }
    if (url.includes('/discovery')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockDiscovery)) });
    }
    if (url.includes('/profiles')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockProfiles)) });
    }
    if (url.includes('/contexts/generate') && method === 'POST') {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockContexts)) });
    }
    if (url.includes('/contexts') && method === 'GET') {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockContexts)) });
    }
    if (url.includes('/graphs')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockGraphs)) });
    }
    if (url.includes('/analysis/upgrade') && method === 'POST') {
      return route.fulfill({ status: 201, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockAnalysis, 201)) });
    }
    if (url.includes('/comparison')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockComparisonResponse)) });
    }
    if (url.includes('/signatures')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockSignaturesResponse)) });
    }
    if (url.includes('/groups')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockGroupsResponse)) });
    }
    if (url.includes('/validation') && method === 'POST') {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockValidationResponse)) });
    }
    if (url.includes('/report/pdf')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/pdf',
        headers: { 'Content-Disposition': 'attachment; filename="UpgradeGuard_Analysis_analysis-5678.pdf"' },
        body: Buffer.from('%PDF-1.4 mock pdf content'),
      });
    }
    if (url.includes('/report')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockReport)) });
    }
    if (url.includes('/analysis/analysis-5678')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockAnalysis)) });
    }

    return route.fulfill({ status: 404, contentType: 'application/json', body: JSON.stringify({ message: `Unmocked URL: ${url}` }) });
  });

  // 1. Open dashboard
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();

  // 2. Connect repository
  await page.getByRole('link', { name: /connect repository/i }).first().click();
  await page.getByLabel(/github repository url/i).fill('https://github.com/example/demo-maven');
  await page.getByRole('button', { name: /analyze repository/i }).click();
  await expect(page.getByText('Repository Discovery Completed')).toBeVisible();

  // 3. View project discovery
  await page.getByRole('button', { name: /continue to project discovery/i }).click();
  await expect(page.getByText('com.fasterxml.jackson.core:jackson-databind')).toBeVisible();

  // 4 & 5. Configure explicit build environments and generate contexts
  await page.getByRole('link', { name: /configure build contexts/i }).click();
  await page.getByRole('button', { name: /^add environment$/i }).click();
  await page.getByLabel(/environment id/i).fill('linux-21');
  await page.getByLabel(/jdk version/i).fill('21.0.8');
  await page.getByRole('dialog').getByRole('button', { name: /add environment/i }).click();
  await page.getByRole('button', { name: /generate contexts/i }).click();
  await expect(page.getByText('Generated Build Contexts')).toBeVisible();

  // 6. Generate dependency graphs
  await page.getByRole('link', { name: /resolve dependency graphs/i }).click();
  await page.getByRole('button', { name: /generate graphs/i }).click();
  await expect(page.getByText('pom.xml').first()).toBeVisible();

  // 7. Submit upgrade proposal
  await page.getByRole('link', { name: /run upgrade analysis/i }).click();
  await page.getByLabel(/groupid/i).fill('com.fasterxml.jackson.core');
  await page.getByLabel(/artifactid/i).fill('jackson-databind');
  await page.getByLabel(/proposedversion/i).fill('2.18.3');
  await page.getByRole('button', { name: /run upgrade analysis/i }).click();

  // 8. View analysis overview
  await expect(page.getByText(/Overall Status: ATTENTION_REQUIRED/i)).toBeVisible();

  // 9. Inspect dependency comparison
  await page.getByRole('link', { name: /dependency comparison/i }).first().click();
  await expect(page.getByText('Detailed Comparison Table')).toBeVisible();

  // 10. Run validation
  await page.getByRole('link', { name: /^validation$/i }).first().click();
  await page.getByRole('button', { name: /run validation/i }).click();
  await expect(page.getByText(/Validation Was Not Performed/i)).toBeVisible();

  // 11 & 12. Open final report & download PDF
  await page.getByRole('link', { name: /^reports$/i }).first().click();
  await expect(page.getByRole('heading', { name: 'Final Report' })).toBeVisible();
  const downloadPromise = page.waitForEvent('download');
  await page.getByRole('button', { name: /download pdf report/i }).click();
  const download = await downloadPromise;
  expect(download.suggestedFilename()).toBe('UpgradeGuard_Analysis_analysis-5678.pdf');
});
