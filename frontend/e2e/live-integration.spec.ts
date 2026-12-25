import { expect, test } from '@playwright/test';
import fs from 'node:fs';

/**
 * REAL Frontend-to-Backend Integration E2E Test (NO mocks).
 * Requires the Spring Boot backend running on http://localhost:8080
 * and network access to GitHub / Maven Central.
 */
test('live end-to-end workflow against Spring Boot backend (spring-petclinic)', async ({ page }) => {
  test.setTimeout(180_000);

  const consoleErrors: string[] = [];
  const pageErrors: string[] = [];

  page.on('console', (msg) => {
    if (msg.type() === 'error') {
      consoleErrors.push(msg.text());
    }
  });
  page.on('pageerror', (err) => {
    pageErrors.push(err.message);
  });

  // 1. Dashboard
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
  await expect(page.getByText(/Prototype Environment Notice/i)).toBeVisible();

  // 2. Connect Repository -> Analyze spring-petclinic
  await page.getByRole('link', { name: /connect repository/i }).first().click();
  await expect(page.getByRole('heading', { name: 'Connect Repository' })).toBeVisible();

  // Test client-side validation on empty submit
  await page.getByRole('button', { name: /analyze repository/i }).click();
  await expect(page.getByText(/GitHub repository URL is required/i)).toBeVisible();

  await page.getByLabel(/github repository url/i).fill('https://github.com/spring-projects/spring-petclinic');
  await page.getByLabel(/project name/i).fill('Spring PetClinic Live E2E');
  await page.getByRole('button', { name: /analyze repository/i }).click();

  await expect(page.getByText('Repository Discovery Completed')).toBeVisible({ timeout: 45_000 });
  await expect(page.getByText('spring-projects/spring-petclinic')).toBeVisible();

  // 3. Project Discovery
  await page.getByRole('button', { name: /continue to project discovery/i }).click();
  await expect(page.getByRole('heading', { name: 'Project Discovery' })).toBeVisible();
  await expect(page.getByText('org.springframework.boot:spring-boot-starter-actuator')).toBeVisible();
  await page.getByRole('tab', { name: /Maven Profiles/i }).click();
  await expect(page.getByRole('cell', { name: 'css', exact: true })).toBeVisible();
  await expect(page.getByRole('cell', { name: 'm2e', exact: true })).toBeVisible();

  // 4. Build Contexts (explicit windows-jdk17)
  await page.getByRole('link', { name: /configure build contexts/i }).click();
  await expect(page.getByRole('heading', { name: 'Build Contexts' })).toBeVisible();

  // Empty matrix must be rejected
  await page.getByRole('button', { name: /generate contexts/i }).click();
  await expect(page.getByText(/never invents a default environment matrix/i)).toBeVisible();

  await page.getByRole('button', { name: /^add environment$/i }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel(/environment id/i).fill('windows-jdk17');
  await dialog.getByLabel(/jdk version/i).fill('17');
  await dialog.getByLabel(/os name/i).fill('Windows');
  await dialog.getByLabel(/os family/i).fill('windows');
  await dialog.getByLabel(/os architecture/i).fill('amd64');
  await dialog.getByRole('button', { name: /^add environment$/i }).click();

  await page.getByRole('button', { name: /generate contexts/i }).click();
  await expect(page.getByText('Generated Build Contexts')).toBeVisible({ timeout: 15_000 });
  await expect(page.getByRole('cell', { name: 'windows-jdk17' }).first()).toBeVisible();

  // 5. Dependency Graphs (158 nodes -> large graph cap banner + Table view)
  await page.getByRole('link', { name: /resolve dependency graphs/i }).click();
  await expect(page.getByRole('heading', { name: 'Dependency Graphs' })).toBeVisible();
  await page.getByRole('button', { name: /generate graphs/i }).click();

  await expect(page.getByText(/Graph canvas displays the first 120 of/i)).toBeVisible({ timeout: 60_000 });
  await page.getByRole('button', { name: /table/i }).click();
  await expect(page.getByPlaceholder(/Filter dependencies/i)).toBeVisible();

  // 6. Upgrade Analysis
  await page.getByRole('link', { name: /run upgrade analysis/i }).click();
  await expect(page.getByRole('heading', { name: 'Upgrade Analysis' })).toBeVisible();
  await page.getByLabel(/groupid/i).fill('org.springframework.boot');
  await page.getByLabel(/artifactid/i).fill('spring-boot-starter-actuator');
  await page.getByLabel(/currentversion/i).fill('4.2.0');
  await page.getByLabel(/proposedversion/i).fill('4.2.1');
  await page.getByRole('button', { name: /run upgrade analysis/i }).click();

  // 7. Analysis Overview
  await expect(page.getByText(/Overall Status: ATTENTION_REQUIRED/i)).toBeVisible({ timeout: 90_000 });

  // 8. Dependency Comparison
  await page.getByRole('link', { name: /dependency comparison/i }).first().click();
  await expect(page.getByRole('heading', { name: 'Dependency Comparison' })).toBeVisible();
  await expect(page.getByRole('cell', { name: '4.2.0 → 4.2.1' })).toBeVisible();

  // 9. Impact Signatures & Context Groups
  await page.getByRole('link', { name: /^impact signatures$/i }).first().click();
  await expect(page.getByRole('heading', { name: /Impact Signatures/i })).toBeVisible();
  await expect(page.getByText('group-1')).toBeVisible();

  // 10. Validation (Docker unavailable -> NOT_PERFORMED)
  await page.getByRole('link', { name: /^validation$/i }).first().click();
  await expect(page.getByRole('heading', { name: 'Validation' })).toBeVisible();
  await page.getByRole('button', { name: /run validation/i }).click();
  await expect(page.getByText(/Validation Was Not Performed/i)).toBeVisible({ timeout: 30_000 });
  await expect(page.getByText(/NOT PERFORMED/).first()).toBeVisible();

  // 11. Final Report & Real PDF Download
  await page.getByRole('link', { name: /^reports$/i }).first().click();
  await expect(page.getByRole('heading', { name: 'Final Report' })).toBeVisible();

  const downloadPromise = page.waitForEvent('download');
  await page.getByRole('button', { name: /download pdf report/i }).click();
  const download = await downloadPromise;
  expect(download.suggestedFilename()).toMatch(/^UpgradeGuard_Analysis_.*\.pdf$/);
  const downloadedPath = await download.path();
  expect(downloadedPath).toBeTruthy();
  const pdfHeader = fs.readFileSync(downloadedPath!).subarray(0, 5).toString('ascii');
  expect(pdfHeader).toBe('%PDF-');

  // 12. Responsive check (mobile viewport)
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(page.getByRole('button', { name: /open navigation menu/i })).toBeVisible();

  expect(consoleErrors, `Browser console errors: ${consoleErrors.join('; ')}`).toEqual([]);
  expect(pageErrors, `Uncaught page errors: ${pageErrors.join('; ')}`).toEqual([]);
});
