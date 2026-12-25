import { useEffect, useMemo, useState } from 'react';
import {
  Background,
  Controls,
  Handle,
  MiniMap,
  Position,
  ReactFlow,
  type NodeProps,
} from '@xyflow/react';
import { Table, Network, AlertTriangle, X } from 'lucide-react';
import type { DependencyNodeInfo, ModuleDependencyGraph } from '../../types/api';
import { buildFlowGraph, type GraphNodeData, type NodeChangeStatus } from './graphLayout';
import { cn } from '../../utils/cn';
import { Badge } from '../ui/Badge';
import { EmptyState } from '../ui/Feedback';
import { Pagination } from '../ui/Pagination';
import { InfoTip } from '../ui/Tooltip';
import { ResolutionStatusBadge } from '../status/StatusBadge';

const statusStyles: Record<NodeChangeStatus, string> = {
  root: 'border-indigo-500 bg-indigo-50 dark:border-indigo-400 dark:bg-indigo-950/70',
  added: 'border-emerald-500 bg-emerald-50 dark:border-emerald-400 dark:bg-emerald-950/60',
  removed: 'border-rose-500 bg-rose-50 dark:border-rose-400 dark:bg-rose-950/60',
  modified: 'border-sky-500 bg-sky-50 dark:border-sky-400 dark:bg-sky-950/60',
  conflict: 'border-amber-500 bg-amber-50 dark:border-amber-400 dark:bg-amber-950/60',
  unresolved: 'border-rose-600 border-dashed bg-rose-50 dark:border-rose-500 dark:bg-rose-950/60',
  direct: 'border-slate-300 bg-white dark:border-slate-600 dark:bg-slate-900',
  transitive: 'border-slate-200 bg-slate-50 dark:border-slate-700 dark:bg-slate-900/70',
};

function DependencyNodeCard({ data }: NodeProps) {
  const nodeData = data as GraphNodeData;
  return (
    <div
      className={cn(
        'w-[216px] rounded-lg border-2 px-3 py-2 shadow-xs text-left',
        statusStyles[nodeData.status],
      )}
    >
      <Handle type="target" position={Position.Left} className="!h-2 !w-2 !bg-slate-400" />
      <p className="truncate text-xs font-semibold text-slate-900 dark:text-slate-100" title={nodeData.coordinate}>
        {nodeData.label}
      </p>
      <p className="truncate font-mono text-[10px] text-slate-500 dark:text-slate-400" title={nodeData.coordinate}>
        {nodeData.coordinate}
      </p>
      <div className="mt-1.5 flex items-center justify-between gap-1">
        <span className="truncate font-mono text-[10px] font-medium text-slate-700 dark:text-slate-200">
          {nodeData.version ?? 'unversioned'}
        </span>
        <span className="rounded bg-slate-200/70 px-1.5 py-0.5 text-[10px] text-slate-700 dark:bg-slate-800 dark:text-slate-300">
          {nodeData.scope}
        </span>
      </div>
      <Handle type="source" position={Position.Right} className="!h-2 !w-2 !bg-slate-400" />
    </div>
  );
}

const nodeTypes = {
  dependencyNode: DependencyNodeCard,
};

export interface DependencyGraphViewProps {
  graph: ModuleDependencyGraph;
  title?: string;
  addedKeys?: Set<string>;
  removedKeys?: Set<string>;
  modifiedKeys?: Set<string>;
  conflictKeys?: Set<string>;
  heightClass?: string;
  defaultView?: 'graph' | 'table';
}

