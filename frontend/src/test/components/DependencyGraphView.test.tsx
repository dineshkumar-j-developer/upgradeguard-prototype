import { render, screen, fireEvent, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { DependencyGraphView } from '../../components/graph/DependencyGraphView';
import { buildFlowGraph, MAX_RENDERED_NODES } from '../../components/graph/graphLayout';
import type { ModuleDependencyGraph } from '../../types/api';
import { mockGraphs } from '../fixtures';

function makeLargeGraph(count: number): ModuleDependencyGraph {
  const nodes = Array.from({ length: count }, (_, idx) => ({
    nodeId: idx === 0 ? 'com.example:root:jar:1.0.0' : `com.example:dep-${idx}:jar:1.0.0`,
    groupId: 'com.example',
    artifactId: idx === 0 ? 'root' : `dep-${idx}`,
    version: '1.0.0',
    type: 'jar',
    classifier: '',
    scope: 'compile',
    optional: false,
    direct: idx <= 5,
    minDepth: idx === 0 ? 0 : idx <= 5 ? 1 : 2,
    resolved: true,
    managedVersion: false,
    managedScope: false,
    relocatedFrom: [],
    paths: [],
    resolutionError: null,
  }));

  const edges = nodes.slice(1).map((n, i) => ({
    parentNodeId: i < 5 ? 'com.example:root:jar:1.0.0' : 'com.example:dep-1:jar:1.0.0',
    childNodeId: n.nodeId,
    groupId: n.groupId,
    artifactId: n.artifactId,
    declaredVersion: '1.0.0',
    resolvedVersion: '1.0.0',
    scope: 'compile',
    originalScope: 'compile',
    optional: false,
    depth: n.minDepth,
    outcome: 'SELECTED' as const,
    winnerNodeId: null,
    winnerVersion: null,
    path: [],
    reason: null,
  }));

  return {
    sourceFile: 'pom.xml',
    rootNodeId: 'com.example:root:jar:1.0.0',
    status: 'SUCCESS',
    nodes,
    edges,
    conflicts: [],
    unresolvedArtifacts: [],
    diagnostics: [],
  };
}

describe('DependencyGraphView & buildFlowGraph', () => {
  const sampleGraph = mockGraphs.graphs[0].moduleGraphs[0];

  it('orders nodes with generous spacing and enriches dependency metadata', () => {
    const layout = buildFlowGraph(sampleGraph);
    expect(layout.nodes).toHaveLength(2);
    expect(layout.nodes[0].position.x).toBe(0);
    expect(layout.nodes[1].position.x).toBe(340);
    expect(layout.nodes[1].data.fullCoordinate).toBe('com.fasterxml.jackson.core:jackson-databind:jar:2.18.2');
    expect(layout.nodes[1].data.direct).toBe(true);
  });

  it('renders graph toolbar controls and supports fullscreen toggle and Escape key exit', async () => {
    const user = userEvent.setup();
    const { container } = render(<DependencyGraphView graph={sampleGraph} title="Root Module" />);

    const toolbar = within(screen.getByRole('toolbar', { name: 'Dependency graph controls' }));
    expect(toolbar.getByRole('button', { name: 'Zoom In' })).toBeInTheDocument();
    expect(toolbar.getByRole('button', { name: 'Zoom Out' })).toBeInTheDocument();
    expect(toolbar.getByRole('button', { name: 'Fit to Screen' })).toBeInTheDocument();
    expect(toolbar.getByRole('button', { name: 'Center Graph' })).toBeInTheDocument();
    expect(toolbar.getByRole('button', { name: 'Reset View' })).toBeInTheDocument();

    const fsBtn = screen.getByRole('button', { name: 'Full Screen' });
    await user.click(fsBtn);

    const wrapper = container.querySelector('[data-fullscreen="true"]');
    expect(wrapper).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Exit Full Screen' })).toBeInTheDocument();

    // Press Escape to exit fullscreen
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(container.querySelector('[data-fullscreen="false"]')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Full Screen' })).toBeInTheDocument();
  });

  it('filters dependencies via graph search and clears on Reset View', async () => {
    const user = userEvent.setup();
    render(<DependencyGraphView graph={sampleGraph} />);

    const searchInput = screen.getByLabelText('Search graph dependencies');
    await user.type(searchInput, 'jackson');
    expect(screen.getByText('1 match')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Reset View' }));
    expect(searchInput).toHaveValue('');
  });

  it('caps large graphs at 120 nodes on canvas and shows all nodes in Table view', async () => {
    const user = userEvent.setup();
    const largeGraph = makeLargeGraph(145);

    const layout = buildFlowGraph(largeGraph);
    expect(layout.truncated).toBe(true);
    expect(layout.nodes).toHaveLength(MAX_RENDERED_NODES);

    render(<DependencyGraphView graph={largeGraph} />);
    expect(screen.getByText(/Graph canvas displays the first 120 of 145 nodes/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /table/i }));

    expect(screen.getByText('Showing 1–25 of 145')).toBeInTheDocument();
    expect(screen.getByText('1 / 6')).toBeInTheDocument();
    expect(screen.getByText('com.example:root')).toBeInTheDocument();
    expect(screen.queryByText('com.example:dep-144')).not.toBeInTheDocument();

    const nextPageButton = screen.getByRole('button', { name: 'Next page' });
    const prevPageButton = screen.getByRole('button', { name: 'Previous page' });
    expect(prevPageButton).toBeDisabled();

    // Advance to page 2 and confirm pagination exposes the next slice of nodes
    await user.click(nextPageButton);
    expect(screen.getByText('Showing 26–50 of 145')).toBeInTheDocument();
    expect(screen.getByText('2 / 6')).toBeInTheDocument();
    expect(screen.getByText('com.example:dep-25')).toBeInTheDocument();

    // Navigate through to the last page (page 6)
    for (let i = 0; i < 4; i++) {
      await user.click(nextPageButton);
    }

    expect(screen.getByText('Showing 126–145 of 145')).toBeInTheDocument();
    expect(screen.getByText('6 / 6')).toBeInTheDocument();
    expect(nextPageButton).toBeDisabled();
    expect(await screen.findByText('com.example:dep-144')).toBeInTheDocument();

    // Confirm navigating back works while preserving total item count
    await user.click(prevPageButton);
    expect(screen.getByText('Showing 101–125 of 145')).toBeInTheDocument();
    expect(screen.getByText('5 / 6')).toBeInTheDocument();
  });
});
