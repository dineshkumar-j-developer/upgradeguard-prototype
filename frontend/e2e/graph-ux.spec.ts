import { expect, test } from '@playwright/test';
import {
  mockAnalysis,
  mockComparisonResponse,
  mockContexts,
  mockDiscovery,
  mockGraphs,
  mockReport,
  wrapEnvelope,
} from '../src/test/fixtures';

const ARTIFACT_DIR = 'C:/Users/Admin/.gemini/antigravity/brain/e023b1e6-c04c-4780-8aad-e9fd085cffcd';

test('dependency graph UX: controls, search, selection, fullscreen, Escape, Before/After, and large graph fallback', async ({
  page,
}) => {
  // Build a 140-node graph for large-graph testing on DependencyGraphsPage
  const largeNodes = Array.from({ length: 140 }, (_, i) => ({
    nodeId: i === 0 ? 'com.example:demo:jar:1.0.0' : `com.example:lib-${i}:jar:1.0.${i % 5}`,
    groupId: 'com.example',
    artifactId: i === 0 ? 'demo' : `lib-${i}`,
    version: `1.0.${i % 5}`,
    type: 'jar',
    classifier: '',
    scope: i % 3 === 0 ? 'test' : 'compile',
    optional: false,
    direct: i <= 6,
    minDepth: i === 0 ? 0 : i <= 6 ? 1 : 2,
    resolved: true,
    managedVersion: i > 6,
    managedScope: false,
    relocatedFrom: [],
    paths: [],
    resolutionError: null,
  }));

  const largeEdges = largeNodes.slice(1).map((n, idx) => ({
    parentNodeId: idx < 6 ? 'com.example:demo:jar:1.0.0' : `com.example:lib-${(idx % 6) + 1}:jar:1.0.${((idx % 6) + 1) % 5}`,
    childNodeId: n.nodeId,
    groupId: n.groupId,
    artifactId: n.artifactId,
    declaredVersion: n.version,
    resolvedVersion: n.version,
    scope: n.scope,
    originalScope: n.scope,
    optional: false,
    depth: n.minDepth,
    outcome: 'SELECTED' as const,
    winnerNodeId: null,
    winnerVersion: null,
    path: [],
    reason: null,
  }));

  const largeGraphsResponse = {
    projectId: 'proj-1234',
    contextCount: 1,
    graphs: [
      {
        contextId: 'linux-21',
        status: 'SUCCESS',
        effectiveModelStatus: 'SUCCESS',
        activeProfileIds: ['linux-only'],
        moduleGraphs: [
          {
            sourceFile: 'pom.xml',
            rootNodeId: 'com.example:demo:jar:1.0.0',
            status: 'SUCCESS',
            nodes: largeNodes,
            edges: largeEdges,
            conflicts: [],
            unresolvedArtifacts: [],
            diagnostics: [],
          },
        ],
        diagnostics: [],
        failureReason: null,
      },
    ],
  };

  await page.route('http://localhost:8080/api/**', async (route) => {
    const url = route.request().url();
    if (url.includes('/contexts')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockContexts)) });
    }
    if (url.includes('/graphs')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(largeGraphsResponse)) });
    }
    if (url.includes('/comparison')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockComparisonResponse)) });
    }
    if (url.includes('/report')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockReport)) });
    }
    if (url.includes('/analysis/')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockAnalysis)) });
    }
    if (url.includes('/discovery')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(wrapEnvelope(mockDiscovery)) });
    }
    return route.fulfill({ status: 404, contentType: 'application/json', body: JSON.stringify({ message: 'Not mocked' }) });
  });

  // 1. Open Dependency Graphs page with 140-node graph
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto('/projects/proj-1234/graphs');
  await expect(page.getByText(/Graph canvas displays the first 120 of 140 nodes/i)).toBeVisible();
  await expect(page.getByRole('toolbar', { name: 'Dependency graph controls' })).toBeVisible();

  // Wait for React Flow nodes to render
  await expect(page.locator('.react-flow__node').first()).toBeVisible();

  // Capture normal view screenshot
  await page.screenshot({ path: `${ARTIFACT_DIR}/graph_normal_view.png`, fullPage: false });

  // 2. Test toolbar controls: Zoom In, Zoom Out, Fit to Screen, Center Graph
  const toolbar = page.getByRole('toolbar', { name: 'Dependency graph controls' });
  await toolbar.getByRole('button', { name: 'Zoom In' }).click();
  await toolbar.getByRole('button', { name: 'Zoom Out' }).click();
  await toolbar.getByRole('button', { name: 'Center Graph' }).click();
  await toolbar.getByRole('button', { name: 'Fit to Screen' }).click();

  // 3. Test Search & Node Selection
  const searchInput = page.getByLabel('Search graph dependencies');
  await searchInput.fill('lib-3');
  await expect(page.getByText(/\d+ match/)).toBeVisible();
  await page.getByRole('button', { name: 'Focus Match' }).click();
  await expect(page.getByRole('region', { name: 'Selected dependency details' })).toBeVisible();

  // Reset View clears search and selection
  await page.getByRole('button', { name: 'Reset View' }).click();
  await expect(searchInput).toHaveValue('');
  await expect(page.getByRole('region', { name: 'Selected dependency details' })).toBeHidden();

  // 4. Test Fullscreen entry, screenshot, and Escape exit
  await page.getByRole('button', { name: 'Full Screen' }).click();
  await expect(page.locator('[data-fullscreen="true"]')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Exit Full Screen' })).toBeVisible();
  await page.waitForTimeout(300);
  await page.screenshot({ path: `${ARTIFACT_DIR}/graph_fullscreen_view.png`, fullPage: false });

  await page.keyboard.press('Escape');
  await expect(page.locator('[data-fullscreen="true"]')).toBeHidden();
  await expect(page.getByRole('button', { name: 'Full Screen' })).toBeVisible();

  // 5. Test Table Fallback for large graph (shows all 140 nodes)
  await page.getByRole('button', { name: /^Table$/i }).click();
  await expect(page.getByPlaceholder(/Filter dependencies/i)).toBeVisible();
  await page.getByPlaceholder(/Filter dependencies/i).fill('lib-139');
  await expect(page.getByRole('cell', { name: 'com.example:lib-139' })).toBeVisible();

  // 6. Test Before-and-After Graphs on Comparison page (independent controls & fullscreen)
  await page.goto('/analysis/analysis-5678/comparison');
  await expect(page.getByText('Before Upgrade Graph')).toBeVisible();
  await expect(page.getByText('After Upgrade Graph')).toBeVisible();

  const fullScreenButtons = page.getByRole('button', { name: 'Full Screen' });
  expect(await fullScreenButtons.count()).toBe(2);

  // Enter fullscreen on the second (After) graph independently
  await fullScreenButtons.nth(1).click();
  await expect(page.locator('[data-fullscreen="true"]')).toHaveCount(1);
  await page.getByRole('button', { name: 'Exit Full Screen' }).click();
  await expect(page.locator('[data-fullscreen="true"]')).toHaveCount(0);

  // 7. Responsive mobile viewport check
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(page.getByRole('toolbar', { name: 'Dependency graph controls' }).first()).toBeVisible();
});