export function DependencyGraphView({
  graph,
  title,
  addedKeys,
  removedKeys,
  modifiedKeys,
  conflictKeys,
  heightClass = 'h-[480px]',
  defaultView = 'graph',
}: DependencyGraphViewProps) {
  const [view, setView] = useState<'graph' | 'table'>(defaultView);
  const [tableFilter, setTableFilter] = useState('');
  const [page, setPage] = useState(1);
  const [selectedNodeId, setSelectedNodeId] = useState<string | null>(null);
  const PAGE_SIZE = 25;

  useEffect(() => {
    setPage(1);
  }, [tableFilter, graph.sourceFile]);

  const selectedNode: DependencyNodeInfo | undefined = useMemo(
    () => (selectedNodeId ? graph.nodes.find((n) => n.nodeId === selectedNodeId) : undefined),
    [graph.nodes, selectedNodeId],
  );

  const layout = useMemo(
    () => buildFlowGraph(graph, { addedKeys, removedKeys, modifiedKeys, conflictKeys }),
    [graph, addedKeys, removedKeys, modifiedKeys, conflictKeys],
  );

  const filteredNodes = useMemo(() => {
    const q = tableFilter.trim().toLowerCase();
    if (!q) return graph.nodes;
    return graph.nodes.filter(
      (n) =>
        n.groupId.toLowerCase().includes(q) ||
        n.artifactId.toLowerCase().includes(q) ||
        (n.version ?? '').toLowerCase().includes(q) ||
        n.scope.toLowerCase().includes(q),
    );
  }, [graph.nodes, tableFilter]);

  const paginatedNodes = useMemo(
    () => filteredNodes.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE),
    [filteredNodes, page],
  );

  if (graph.nodes.length === 0) {
    return (
      <EmptyState
        icon={<Network className="h-6 w-6" />}
        title="No dependency nodes in this module graph"
        description={
          graph.status === 'FAILED'
            ? 'Resolution failed for this module. Check diagnostics for details.'
            : 'The backend returned zero resolved dependency nodes for this module.'
        }
      />
    );
  }

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          {title && <h4 className="text-sm font-semibold text-slate-900 dark:text-slate-100">{title}</h4>}
          <span className="font-mono text-xs text-slate-500 dark:text-slate-400">{graph.sourceFile}</span>
          <ResolutionStatusBadge status={graph.status} />
          <Badge variant="neutral">{graph.nodes.length} nodes</Badge>
          <Badge variant="neutral">{graph.edges.length} edges</Badge>
          {graph.conflicts.length > 0 && (
            <Badge variant="warning" className="gap-1">
              <span>{graph.conflicts.length} conflicts</span>
              <InfoTip
                label="Dependency Conflict"
                content="Maven mediated between multiple requested versions of the same artifact."
              />
            </Badge>
          )}
          {graph.unresolvedArtifacts.length > 0 && (
            <Badge variant="danger">{graph.unresolvedArtifacts.length} unresolved</Badge>
          )}
        </div>

        <div className="inline-flex rounded-lg border border-slate-200 bg-slate-100 p-0.5 dark:border-slate-700 dark:bg-slate-800">
          <button
            type="button"
            onClick={() => setView('graph')}
            className={cn(
              'inline-flex items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
              view === 'graph'
                ? 'bg-white text-slate-900 shadow-xs dark:bg-slate-900 dark:text-slate-100'
                : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100',
            )}
          >
            <Network className="h-3.5 w-3.5" aria-hidden="true" />
            Graph
          </button>
          <button
            type="button"
            onClick={() => setView('table')}
            className={cn(
              'inline-flex items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
              view === 'table'
                ? 'bg-white text-slate-900 shadow-xs dark:bg-slate-900 dark:text-slate-100'
                : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100',
            )}
          >
            <Table className="h-3.5 w-3.5" aria-hidden="true" />
            Table
          </button>
        </div>
      </div>

      {layout.truncated && view === 'graph' && (
        <div className="flex items-center gap-2 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-900 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-200">
          <AlertTriangle className="h-4 w-4 shrink-0" aria-hidden="true" />
          <span>
            Graph canvas displays the first {layout.nodes.length} of {layout.totalNodeCount} nodes for
            rendering performance. Switch to the Table view to inspect all {layout.totalNodeCount} nodes.
          </span>
        </div>
      )}

      {view === 'graph' ? (
        <div className="space-y-2">
          <div
            className={cn(
              'overflow-hidden rounded-xl border border-slate-200 bg-slate-50 dark:border-slate-800 dark:bg-slate-950',
              heightClass,
            )}
          >
            <ReactFlow
              nodes={layout.nodes}
              edges={layout.edges}
              nodeTypes={nodeTypes}
              fitView
              fitViewOptions={{ padding: 0.2 }}
              minZoom={0.15}
              maxZoom={2}
              nodesDraggable={false}
              nodesConnectable={false}
              elementsSelectable
              onNodeClick={(_event, node) => setSelectedNodeId(node.id)}
            >
              <Background gap={20} size={1} />
              <Controls showInteractive={false} />
              <MiniMap pannable zoomable />
            </ReactFlow>
          </div>

          {selectedNode && (
            <div className="rounded-xl border border-indigo-200 bg-indigo-50/50 p-4 text-xs dark:border-indigo-900/60 dark:bg-indigo-950/30">
              <div className="flex items-start justify-between gap-3">
                <div>
                  <p className="font-mono text-sm font-semibold text-slate-900 dark:text-slate-100">
                    {selectedNode.groupId}:{selectedNode.artifactId}:{selectedNode.version ?? 'unversioned'}
                  </p>
                  <p className="mt-0.5 text-slate-600 dark:text-slate-400">
                    Scope: <span className="font-mono">{selectedNode.scope}</span> • Type:{' '}
                    <span className="font-mono">{selectedNode.type}</span> • Depth: {selectedNode.minDepth} •{' '}
                    {selectedNode.direct ? 'Direct' : 'Transitive'}
                    {selectedNode.managedVersion ? ' • Managed' : ''}
                    {!selectedNode.resolved ? ' • Unresolved' : ''}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setSelectedNodeId(null)}
                  aria-label="Close node details"
                  className="rounded-lg p-1 text-slate-500 hover:bg-slate-200/70 hover:text-slate-900 dark:hover:bg-slate-800 dark:hover:text-slate-100"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>
              {selectedNode.resolutionError && (
                <p className="mt-2 font-mono text-rose-700 dark:text-rose-300">
                  Error: {selectedNode.resolutionError}
                </p>
              )}
              {selectedNode.paths.length > 0 && (
                <div className="mt-2 space-y-1">
                  <p className="font-semibold text-slate-700 dark:text-slate-300">Dependency Paths</p>
                  <ul className="space-y-0.5 font-mono text-[11px] text-slate-600 dark:text-slate-400">
                    {selectedNode.paths.slice(0, 5).map((p, i) => (
                      <li key={i} className="break-all">{p.join(' → ')}</li>
                    ))}
                  </ul>
                </div>
              )}
            </div>
          )}

          <div className="flex flex-wrap items-center gap-x-4 gap-y-1.5 text-xs text-slate-600 dark:text-slate-400">
            <LegendSwatch className="border-indigo-500 bg-indigo-50" label="Root module" />
            <LegendSwatch className="border-slate-300 bg-white" label="Direct" />
            <LegendSwatch className="border-slate-200 bg-slate-50" label="Transitive" />
            <LegendSwatch className="border-emerald-500 bg-emerald-50" label="Added" />
            <LegendSwatch className="border-rose-500 bg-rose-50" label="Removed" />
            <LegendSwatch className="border-sky-500 bg-sky-50" label="Modified" />
            <LegendSwatch className="border-amber-500 bg-amber-50" label="Conflict" />
            <LegendSwatch className="border-dashed border-rose-600 bg-rose-50" label="Unresolved" />
            <span className="text-slate-500">Solid arrow = direct, dashed arrow = transitive / omitted</span>
          </div>
        </div>
      ) : (
        <div className="space-y-3">
          <input
            type="search"
            value={tableFilter}
            onChange={(e) => setTableFilter(e.target.value)}
            placeholder="Filter dependencies by groupId, artifactId, version, or scope…"
            aria-label="Filter dependency graph table"
            className="block w-full max-w-md rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
          />
          <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
            <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
              <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                <tr>
                  <th className="px-3 py-2.5">Coordinate</th>
                  <th className="px-3 py-2.5">Version</th>
                  <th className="px-3 py-2.5">Scope</th>
                  <th className="px-3 py-2.5">Type</th>
                  <th className="px-3 py-2.5">Depth</th>
                  <th className="px-3 py-2.5">Flags</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 bg-white dark:divide-slate-800 dark:bg-slate-950/60">
                {paginatedNodes.map((node) => (
                  <tr key={node.nodeId} className="hover:bg-slate-50 dark:hover:bg-slate-900/50">
                    <td className="px-3 py-2 font-mono text-xs text-slate-900 dark:text-slate-100">
                      {node.groupId}:{node.artifactId}
                      {node.classifier ? `:${node.classifier}` : ''}
                    </td>
                    <td className="px-3 py-2 font-mono text-xs">{node.version ?? '—'}</td>
                    <td className="px-3 py-2 text-xs">{node.scope}</td>
                    <td className="px-3 py-2 text-xs">{node.type}</td>
                    <td className="px-3 py-2 text-xs tabular-nums">{node.minDepth}</td>
                    <td className="px-3 py-2">
                      <div className="flex flex-wrap gap-1">
                        {node.direct && <Badge variant="info">direct</Badge>}
                        {node.optional && <Badge variant="neutral">optional</Badge>}
                        {node.managedVersion && <Badge variant="purple">managed</Badge>}
                        {!node.resolved && <Badge variant="danger">unresolved</Badge>}
                      </div>
                    </td>
                  </tr>
                ))}
                {filteredNodes.length === 0 && (
                  <tr>
                    <td colSpan={6} className="px-3 py-6 text-center text-sm text-slate-500">
                      No nodes match &ldquo;{tableFilter}&rdquo;.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
          <Pagination
            page={page}
            pageSize={PAGE_SIZE}
            totalItems={filteredNodes.length}
            onPageChange={setPage}
          />
        </div>
      )}
    </div>
  );
}

function LegendSwatch({ className, label }: { className: string; label: string }) {
  return (
    <span className="inline-flex items-center gap-1.5">
      <span className={cn('h-3 w-3 rounded-sm border-2', className)} aria-hidden="true" />
      <span>{label}</span>
    </span>
  );
}
